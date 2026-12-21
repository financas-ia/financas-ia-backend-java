package com.example.financas.ia.job;

import com.example.financas.config.db.SystemContext;
import com.example.financas.ia.domain.IaSource;
import com.example.financas.ia.service.InsightService;
import com.example.financas.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * Job mensal (dia 1, 06:00, America/Sao_Paulo): gera o insight do mes anterior fechado para cada usuario.
 * Usuarios paginados por id; cada usuario e independente (falha e registrada e o lote segue; nada e gravado
 * para quem falhou). O Gemini nunca e chamado dentro de transacao: o {@link InsightService} abre transacoes curtas.
 */
@Component
public class InsightJob {

    private static final Logger log = LoggerFactory.getLogger(InsightJob.class);

    private final UserRepository userRepository;
    private final InsightService insightService;
    private final int batchSize;

    public InsightJob(UserRepository userRepository,
                      InsightService insightService,
                      @Value("${financas.ai.insights.batch-size:500}") int batchSize) {
        this.userRepository = userRepository;
        this.insightService = insightService;
        this.batchSize = batchSize;
    }

    @Scheduled(cron = "0 0 6 1 * ?", zone = "America/Sao_Paulo")
    public void generateMonthlyInsights() {
        YearMonth month = this.insightService.previousMonth();

        SystemContext.run("job:insights-monthly", () -> {
            log.info("Job mensal de insights iniciado: {}", month);
            int total = 0;
            int generated = 0;
            int failed = 0;
            UUID lastId = null;
            List<UUID> ids;
            do {
                ids = this.userRepository.findAllIds(lastId, Pageable.ofSize(this.batchSize));
                for (UUID id : ids) {
                    try {
                        if (this.insightService.generateForUser(id, month, IaSource.SCHEDULED).isPresent()) {
                            generated++;
                        }
                    } catch (RuntimeException ex) {
                        failed++;
                        log.warn("Falha ao gerar insight do usuario {}: {}", id, ex.getClass().getSimpleName());
                    }
                }
                if (!ids.isEmpty()) {
                    lastId = ids.get(ids.size() - 1);
                    total += ids.size();
                }
            } while (!ids.isEmpty());
            log.info("Job mensal de insights concluido: {} usuarios, {} gerados, {} falhas", total, generated, failed);
        });
    }
}
