package com.example.financas.config.db;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Grava o contexto de banco no inicio de cada transacao nova (ADR-010), na mesma conexao da transacao.
 * Tudo e local a transacao ({@code set_config(..., true)} e {@code SET LOCAL ROLE}): o Postgres desfaz no
 * commit/rollback, entao nada vaza para a proxima requisicao que reutilize a conexao do pool.
 * No H2 dos testes unitarios nada e feito; outro banco que nao seja PostgreSQL lanca erro (falha fechada).
 */
public class RlsJpaTransactionManager extends JpaTransactionManager {

    private static final Logger log = LoggerFactory.getLogger(RlsJpaTransactionManager.class);

    static final String SYSTEM_ROLE = "financas_system";
    private static final int APPLICATION_NAME_MAX = 63;

    private volatile Boolean apply;

    public RlsJpaTransactionManager(EntityManagerFactory emf) {
        super(emf);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        initContext(transaction, () -> {
            EntityManagerHolder holder = (EntityManagerHolder)
                    TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
            if (holder != null) {
                holder.getEntityManager().unwrap(Session.class).doWork(this::applyContext);
            }
        });
    }

    /** Roda a gravacao do contexto; se falhar depois de a transacao abrir, solta os recursos para nao vazar conexao. */
    void initContext(Object transaction, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            cleanup(transaction);
            throw e;
        }
    }

    void cleanup(Object transaction) {
        doCleanupAfterCompletion(transaction);
    }

    void applyContext(Connection connection) throws SQLException {
        if (!shouldApply(connection)) {
            return;
        }
        DbContext.resolve().ifPresent(ctx -> {
            try {
                apply(connection, ctx);
            } catch (SQLException e) {
                throw new IllegalStateException("Falha ao gravar o contexto de banco da transacao", e);
            }
        });
    }

    /** PostgreSQL aplica; H2 (testes unitarios) e no-op; qualquer outro banco falha fechado. */
    private boolean shouldApply(Connection connection) throws SQLException {
        Boolean cached = apply;
        if (cached == null) {
            String product = connection.getMetaData().getDatabaseProductName();
            if ("PostgreSQL".equals(product)) {
                cached = true;
            } else if ("H2".equals(product)) {
                cached = false;
            } else {
                throw new IllegalStateException("Banco nao suportado pelo contexto de RLS: " + product);
            }
            apply = cached;
        }
        return cached;
    }

    static void apply(Connection connection, DbContext.Resolved ctx) throws SQLException {
        List<String> values = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT set_config('app.current_user_id', ?, true), set_config('app.current_role', ?, true)");
        values.add(ctx.userId() == null ? "" : ctx.userId().toString());
        values.add(ctx.admin() ? "ADMIN" : "");
        if (ctx.system()) {
            sql.append(", set_config('application_name', ?, true)");
            values.add(applicationName(ctx.reason()));
        }
        try (PreparedStatement ps = connection.prepareStatement(sql.toString())) {
            for (int i = 0; i < values.size(); i++) {
                ps.setString(i + 1, values.get(i));
            }
            ps.execute();
        }
        if (ctx.system()) {
            try (Statement st = connection.createStatement()) {
                st.execute("SET LOCAL ROLE " + SYSTEM_ROLE);
            }
            log.debug("Transacao em contexto de sistema: {}", ctx.reason());
        }
    }

    /** {@code application_name} aceita ate 63 caracteres; troca caracteres de controle para nao poluir o log do Postgres. */
    static String applicationName(String reason) {
        String name = "financas:" + (reason == null ? "" : reason).replaceAll("[^\\x20-\\x7E]", "?");
        return name.length() > APPLICATION_NAME_MAX ? name.substring(0, APPLICATION_NAME_MAX) : name;
    }
}
