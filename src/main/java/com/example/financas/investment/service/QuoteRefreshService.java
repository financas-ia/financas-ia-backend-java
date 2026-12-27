package com.example.financas.investment.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.investment.client.MarketQuoteProvider;
import com.example.financas.investment.domain.entity.AssetQuote;
import com.example.financas.investment.domain.entity.InvestmentAsset;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.repository.InvestmentAssetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Atualiza as cotacoes dentro da cota gratuita: uma requisicao por vez, so do que ainda nao foi buscado no dia, e com um
 * limite mensal gravado em banco. Nunca lanca por falha externa; o ultimo dado e mantido.
 */
@Service
public class QuoteRefreshService {

    static final String REQUESTS = "requests";
    static final String ON_DEMAND = "on-demand";

    private static final Logger log = LoggerFactory.getLogger(QuoteRefreshService.class);
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final MarketQuoteProvider provider;
    private final InvestmentAssetRepository assetRepository;
    private final AssetQuoteRepository quoteRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final int monthlyLimit;
    private final Executor background;
    private final AtomicBoolean running = new AtomicBoolean();

    @Autowired
    public QuoteRefreshService(MarketQuoteProvider provider, InvestmentAssetRepository assetRepository,
                               AssetQuoteRepository quoteRepository, PlatformTransactionManager transactionManager,
                               Clock clock, @Value("${investment.quotes.monthly-limit:900}") int monthlyLimit) {
        this(provider, assetRepository, quoteRepository, transactionManager, clock, monthlyLimit,
                task -> Thread.ofVirtual().name("quote-refresh").start(task));
    }

    QuoteRefreshService(MarketQuoteProvider provider, InvestmentAssetRepository assetRepository,
                        AssetQuoteRepository quoteRepository, PlatformTransactionManager transactionManager,
                        Clock clock, int monthlyLimit, Executor background) {
        this.provider = provider;
        this.assetRepository = assetRepository;
        this.quoteRepository = quoteRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.monthlyLimit = monthlyLimit;
        this.background = background;
    }

    /**
     * Pedido de recomendacao com cotacao vencida: atualiza em segundo plano, no maximo uma vez por dia, sem o usuario
     * esperar. Chamar fora de transacao.
     */
    public void requestRefresh() {
        if (!provider.isEnabled()) {
            return;
        }
        try {
            if (SystemContext.run("market:quotes-on-demand", () -> reserve(ON_DEMAND, today().toString(), 1))) {
                background.execute(this::refreshSafely);
            }
        } catch (RuntimeException e) {
            log.warn("Atualizacao de cotacoes nao iniciada: {}", e.getClass().getSimpleName());
        }
    }

    /** Uma execucao por vez; se ja houver outra em andamento, nao faz nada. */
    public void refresh() {
        if (!provider.isEnabled() || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            SystemContext.run("market:quotes-refresh", this::refreshAll);
        } finally {
            running.set(false);
        }
    }

    private void refreshSafely() {
        try {
            refresh();
        } catch (RuntimeException e) {
            log.warn("Atualizacao de cotacoes falhou: {}", e.getClass().getSimpleName());
        }
    }

    private void refreshAll() {
        int updated = 0;
        for (String code : pending()) {
            if (!reserve(REQUESTS, YearMonth.from(today()).toString(), monthlyLimit)) {
                log.warn("Limite mensal de {} consultas de cotacao atingido; novas consultas so no proximo mes", monthlyLimit);
                break;
            }
            try {
                var quote = provider.quote(code);
                transactionTemplate.executeWithoutResult(status -> quoteRepository.save(
                        new AssetQuote(code, quote.price(), quote.date(), provider.source(), Instant.now(clock))));
                updated++;
            } catch (MarketQuoteProvider.QuoteSourceBlockedException e) {
                log.warn("{}; atualizacao interrompida", e.getMessage());
                break;
            } catch (RuntimeException e) {
                log.warn("Cotacao de {} nao atualizada: {}", code, e.getClass().getSimpleName());
            }
        }
        log.info("Cotacoes atualizadas: {}", updated);
    }

    private List<String> pending() {
        return transactionTemplate.execute(status -> {
            Set<String> fetchedToday = quoteRepository.findAll().stream()
                    .filter(q -> q.getFetchedAt().atZone(SAO_PAULO).toLocalDate().equals(today()))
                    .map(AssetQuote::getAssetCode).collect(Collectors.toSet());
            return assetRepository.findByActiveTrueOrderByCodeAsc().stream().map(InvestmentAsset::getCode)
                    .filter(code -> !fetchedToday.contains(code)).toList();
        });
    }

    private boolean reserve(String counter, String period, int max) {
        return Integer.valueOf(1).equals(transactionTemplate.execute(status -> quoteRepository.reserve(counter, period, max)));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(SAO_PAULO));
    }
}
