package com.example.financas.investment.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.client.MarketCatalogProvider.PricePoint;
import com.example.financas.investment.client.MarketQuoteProvider.QuoteSourceBlockedException;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.AssetHistoryDTO.Point;
import com.example.financas.investment.domain.dto.AssetHistoryDTO.Status;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.repository.AssetPriceHistoryRepository;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.investment.repository.MarketDataStore;
import com.example.financas.investment.service.MarketDataQuota.Limit;
import com.example.financas.shared.exception.NotFoundException;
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
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/** Fechamentos dos ultimos 3 meses de um ativo, buscados so quando alguem o abre. A leitura nunca espera a fonte. */
@Service
public class AssetHistoryService {

    static final String HISTORY = "history";
    static final int ATTEMPTS_PER_ASSET = 2;
    static final Duration MAX_AGE = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(AssetHistoryService.class);

    private final MarketCatalogProvider provider;
    private final MarketAssetRepository assetRepository;
    private final AssetPriceHistoryRepository historyRepository;
    private final MarketDataStore store;
    private final MarketDataQuota quota;
    private final TransactionTemplate transactionTemplate;
    private final TransactionTemplate readOnly;
    private final Clock clock;
    private final int dailyLimit;
    private final int monthlyLimit;
    private final Executor background;
    private final Set<String> inProgress = ConcurrentHashMap.newKeySet();

    @Autowired
    public AssetHistoryService(MarketCatalogProvider provider, MarketAssetRepository assetRepository,
                               AssetPriceHistoryRepository historyRepository, MarketDataStore store, MarketDataQuota quota,
                               PlatformTransactionManager transactionManager, Clock clock,
                               @Value("${investment.history.daily-limit:40}") int dailyLimit,
                               @Value("${investment.history.monthly-limit:500}") int monthlyLimit) {
        this(provider, assetRepository, historyRepository, store, quota, transactionManager, clock, dailyLimit, monthlyLimit,
                task -> Thread.ofVirtual().name("asset-history").start(task));
    }

    AssetHistoryService(MarketCatalogProvider provider, MarketAssetRepository assetRepository,
                        AssetPriceHistoryRepository historyRepository, MarketDataStore store, MarketDataQuota quota,
                        PlatformTransactionManager transactionManager, Clock clock, int dailyLimit, int monthlyLimit,
                        Executor background) {
        this.provider = provider;
        this.assetRepository = assetRepository;
        this.historyRepository = historyRepository;
        this.store = store;
        this.quota = quota;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.clock = clock;
        this.dailyLimit = dailyLimit;
        this.monthlyLimit = monthlyLimit;
        this.background = background;
    }

    /** Chamar fora de transacao. */
    public AssetHistoryDTO history(String rawCode) {
        String code = B3Ticker.normalize(rawCode);
        AssetHistoryDTO stored = readStored(code);
        if (isFresh(stored.fetchedAt())) {
            return stored;
        }
        Fetch fetch = requestFetch(code);
        if (fetch == Fetch.JUST_STORED) {
            return readStored(code);
        }
        if (!stored.points().isEmpty() || fetch == Fetch.NOT_STARTED) {
            return stored;
        }
        return new AssetHistoryDTO(code, Status.PENDING, stored.points(), stored.fetchedAt(), stored.source());
    }

    private AssetHistoryDTO readStored(String code) {
        return Objects.requireNonNull(readOnly.execute(status -> read(code)));
    }

    private AssetHistoryDTO read(String code) {
        MarketAsset asset = assetRepository.findByCodeAndActiveTrue(code)
                .orElseThrow(() -> new NotFoundException("Ativo não encontrado"));
        List<Point> points = historyRepository.findByAssetCodeOrderByTradeDate(code).stream()
                .map(p -> new Point(p.getTradeDate(), p.getClose())).toList();
        return new AssetHistoryDTO(code, points.isEmpty() ? Status.UNAVAILABLE : Status.READY, points,
                asset.getHistoryFetchedAt(), provider.source());
    }

    /** Comeca a busca, se ainda for preciso e houver cota. */
    private Fetch requestFetch(String code) {
        if (!provider.isEnabled()) {
            return Fetch.NOT_STARTED;
        }
        if (!inProgress.add(code)) {
            return Fetch.IN_PROGRESS;
        }
        Fetch result = Fetch.NOT_STARTED;
        try {
            result = SystemContext.run("market:history-reserve", () -> claim(code));
            if (result == Fetch.IN_PROGRESS) {
                background.execute(() -> fetchAndRelease(code));
            }
        } catch (RuntimeException e) {
            result = Fetch.NOT_STARTED;
            log.warn("Busca do historico de {} nao iniciada: {}", code, e.getClass().getSimpleName());
        } finally {
            if (result != Fetch.IN_PROGRESS) {
                inProgress.remove(code);
            }
        }
        return result;
    }

    /** Relido ja com o codigo marcado: outra busca pode ter terminado depois da leitura de quem pediu. */
    private Fetch claim(String code) {
        Instant fetchedAt = readOnly.execute(status -> assetRepository.findByCodeAndActiveTrue(code)
                .map(MarketAsset::getHistoryFetchedAt).orElse(null));
        if (isFresh(fetchedAt)) {
            return Fetch.JUST_STORED;
        }
        return reserve(code) ? Fetch.IN_PROGRESS : Fetch.NOT_STARTED;
    }

    private boolean reserve(String code) {
        return quota.reserveRequest(Limit.daily(HISTORY + ":" + code, ATTEMPTS_PER_ASSET), Limit.daily(HISTORY, dailyLimit),
                Limit.monthly(HISTORY, monthlyLimit));
    }

    private void fetchAndRelease(String code) {
        try {
            SystemContext.run("market:history-fetch", () -> fetch(code));
        } catch (QuoteSourceBlockedException e) {
            log.warn("{}; historico de {} nao atualizado", e.getMessage(), code);
        } catch (RuntimeException e) {
            log.warn("Historico de {} nao atualizado: {}", code, e.getClass().getSimpleName());
        } finally {
            inProgress.remove(code);
        }
    }

    /** Resposta sem nenhum ponto nao apaga o que ja existe. */
    private void fetch(String code) {
        List<PricePoint> points = provider.history(code).stream()
                .map(p -> new PricePoint(p.date(), MarketAssetMapper.price(p.close())))
                .filter(p -> p.close() != null).toList();
        if (points.isEmpty()) {
            log.warn("Fonte sem historico de {}", code);
            return;
        }
        transactionTemplate.executeWithoutResult(status -> store.replaceHistory(code, points, Instant.now(clock)));
    }

    private boolean isFresh(Instant fetchedAt) {
        return fetchedAt != null && !fetchedAt.isBefore(Instant.now(clock).minus(MAX_AGE));
    }

    private enum Fetch {
        IN_PROGRESS,
        /** Os pontos acabaram de ser gravados: basta reler. */
        JUST_STORED,
        NOT_STARTED
    }
}
