package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.PortfolioQuotesDTO;
import com.example.financas.investment.domain.dto.PortfolioQuotesDTO.Quote;
import com.example.financas.investment.domain.entity.AssetQuote;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.shared.money.MoneyUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Cotacoes gravadas dos ativos da propria carteira. A leitura nunca espera a fonte externa. */
@Service
public class PortfolioQuoteService {

    static final int MAX_QUOTE_AGE_DAYS = 5;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final InvestmentPositionRepository positionRepository;
    private final AssetQuoteRepository quoteRepository;
    private final QuoteRefreshService refreshService;
    private final TransactionTemplate readOnly;
    private final Clock clock;

    public PortfolioQuoteService(InvestmentPositionRepository positionRepository, AssetQuoteRepository quoteRepository,
                                 QuoteRefreshService refreshService, PlatformTransactionManager transactionManager, Clock clock) {
        this.positionRepository = positionRepository;
        this.quoteRepository = quoteRepository;
        this.refreshService = refreshService;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.clock = clock;
    }

    public PortfolioQuotesDTO quotes(UUID userId) {
        PortfolioQuotesDTO result = readOnly.execute(status -> read(userId));
        if (result.incomplete()) {
            refreshService.requestRefresh();
        }
        return result;
    }

    private PortfolioQuotesDTO read(UUID userId) {
        Map<String, List<InvestmentPosition>> byCode = positionRepository
                .findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId).stream()
                .filter(p -> B3Ticker.isQuotable(p.getType(), p.getSubtype(), p.getCode()))
                .collect(Collectors.groupingBy(InvestmentPosition::getCode, TreeMap::new, Collectors.toList()));
        Map<String, AssetQuote> stored = quoteRepository.findAllById(byCode.keySet()).stream()
                .collect(Collectors.toMap(AssetQuote::getAssetCode, Function.identity()));
        LocalDate oldest = LocalDate.now(clock.withZone(SAO_PAULO)).minusDays(MAX_QUOTE_AGE_DAYS);
        List<Quote> quotes = new ArrayList<>();
        byCode.forEach((code, positions) -> quotes.add(quote(code, positions, stored.get(code))));
        return new PortfolioQuotesDTO(quotes, quotes.stream().anyMatch(q -> q.quotedAt() == null || q.quotedAt().isBefore(oldest)));
    }

    /** O mesmo ativo em mais de uma instituicao vira uma linha; falta de quantidade em uma delas deixa o total nulo. */
    private static Quote quote(String code, List<InvestmentPosition> positions, AssetQuote quote) {
        boolean known = positions.stream().allMatch(p -> p.getQuantity() != null);
        BigDecimal quantity = known
                ? positions.stream().map(InvestmentPosition::getQuantity).reduce(BigDecimal.ZERO, BigDecimal::add) : null;
        String name = positions.getFirst().getName();
        if (quote == null) {
            return new Quote(code, name, quantity, null, null, null, null);
        }
        BigDecimal marketValue = quantity == null ? null : MoneyUtil.scale(quantity.multiply(quote.getPrice()));
        return new Quote(code, name, quantity, quote.getPrice(), marketValue, quote.getQuotedAt(), quote.getSource());
    }
}
