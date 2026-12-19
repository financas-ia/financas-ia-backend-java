package com.example.financas.config.db;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RlsJpaTransactionManagerTest {

    @Test
    void apply_contextoDeUsuario_gravaGucsSemTrocarDePapel() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        UUID id = UUID.randomUUID();

        RlsJpaTransactionManager.apply(conn, new DbContext.Resolved(id, true, false, null));

        verify(conn).prepareStatement(
                "SELECT set_config('app.current_user_id', ?, true), set_config('app.current_role', ?, true)");
        verify(ps).setString(1, id.toString());
        verify(ps).setString(2, "ADMIN");
        verify(ps).execute();
        verify(conn, never()).createStatement();
    }

    @Test
    void apply_contextoDeSistema_gravaApplicationNameETrocaDePapelLocal() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement ps = mock(PreparedStatement.class);
        Statement st = mock(Statement.class);
        when(conn.prepareStatement(anyString())).thenReturn(ps);
        when(conn.createStatement()).thenReturn(st);

        RlsJpaTransactionManager.apply(conn, new DbContext.Resolved(null, false, true, "job:x"));

        var order = inOrder(ps, st);
        order.verify(ps).setString(1, "");
        order.verify(ps).setString(2, "");
        order.verify(ps).setString(3, "financas:job:x");
        order.verify(ps).execute();
        order.verify(st).execute("SET LOCAL ROLE financas_system");
    }

    @Test
    void applicationName_reasonLongoOuComControle_ehLimitadoESanitizado() {
        String name = RlsJpaTransactionManager.applicationName("a\nb" + "x".repeat(100));

        assertThat(name).hasSize(63).startsWith("financas:a?b");
    }

    private static RlsJpaTransactionManager manager() {
        return new RlsJpaTransactionManager(mock(jakarta.persistence.EntityManagerFactory.class));
    }

    private static Connection connectionOf(String product) throws Exception {
        Connection conn = mock(Connection.class);
        java.sql.DatabaseMetaData meta = mock(java.sql.DatabaseMetaData.class);
        when(conn.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn(product);
        return conn;
    }

    @Test
    void applyContext_h2_ehNoOp() throws Exception {
        Connection conn = connectionOf("H2");

        UserContext.runAs(UUID.randomUUID(), () -> {
            try {
                manager().applyContext(conn);
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
        });

        verify(conn, never()).prepareStatement(anyString());
        verify(conn, never()).createStatement();
    }

    @Test
    void applyContext_bancoDesconhecido_falhaFechado() throws Exception {
        Connection conn = connectionOf("MySQL");

        assertThatThrownBy(() -> manager().applyContext(conn))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MySQL");
    }

    @Test
    void applyContext_postgresComFalhaDeSql_lancaIllegalStateComCausa() throws Exception {
        Connection conn = connectionOf("PostgreSQL");
        SQLException boom = new SQLException("boom");
        when(conn.prepareStatement(anyString())).thenThrow(boom);

        assertThatThrownBy(() -> UserContext.runAs(UUID.randomUUID(), () -> {
            try {
                manager().applyContext(conn);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        })).isInstanceOf(IllegalStateException.class).hasRootCause(boom);
    }

    @Test
    void initContext_falhaNaGravacao_soltaRecursosERelanca() {
        RlsJpaTransactionManager spy = org.mockito.Mockito.spy(manager());
        org.mockito.Mockito.doNothing().when(spy).cleanup(org.mockito.ArgumentMatchers.any());
        Object tx = new Object();
        IllegalStateException failure = new IllegalStateException("falha");

        assertThatThrownBy(() -> spy.initContext(tx, () -> {
            throw failure;
        })).isSameAs(failure);

        verify(spy).cleanup(tx);
    }

    @Test
    void initContext_semFalha_naoSoltaRecursos() {
        RlsJpaTransactionManager spy = org.mockito.Mockito.spy(manager());

        spy.initContext(new Object(), () -> { });

        verify(spy, never()).cleanup(org.mockito.ArgumentMatchers.any());
    }
}
