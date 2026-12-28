package com.example.financas.report.job;

import com.example.financas.config.db.SystemContext;
import com.example.financas.report.service.ExpenseReportClosingService;
import com.example.financas.report.service.ReportPeriod;
import com.example.financas.shared.metrics.JobMetrics;
import com.example.financas.user.repository.UserRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * Job diario (05:00, America/Sao_Paulo): a partir do dia 5 fecha o mes anterior de quem ainda nao tem fechamento e
 * revisa os fechamentos dentro do periodo de ajuste (ADR-016). Rodar todo dia recupera falhas. Cada usuario tem a
 * propria transacao, aberta pelo {@link ExpenseReportClosingService} dentro do contexto de sistema.
 */
@Component
public class ExpenseReportJob {

    private static final Logger log = LoggerFactory.getLogger(ExpenseReportJob.class);
    static final int CLOSING_DAY = 5;
    private static final int MAX_ADJUSTMENT_DAYS = 3650;

    private final UserRepository userRepository;
    private final ExpenseReportClosingService closingService;
    private final Clock clock;
    private final JobMetrics jobMetrics;
    private final int adjustmentDays;
    private final int batchSize;

    public ExpenseReportJob(UserRepository userRepository,
                            ExpenseReportClosingService closingService,
                            Clock clock,
                            MeterRegistry meterRegistry,
                            @Value("${financas.reports.closing.adjustment-days:60}") int adjustmentDays,
                            @Value("${financas.reports.closing.batch-size:500}") int batchSize) {
        if (adjustmentDays < 1 || adjustmentDays > MAX_ADJUSTMENT_DAYS) {
            throw new IllegalArgumentException(
                    "financas.reports.closing.adjustment-days deve estar entre 1 e " + MAX_ADJUSTMENT_DAYS);
        }
        if (batchSize < 1) {
            throw new IllegalArgumentException("financas.reports.closing.batch-size deve ser positivo");
        }
        this.userRepository = userRepository;
        this.closingService = closingService;
        this.clock = clock;
        this.jobMetrics = new JobMetrics(meterRegistry);
        this.adjustmentDays = adjustmentDays;
        this.batchSize = batchSize;
    }

    @Scheduled(cron = "0 0 5 * * *", zone = "America/Sao_Paulo")
    public void closeAndReview() {
        LocalDate today = LocalDate.now(this.clock.withZone(ReportPeriod.SAO_PAULO));
        YearMonth monthToClose = today.getDayOfMonth() >= CLOSING_DAY ? YearMonth.from(today).minusMonths(1) : null;
        // Um mes esta no periodo de ajuste se o ultimo dia dele nao e anterior a hoje menos o periodo.
        YearMonth reviewFrom = YearMonth.from(today.minusDays(this.adjustmentDays));

        this.jobMetrics.run("job.report", "expense-closing", () -> SystemContext.run("job:expense-report-closing", () -> {
            log.info("Job de fechamento de relatorios iniciado: {}", today);
            int total = 0;
            int created = 0;
            int revised = 0;
            int failed = 0;
            UUID lastId = null;
            List<UUID> ids;
            do {
                ids = this.userRepository.findAllIds(lastId, Pageable.ofSize(this.batchSize));
                for (UUID id : ids) {
                    try {
                        ExpenseReportClosingService.ReviewResult result =
                                this.closingService.closeAndReview(id, monthToClose, reviewFrom);
                        created += result.created();
                        revised += result.revised();
                    } catch (RuntimeException ex) {
                        failed++;
                        log.warn("Falha no fechamento do usuario {}: {}", id, ex.getClass().getSimpleName());
                    }
                }
                if (!ids.isEmpty()) {
                    lastId = ids.get(ids.size() - 1);
                    total += ids.size();
                }
            } while (!ids.isEmpty());
            log.info("Job de fechamento concluido: {} usuarios, {} criados, {} revisados, {} falhas",
                    total, created, revised, failed);
        }));
    }
}
