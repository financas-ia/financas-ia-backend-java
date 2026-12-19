package com.example.financas.config.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.function.Supplier;

/**
 * Executa o bloco com o papel de sistema do banco ({@code SET LOCAL ROLE financas_system}),
 * para operacoes sem usuario logado (ADR-010). Sempre com {@code reason}, registrado em log e em
 * {@code application_name}. As transacoes devem comecar DENTRO do bloco; chamar com transacao ativa lanca
 * {@link IllegalStateException} (o contexto so e lido no inicio da transacao). Reasons com prefixo {@code auth:}
 * logam em DEBUG (rodam a cada requisicao); os demais em INFO.
 */
public final class SystemContext {

    private static final Logger log = LoggerFactory.getLogger(SystemContext.class);

    private SystemContext() {
    }

    public static <T> T run(String reason, Supplier<T> action) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason e obrigatorio no SystemContext");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("SystemContext deve ser chamado fora de transacao: o contexto so vale para transacoes novas");
        }
        if (reason.startsWith("auth:")) {
            log.debug("SystemContext iniciado: {}", reason);
        } else {
            log.info("SystemContext iniciado: {}", reason);
        }
        return DbContext.with(new DbContext.Resolved(null, false, true, reason), action);
    }

    public static void run(String reason, Runnable action) {
        run(reason, () -> {
            action.run();
            return null;
        });
    }
}
