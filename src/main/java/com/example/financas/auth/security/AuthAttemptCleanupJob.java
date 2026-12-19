package com.example.financas.auth.security;

import com.example.financas.config.db.SystemContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/** Apaga de hora em hora as janelas de {@code auth_attempts} vencidas ha mais de 1 h. */
@Component
public class AuthAttemptCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(AuthAttemptCleanupJob.class);

    static final String REASON = "job:auth-attempts-cleanup";

    private final AuthAttemptService service;

    public AuthAttemptCleanupJob(AuthAttemptService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 0 * * * *", zone = "America/Sao_Paulo")
    public void run() {
        Supplier<Integer> action = service::deleteExpired;
        int removed = SystemContext.run(REASON, action);
        log.info("Limpeza de auth_attempts: {} linhas removidas", removed);
    }
}
