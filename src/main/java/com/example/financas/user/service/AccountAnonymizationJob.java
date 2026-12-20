package com.example.financas.user.service;

import com.example.financas.config.db.SystemContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/** Job diario: anonimiza as contas com a carencia de exclusao vencida (contexto de sistema, transacao por usuario). */
@Component
public class AccountAnonymizationJob {

    private static final Logger log = LoggerFactory.getLogger(AccountAnonymizationJob.class);

    static final String REASON = "job:account-anonymization";

    private final AccountAnonymizationService service;

    public AccountAnonymizationJob(AccountAnonymizationService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 15 4 * * *", zone = "America/Sao_Paulo")
    public void run() {
        // O contexto de sistema abre antes das transacoes (o service abre uma por usuario dentro do bloco).
        Supplier<Integer> action = service::anonymizeDue;
        Integer done = SystemContext.run(REASON, action);
        log.info("Anonimizacao de contas: {} contas anonimizadas", done);
    }
}
