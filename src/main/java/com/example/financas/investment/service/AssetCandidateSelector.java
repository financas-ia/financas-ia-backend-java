package com.example.financas.investment.service;

import com.example.financas.investment.domain.entity.AssetQuote;
import com.example.financas.investment.domain.entity.InvestmentAsset;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.AssetsStatus;
import com.example.financas.investment.domain.enums.RiskProfile;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.repository.InvestmentAssetRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Ativos que podem entrar na recomendacao, sem IA: classe indicada, perfil compativel e cotacao recente. */
@Component
public class AssetCandidateSelector {

    static final int MAX_QUOTE_AGE_DAYS = 5;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final InvestmentAssetRepository assetRepository;
    private final AssetQuoteRepository quoteRepository;
    private final Clock clock;

    public AssetCandidateSelector(InvestmentAssetRepository assetRepository, AssetQuoteRepository quoteRepository, Clock clock) {
        this.assetRepository = assetRepository;
        this.quoteRepository = quoteRepository;
        this.clock = clock;
    }

    public record Candidate(InvestmentAsset asset, AssetQuote quote) {
    }

    /** {@code staleQuotes}: algum ativo elegivel ficou de fora por falta de cotacao recente. */
    public record Selection(AssetsStatus status, List<Candidate> candidates, boolean staleQuotes) {
    }

    @Transactional(readOnly = true)
    public Selection select(RiskProfile profile, Collection<AssetClass> indicatedClasses) {
        List<InvestmentAsset> eligible = assetRepository.findByActiveTrueOrderByCodeAsc().stream()
                .filter(a -> indicatedClasses.contains(a.getAssetClass()))
                .filter(a -> a.getMinProfile().ordinal() <= profile.ordinal()).toList();
        if (eligible.isEmpty()) {
            return new Selection(AssetsStatus.NO_ELIGIBLE_ASSET, List.of(), false);
        }
        LocalDate oldest = LocalDate.now(clock.withZone(SAO_PAULO)).minusDays(MAX_QUOTE_AGE_DAYS);
        Map<String, AssetQuote> quotes = quoteRepository.findAllById(eligible.stream().map(InvestmentAsset::getCode).toList())
                .stream().filter(q -> !q.getQuotedAt().isBefore(oldest))
                .collect(Collectors.toMap(AssetQuote::getAssetCode, Function.identity()));
        List<Candidate> candidates = eligible.stream().filter(a -> quotes.containsKey(a.getCode()))
                .map(a -> new Candidate(a, quotes.get(a.getCode()))).toList();
        return new Selection(candidates.isEmpty() ? AssetsStatus.QUOTES_UNAVAILABLE : AssetsStatus.AVAILABLE, candidates,
                candidates.size() < eligible.size());
    }
}
