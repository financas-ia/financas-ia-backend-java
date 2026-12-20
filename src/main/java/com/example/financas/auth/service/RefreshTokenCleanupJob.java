package com.example.financas.auth.service;

import com.example.financas.config.db.SystemContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/** Limpeza diaria de {@code refresh_tokens}: expirados ha mais de 7 dias ou revogados ha mais de 30. */
@Component
public class RefreshTokenCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleanupJob.class);

    static final String REASON = "job:refresh-token-cleanup";

    private final RefreshTokenService service;
    private final TransactionTemplate tx;

    public RefreshTokenCleanupJob(RefreshTokenService service, PlatformTransactionManager transactionManager) {
        this.service = service;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Scheduled(cron = "0 30 3 * * *", zone = "America/Sao_Paulo")
    public void run() {
        // O contexto de sistema abre antes da transacao (so e lido no inicio dela).
        Supplier<Integer> action = () -> tx.execute(status -> service.deleteStale());
        Integer removed = SystemContext.run(REASON, action);
        log.info("Limpeza de refresh_tokens: {} linhas removidas", removed);
    }
}
