package com.example.financas.investment.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.client.MarketCatalogProvider.CatalogPage;
import com.example.financas.investment.client.MarketQuoteProvider.QuoteSourceBlockedException;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.investment.repository.MarketDataStore;
import com.example.financas.investment.service.MarketDataQuota.Limit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Copia a lista de ativos da B3, uma pagina por vez. Ativo novo so aparece, e ativo que sumiu so e escondido, quando todas as
 * paginas vieram. Nunca lanca por falha da fonte; os dados anteriores sao mantidos.
 */
@Service
public class MarketCatalogService {

    static final String CATALOG = "catalog";
    static final Duration MAX_AGE = Duration.ofHours(24);
    /** Entre tentativas sob demanda: uma falha rapida da fonte nao pode gastar as cargas do dia em segundos. */
    static final Duration RETRY_INTERVAL = Duration.ofMinutes(30);
    /** Lista menor que isto e resposta defeituosa da fonte: nenhum ativo e escondido por causa dela. */
    static final int MIN_ASSETS = 1000;
    /** Hoje sao 2 paginas. Protege a cota se a fonte nunca indicar a ultima. */
    static final int MAX_PAGES = 10;

    private static final Logger log = LoggerFactory.getLogger(MarketCatalogService.class);

    private final MarketCatalogProvider provider;
    private final MarketAssetRepository assetRepository;
    private final MarketDataStore store;
    private final MarketDataQuota quota;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final int maxPerDay;
    private final Executor background;
    private final AtomicBoolean running = new AtomicBoolean();
    /** Ultima tentativa sob demanda desta instancia; o job nao conta. */
    private final AtomicReference<Instant> lastAttempt = new AtomicReference<>();

    @Autowired
    public MarketCatalogService(MarketCatalogProvider provider, MarketAssetRepository assetRepository, MarketDataStore store,
                                MarketDataQuota quota, PlatformTransactionManager transactionManager, Clock clock,
                                @Value("${investment.catalog.max-per-day:3}") int maxPerDay) {
        this(provider, assetRepository, store, quota, transactionManager, clock, maxPerDay,
                task -> Thread.ofVirtual().name("market-catalog").start(task));
    }

    MarketCatalogService(MarketCatalogProvider provider, MarketAssetRepository assetRepository, MarketDataStore store,
                         MarketDataQuota quota, PlatformTransactionManager transactionManager, Clock clock, int maxPerDay,
                         Executor background) {
        this.provider = provider;
        this.assetRepository = assetRepository;
        this.store = store;
        this.quota = quota;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.maxPerDay = maxPerDay;
        this.background = background;
    }

    /**
     * Atualiza em segundo plano se a ultima carga completa ({@code lastSync}, nulo se nao houve) venceu. Quem chama nunca
     * espera a fonte. No maximo uma tentativa a cada {@link #RETRY_INTERVAL}, com ou sem sucesso.
     */
    public void refreshIfStale(Instant lastSync) {
        if (!isStale(lastSync) || !provider.isEnabled() || !claimAttempt() || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            background.execute(this::refreshInBackground);
        } catch (RuntimeException e) {
            running.set(false);
            log.warn("Atualizacao do catalogo nao iniciada: {}", e.getClass().getSimpleName());
        }
    }

    /**
     * Carga do job, sem o intervalo das tentativas sob demanda. Uma por vez; se ja houver outra em andamento, nao faz nada.
     * Falha da fonte nao e lancada; qualquer outra (banco, por exemplo) sim, para o job contar como falha.
     */
    public void refresh() {
        if (provider.isEnabled() && running.compareAndSet(false, true)) {
            runAndRelease(false);
        }
    }

    /** Entre chamadas simultaneas, so uma fica com a vez. */
    private boolean claimAttempt() {
        Instant now = Instant.now(clock);
        Instant last = lastAttempt.get();
        return (last == null || !now.isBefore(last.plus(RETRY_INTERVAL))) && lastAttempt.compareAndSet(last, now);
    }

    private void refreshInBackground() {
        try {
            runAndRelease(true);
        } catch (RuntimeException e) {
            log.warn("Carga do catalogo falhou: {}", e.getClass().getSimpleName());
        }
    }

    private void runAndRelease(boolean onlyIfStale) {
        try {
            SystemContext.run("market:catalog-refresh", () -> load(onlyIfStale));
        } finally {
            running.set(false);
        }
    }

    private void load(boolean onlyIfStale) {
        // Outra carga pode ter terminado entre a leitura de quem pediu e este ponto.
        if (onlyIfStale && !isStale(transactionTemplate.execute(status -> assetRepository.findLastCompleteSync()))) {
            return;
        }
        Instant loadedAt = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        int total = 0;
        boolean hasNext = true;
        for (int number = 1; hasNext; number++) {
            if (number > MAX_PAGES || !reserve(number)) {
                log.warn("Carga do catalogo parou antes da pagina {}: limite de consultas", number);
                return;
            }
            CatalogPage page;
            try {
                page = provider.page(number);
            } catch (QuoteSourceBlockedException e) {
                log.warn("{}; carga do catalogo interrompida", e.getMessage());
                return;
            } catch (RuntimeException e) {
                log.warn("Pagina {} do catalogo nao obtida: {}", number, e.getClass().getSimpleName());
                return;
            }
            List<MarketAsset> assets = page.items().stream()
                    .map(item -> MarketAssetMapper.map(item, loadedAt)).flatMap(Optional::stream).toList();
            transactionTemplate.executeWithoutResult(status -> store.upsert(assets));
            total += assets.size();
            hasNext = page.hasNext();
        }
        finish(loadedAt, total);
    }

    /** A primeira pagina conta tambem uma carga do dia. */
    private boolean reserve(int page) {
        return page == 1 ? quota.reserveRequest(Limit.daily(CATALOG, maxPerDay)) : quota.reserveRequest();
    }

    private void finish(Instant loadedAt, int total) {
        boolean plausible = total >= MIN_ASSETS;
        Integer hidden = transactionTemplate.execute(status -> {
            store.publish(loadedAt);
            return plausible ? store.deactivateMissing(loadedAt) : 0;
        });
        if (plausible) {
            log.info("Catalogo atualizado: {} ativos, {} sairam da lista", total, hidden);
        } else {
            log.warn("Catalogo com so {} ativos validos; nenhum foi desativado", total);
        }
    }

    private boolean isStale(Instant lastSync) {
        return lastSync == null || lastSync.isBefore(Instant.now(clock).minus(MAX_AGE));
    }
}
