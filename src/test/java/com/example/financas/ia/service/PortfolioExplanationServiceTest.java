package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.config.InvestmentAiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Observation;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Slice;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Topic;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.service.PortfolioAnalysisService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PortfolioExplanationServiceTest {

    private final AiRateLimiter rateLimiter = mock(AiRateLimiter.class);
    private final PortfolioAnalysisService analysisService = mock(PortfolioAnalysisService.class);
    private final PortfolioExplanationWriter writer = mock(PortfolioExplanationWriter.class);
    private final UUID user = UUID.randomUUID();
    private final PortfolioExplanationService service = new PortfolioExplanationService(
            new InvestmentAiProperties(null, new InvestmentAiProperties.Analysis(null)), rateLimiter, analysisService,
            mock(InvestorProfileRepository.class), writer, mock(PlatformTransactionManager.class));

    private void analysis(Observation... observations) {
        when(analysisService.analyze(user)).thenReturn(new PortfolioAnalysisDTO(BigDecimal.TEN, null, List.of(),
                List.of(new Slice(null, "Banco Sigiloso", BigDecimal.TEN, BigDecimal.TEN)), List.of(), List.of(), List.of(),
                List.of(), List.of(observations), "aviso"));
    }

    private static Observation observation(Topic topic) {
        return new Observation(topic, "Título", "Fato 80,00%.", "Significado.", "Pergunta?");
    }

    @Test
    void explain_success_linksTextToObservationAndHidesNamesFromTheModel() {
        analysis(observation(Topic.CLASSES), observation(Topic.LARGEST_ISSUER));
        when(writer.write(anyString(), any())).thenReturn(Map.of(1, "Texto."));

        var result = service.explain(user);

        assertThat(result.explanations()).singleElement().satisfies(e -> {
            assertThat(e.code()).isEqualTo(Topic.LARGEST_ISSUER);
            assertThat(e.text()).isEqualTo("Texto.");
        });
        verify(rateLimiter).check(user, "investment-analysis", 10, Duration.ofDays(1));
        ArgumentCaptor<String> context = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> sent = ArgumentCaptor.forClass(List.class);
        verify(writer).write(context.capture(), sent.capture());
        assertThat(context.getValue() + sent.getValue()).contains("iniciante", "Fato 80,00%.")
                .doesNotContain("Banco Sigiloso").doesNotContain(user.toString());
    }

    @Test
    void explain_emptyPortfolio_returns409WithoutSpendingTheLimit() {
        analysis();

        assertThatThrownBy(() -> service.explain(user)).isInstanceOf(ConflictException.class);
        verifyNoInteractions(rateLimiter, writer);
    }

    @Test
    void explain_noValidText_returns503() {
        analysis(observation(Topic.CLASSES));
        when(writer.write(anyString(), any())).thenReturn(Map.of());

        assertThatThrownBy(() -> service.explain(user)).isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void explain_limitExceeded_doesNotCallTheModel() {
        analysis(observation(Topic.CLASSES));
        AiProperties.RateLimit limit = new AiProperties.RateLimit(10, Duration.ofDays(1));
        doThrow(new TooManyRequestsException("limite", 5)).when(rateLimiter)
                .check(user, "investment-analysis", limit.max(), limit.window());

        assertThatThrownBy(() -> service.explain(user)).isInstanceOf(TooManyRequestsException.class);
        verifyNoInteractions(writer);
    }
}
