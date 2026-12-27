package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.config.InvestmentAiProperties;
import com.example.financas.ia.domain.dto.PortfolioExplanationDTO;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.service.PortfolioAnalysisService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.money.BrFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Explica a analise da carteira em linguagem simples. Os fatos vem do backend; o modelo recebe so os numeros das observacoes,
 * o nivel de experiencia e os indicadores, sem nome de ativo nem de emissor.
 */
@Service
public class PortfolioExplanationService {

    private final InvestmentAiProperties properties;
    private final AiRateLimiter rateLimiter;
    private final PortfolioAnalysisService analysisService;
    private final InvestorProfileRepository profileRepository;
    private final PortfolioExplanationWriter writer;
    private final TransactionTemplate readOnly;

    public PortfolioExplanationService(InvestmentAiProperties properties, AiRateLimiter rateLimiter,
                                       PortfolioAnalysisService analysisService, InvestorProfileRepository profileRepository,
                                       PortfolioExplanationWriter writer, PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.analysisService = analysisService;
        this.profileRepository = profileRepository;
        this.writer = writer;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    public PortfolioExplanationDTO explain(UUID userId) {
        PortfolioAnalysisDTO analysis = analysisService.analyze(userId);
        List<PortfolioAnalysisDTO.Observation> observations = analysis.observations();
        if (observations.isEmpty()) {
            throw new ConflictException("Não há investimentos na carteira para analisar");
        }
        AiProperties.RateLimit limit = properties.analysis().rateLimit();
        rateLimiter.check(userId, PortfolioExplanationWriter.OPERATION, limit.max(), limit.window());

        String experience = readOnly.execute(status -> profileRepository.findByUserIdAndDeletedAtIsNull(userId)
                .map(p -> InvestmentContextBuilder.experience(p.getExperience())).orElse(InvestmentContextBuilder.experience(null)));
        var texts = writer.write(context(experience, analysis), observations.stream()
                .map(o -> o.title() + ". " + o.fact() + " " + o.meaning()).toList());
        if (texts.isEmpty()) {
            throw new ServiceUnavailableException("O modelo não devolveu nenhum texto válido");
        }
        return new PortfolioExplanationDTO(analysis, texts.entrySet().stream()
                .map(e -> new PortfolioExplanationDTO.Explanation(observations.get(e.getKey()).code(), e.getValue())).toList());
    }

    private static String context(String experience, PortfolioAnalysisDTO analysis) {
        StringBuilder sb = new StringBuilder("Experiência da pessoa com investimentos: ").append(experience).append('\n');
        analysis.indicators().forEach(i -> sb.append(i.label()).append(": ")
                .append(i.value().stripTrailingZeros().toPlainString().replace('.', ',')).append("%, em ")
                .append(BrFormat.date(i.referenceDate())).append('\n'));
        return sb.toString();
    }
}
