package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.config.InvestmentAiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.investment.config.AllocationProperties;
import com.example.financas.investment.domain.entity.AssetQuote;
import com.example.financas.investment.domain.entity.InvestmentAsset;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.InvestorProfile;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.AssetsStatus;
import com.example.financas.investment.domain.enums.IndicatorCode;
import com.example.financas.investment.domain.enums.RiskProfile;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestmentRecommendationItemRepository;
import com.example.financas.investment.repository.InvestmentRecommendationRepository;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.service.AllocationAdvisor;
import com.example.financas.investment.service.AssetCandidateSelector;
import com.example.financas.investment.service.AssetCandidateSelector.Candidate;
import com.example.financas.investment.service.AssetCandidateSelector.Selection;
import com.example.financas.investment.service.EconomicIndicatorService;
import com.example.financas.investment.service.QuoteRefreshService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvestmentRecommendationServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    private static final RecommendationWriter.Text TEXT = new RecommendationWriter.Text("Diversifica.", "Oscila.");

    private final AiRateLimiter rateLimiter = mock(AiRateLimiter.class);
    private final InvestorProfileRepository profiles = mock(InvestorProfileRepository.class);
    private final InvestmentPositionRepository positions = mock(InvestmentPositionRepository.class);
    private final InvestmentRecommendationRepository recommendations = mock(InvestmentRecommendationRepository.class);
    private final InvestmentRecommendationItemRepository items = mock(InvestmentRecommendationItemRepository.class);
    private final EconomicIndicatorService indicators = mock(EconomicIndicatorService.class);
    private final RecommendationWriter writer = mock(RecommendationWriter.class);
    private final AssetCandidateSelector selector = mock(AssetCandidateSelector.class);
    private final QuoteRefreshService quoteRefresh = mock(QuoteRefreshService.class);
    private final UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        profile(RiskProfile.MODERATE, LocalDate.of(2026, 3, 10));
        portfolio(position("CDB", "1000.00"));
        when(indicators.current()).thenReturn(List.of(new MarketIndicator(IndicatorCode.SELIC_TARGET, 432,
                new BigDecimal("15.000000"), LocalDate.of(2026, 3, 10), NOW)));
        when(selector.select(any(), any())).thenReturn(new Selection(AssetsStatus.NO_ELIGIBLE_ASSET, List.of(), false));
        when(recommendations.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
    }

    private InvestmentRecommendationService service(boolean enabled) {
        return new InvestmentRecommendationService(
                new InvestmentAiProperties(null, new InvestmentAiProperties.Recommendation(enabled,
                        new AiProperties.RateLimit(3, Duration.ofDays(1)))),
                rateLimiter, profiles, positions, recommendations, items,
                new AllocationAdvisor(new AllocationProperties(null)), indicators, selector, quoteRefresh, writer,
                mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void profile(RiskProfile risk, LocalDate validUntil) {
        InvestorProfile p = new InvestorProfile();
        p.setProfile(risk);
        p.setValidUntil(validUntil);
        when(profiles.findByUserIdAndDeletedAtIsNull(user)).thenReturn(Optional.of(p));
    }

    private static InvestmentPosition position(String subtype, String balance) {
        InvestmentPosition p = new InvestmentPosition();
        p.setType("X");
        p.setSubtype(subtype);
        p.setName("Ativo " + subtype);
        p.setBalance(new BigDecimal(balance));
        p.setSyncedAt(NOW);
        return p;
    }

    private void portfolio(InvestmentPosition... list) {
        when(positions.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(user)).thenReturn(List.of(list));
    }

    private void writes(Map<Integer, RecommendationWriter.Text> texts) {
        when(writer.write(anyString(), any())).thenReturn(new RecommendationWriter.Result("gemini-teste", texts));
    }

    @Test
    void recommend_disabled_returns503WithoutAnyCall() {
        assertThatThrownBy(() -> service(false).recommend(user)).isInstanceOf(ServiceUnavailableException.class);

        verifyNoInteractions(rateLimiter, writer, profiles);
    }

    @Test
    void recommend_missingOrExpiredProfile_returns409BeforeLimitAndModel() {
        profile(RiskProfile.MODERATE, LocalDate.of(2026, 3, 9));
        assertThatThrownBy(() -> service(true).recommend(user)).isInstanceOf(ConflictException.class).hasMessageContaining("venceu");

        when(profiles.findByUserIdAndDeletedAtIsNull(user)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service(true).recommend(user)).isInstanceOf(ConflictException.class);

        verifyNoInteractions(rateLimiter, writer);
    }

    @Test
    void recommend_limitExceeded_returns429WithoutCallingTheModel() {
        doThrow(new TooManyRequestsException("limite", 10)).when(rateLimiter)
                .check(eq(user), eq("investment-recommendation"), eq(3), eq(Duration.ofDays(1)));

        assertThatThrownBy(() -> service(true).recommend(user)).isInstanceOf(TooManyRequestsException.class);

        verifyNoInteractions(writer);
    }

    @Test
    void recommend_success_savesAndReturnsBackendNumbers() {
        writes(Map.of(0, TEXT));

        var result = service(true).recommend(user);

        assertThat(result.classes()).extracting(c -> c.assetClass() + ":" + c.recommended() + ":" + c.currentPercent())
                .containsExactly("FIXED_INCOME:false:100.00", "EQUITIES:true:0.00", "REAL_ESTATE_FUNDS:false:0.00");
        assertThat(result.classes().get(1).rationale()).isEqualTo("Diversifica.");
        assertThat(result.indicators()).singleElement().satisfies(i -> assertThat(i.value()).isEqualByComparingTo("15"));
        assertThat(result.balanced()).isFalse();
        assertThat(result.disclaimer()).contains("projeto de testes");
        verify(recommendations).saveAndFlush(any());
        verify(items).saveAllAndFlush(any());
    }

    @Test
    void recommend_promptContext_hasProfileAndPercentsButNoUserId() {
        writes(Map.of(0, TEXT));

        service(true).recommend(user);

        ArgumentCaptor<String> context = ArgumentCaptor.forClass(String.class);
        verify(writer).write(context.capture(), eq(List.of("Classe: Ações e ETFs", "Classe: Fundos imobiliários (FIIs)")));
        assertThat(context.getValue()).contains("Perfil: Moderado", "Renda fixa: 100,00%", "Selic meta (% ao ano): 15%")
                .doesNotContain(user.toString());
    }

    private static Candidate candidate(String code, AssetClass assetClass) {
        return new Candidate(new InvestmentAsset(code, "Nome " + code, assetClass, RiskProfile.MODERATE, true),
                new AssetQuote(code, new BigDecimal("10.500000"), LocalDate.of(2026, 3, 9), "brapi.dev", NOW));
    }

    @Test
    void recommend_withAssets_usesQuoteFromTheDatabase() {
        when(selector.select(RiskProfile.MODERATE, List.of(AssetClass.EQUITIES, AssetClass.REAL_ESTATE_FUNDS)))
                .thenReturn(new Selection(AssetsStatus.AVAILABLE,
                        List.of(candidate("AAAA3", AssetClass.EQUITIES), candidate("FIIS11", AssetClass.REAL_ESTATE_FUNDS)), false));
        writes(Map.of(0, TEXT, 2, TEXT, 3, TEXT));

        var result = service(true).recommend(user);

        assertThat(result.assetsStatus()).isEqualTo(AssetsStatus.AVAILABLE);
        assertThat(result.assets()).as("FII fica de fora: a classe dele nao foi aprovada").singleElement().satisfies(a -> {
            assertThat(a.code()).isEqualTo("AAAA3");
            assertThat(a.price()).isEqualByComparingTo("10.5");
            assertThat(a.quotedAt()).isEqualTo(LocalDate.of(2026, 3, 9));
            assertThat(a.source()).isEqualTo("brapi.dev");
        });
        verifyNoInteractions(quoteRefresh);
    }

    @Test
    void recommend_moreThanFiveAssets_keepsFive() {
        List<Candidate> many = java.util.stream.IntStream.range(0, 8)
                .mapToObj(i -> candidate("AAA" + (char) ('A' + i) + "3", AssetClass.EQUITIES)).toList();
        when(selector.select(any(), any())).thenReturn(new Selection(AssetsStatus.AVAILABLE, many, false));
        Map<Integer, RecommendationWriter.Text> texts = new java.util.LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            texts.put(i, TEXT);
        }
        writes(texts);

        assertThat(service(true).recommend(user).assets()).hasSize(5);
    }

    @Test
    void recommend_quotesUnavailable_returnsClassesAndAsksForRefresh() {
        when(selector.select(any(), any())).thenReturn(new Selection(AssetsStatus.QUOTES_UNAVAILABLE, List.of(), true));
        writes(Map.of(0, TEXT));

        var result = service(true).recommend(user);

        assertThat(result.assetsStatus()).isEqualTo(AssetsStatus.QUOTES_UNAVAILABLE);
        assertThat(result.assets()).isEmpty();
        verify(quoteRefresh).requestRefresh();
    }

    @Test
    void recommend_onlyAssetTextsValid_returns503() {
        when(selector.select(any(), any())).thenReturn(new Selection(AssetsStatus.AVAILABLE,
                List.of(candidate("AAAA3", AssetClass.EQUITIES)), false));
        writes(Map.of(2, TEXT));

        assertThatThrownBy(() -> service(true).recommend(user)).isInstanceOf(ServiceUnavailableException.class);
        verifyNoInteractions(recommendations);
    }

    @Test
    void recommend_noValidItem_returns503AndSavesNothing() {
        writes(Map.of());

        assertThatThrownBy(() -> service(true).recommend(user)).isInstanceOf(ServiceUnavailableException.class);

        verifyNoInteractions(recommendations, items);
    }

    @Test
    void recommend_balancedPortfolio_isSavedWithoutCallingTheModel() {
        portfolio(position("CDB", "70"), position("STOCK", "20"), position("REAL_ESTATE_FUND", "10"));

        var result = service(true).recommend(user);

        assertThat(result.balanced()).isTrue();
        assertThat(result.classes()).noneMatch(c -> c.recommended());
        verifyNoInteractions(writer);
        verify(recommendations).saveAndFlush(any());
    }

    @Test
    void recommend_saveFails_isNotReturned() {
        writes(Map.of(0, TEXT));
        when(items.saveAllAndFlush(any())).thenThrow(new DataIntegrityViolationException("x"));

        assertThatThrownBy(() -> service(true).recommend(user)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void recommend_withoutIndicators_stillWorks() {
        writes(Map.of(1, TEXT));
        when(indicators.current()).thenReturn(List.of());

        var result = service(true).recommend(user);

        assertThat(result.indicators()).isEmpty();
        assertThat(result.classes()).filteredOn(c -> c.recommended())
                .singleElement().satisfies(c -> assertThat(c.assetClass()).isEqualTo(AssetClass.REAL_ESTATE_FUNDS));
        verify(rateLimiter, never()).check(any(), eq("investment-chat"), anyInt(), any());
    }
}
