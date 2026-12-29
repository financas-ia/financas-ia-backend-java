package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.AssetHistoryDTO.Point;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO.Asset;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO.History;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.MarketAssetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Dados dos ativos citados em uma pergunta: catalogo gravado e historico. Nunca espera a fonte externa. Chamar fora de
 * transacao, por causa do {@link AssetHistoryService}.
 */
@Service
public class MentionedAssetService {

    static final int MAX_ASSETS = 3;
    private static final int MONTH_DAYS = 30;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final Logger log = LoggerFactory.getLogger(MentionedAssetService.class);

    private final MarketAssetRepository assetRepository;
    private final AssetHistoryService historyService;
    private final MarketCatalogService catalogService;
    private final MarketCatalogProvider provider;
    private final TransactionTemplate readOnly;
    private final Clock clock;

    public MentionedAssetService(MarketAssetRepository assetRepository, AssetHistoryService historyService,
                                 MarketCatalogService catalogService, MarketCatalogProvider provider,
                                 PlatformTransactionManager transactionManager, Clock clock) {
        this.assetRepository = assetRepository;
        this.historyService = historyService;
        this.catalogService = catalogService;
        this.provider = provider;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.clock = clock;
    }

    /** Se a pergunta cita ativo (codigo ou nome da lista), sem consultar o catalogo. */
    public static boolean cites(String question) {
        return !AssetMentions.find(question).isEmpty();
    }

    /** {@code previousQuestions}: da mais antiga para a mais recente; so valem se a atual nao citar ativo. */
    public MentionedAssetsDTO find(String question, List<String> previousQuestions) {
        AssetMentions.Mentions mentions = AssetMentions.find(question);
        boolean previous = false;
        for (int i = previousQuestions.size() - 1; i >= 0 && mentions.isEmpty(); i--) {
            mentions = AssetMentions.find(previousQuestions.get(i));
            previous = !mentions.isEmpty();
        }
        if (mentions.isEmpty()) {
            return MentionedAssetsDTO.NONE;
        }
        AssetMentions.Mentions cited = mentions;
        Catalog catalog = Objects.requireNonNull(readOnly.execute(status ->
                new Catalog(resolve(cited), assetRepository.findLastCompleteSync())));
        // Depois da transacao: a carga, se vencida, roda em segundo plano.
        catalogService.refreshIfStale(catalog.lastSync());
        List<Asset> assets = catalog.assets().entrySet().stream().limit(MAX_ASSETS)
                .map(e -> e.getValue().map(this::asset).orElseGet(() -> Asset.notFound(e.getKey()))).toList();
        return new MentionedAssetsDTO(assets, catalog.assets().size() > MAX_ASSETS, previous);
    }

    /**
     * Primeiro os codigos escritos, depois os de cada nome, em ordem de codigo. Para ao passar de {@link #MAX_ASSETS}: o
     * excedente so marca o corte, e uma mensagem cheia de codigos nao vira uma consulta por codigo.
     */
    private Map<String, Optional<MarketAsset>> resolve(AssetMentions.Mentions mentions) {
        Map<String, Optional<MarketAsset>> assets = new LinkedHashMap<>();
        for (String code : mentions.codes()) {
            if (assets.size() > MAX_ASSETS) {
                break;
            }
            assets.put(code, assetRepository.findByCodeAndActiveTrue(code));
        }
        for (String root : mentions.roots()) {
            if (assets.size() > MAX_ASSETS) {
                break;
            }
            assetRepository.findByCodeStartingWithAndTypeAndActiveTrue(root, MarketAssetType.STOCK)
                    .stream().filter(a -> AssetMentions.root(a.getCode()).equals(root))
                    .sorted(Comparator.comparing(MarketAsset::getCode))
                    .forEach(a -> assets.put(a.getCode(), Optional.of(a)));
        }
        return assets;
    }

    private Asset asset(MarketAsset a) {
        return new Asset(a.getCode(), true, a.getName(), a.getType(), a.getSector(), a.getPrice(), a.getChangePercent(),
                a.getSyncedAt(), isOutdated(LocalDate.ofInstant(a.getSyncedAt(), SAO_PAULO)), provider.source(),
                history(a.getCode()));
    }

    private History history(String code) {
        try {
            return summarize(historyService.history(code));
        } catch (RuntimeException e) {
            log.warn("Historico nao lido para o chat: {}", e.getClass().getSimpleName());
            return History.empty(AssetHistoryDTO.Status.UNAVAILABLE, provider.source());
        }
    }

    private History summarize(AssetHistoryDTO history) {
        List<Point> points = history.points();
        if (points.isEmpty()) {
            return History.empty(history.status(), history.source());
        }
        Point first = points.getFirst();
        Point last = points.getLast();
        LocalDate monthAgo = last.date().minusDays(MONTH_DAYS);
        Point base = points.stream().filter(p -> !p.date().isAfter(monthAgo)).reduce((a, b) -> b).orElse(null);
        Comparator<Point> byClose = Comparator.comparing(Point::close);
        return new History(history.status(), first, last, points.size() > 1 ? change(first, last) : null,
                base == null ? null : change(base, last), points.stream().min(byClose).orElseThrow(),
                points.stream().max(byClose).orElseThrow(), isOutdated(last.date()), history.source());
    }

    /** Variacao percentual, com 2 casas. */
    private static BigDecimal change(Point from, Point to) {
        return from.close().signum() == 0 ? null
                : to.close().subtract(from.close()).multiply(BigDecimal.valueOf(100)).divide(from.close(), 2, RoundingMode.HALF_UP);
    }

    private boolean isOutdated(LocalDate date) {
        return date.isBefore(LocalDate.ofInstant(Instant.now(clock), SAO_PAULO).minusDays(PortfolioQuoteService.MAX_QUOTE_AGE_DAYS));
    }

    private record Catalog(Map<String, Optional<MarketAsset>> assets, Instant lastSync) {
    }
}
