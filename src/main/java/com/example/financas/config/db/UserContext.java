package com.example.financas.config.db;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Executa o bloco agindo como um usuario especifico, sem privilegio de sistema e sem ADMIN
 * (papel do banco segue {@code financas_app}). Usado, por exemplo, pelo webhook depois de resolver o dono do item.
 * Como no {@link SystemContext}, as transacoes devem comecar dentro do bloco e chamar com transacao ativa lanca {@link IllegalStateException}.
 */
public final class UserContext {

    private UserContext() {
    }

    public static <T> T runAs(UUID userId, Supplier<T> action) {
        if (userId == null) {
            throw new IllegalArgumentException("userId e obrigatorio no UserContext");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("UserContext deve ser chamado fora de transacao: o contexto so vale para transacoes novas");
        }
        return DbContext.with(new DbContext.Resolved(userId, false, false, null), action);
    }

    public static void runAs(UUID userId, Runnable action) {
        runAs(userId, () -> {
            action.run();
            return null;
        });
    }
}
