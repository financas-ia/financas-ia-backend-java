package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Analise da carteira, calculada a cada chamada e sem IA. */
@Service
public class PortfolioAnalysisService {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final InvestmentPositionRepository positionRepository;
    private final EconomicIndicatorService indicatorService;
    private final TransactionTemplate readOnly;
    private final Clock clock;

    public PortfolioAnalysisService(InvestmentPositionRepository positionRepository, EconomicIndicatorService indicatorService,
                                    PlatformTransactionManager transactionManager, Clock clock) {
        this.positionRepository = positionRepository;
        this.indicatorService = indicatorService;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.clock = clock;
    }

    /** Fora de transacao: os indicadores podem exigir HTTP. */
    public PortfolioAnalysisDTO analyze(UUID userId) {
        List<InvestmentPosition> positions = readOnly.execute(status ->
                positionRepository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId));
        return analyze(positions, indicatorService.current());
    }

    /** Sobre posicoes e indicadores ja lidos: nao consulta o banco nem o Banco Central. */
    public PortfolioAnalysisDTO analyze(List<InvestmentPosition> positions, List<MarketIndicator> indicators) {
        return PortfolioAnalyzer.analyze(positions, indicators, LocalDate.now(clock.withZone(SAO_PAULO)));
    }
}
