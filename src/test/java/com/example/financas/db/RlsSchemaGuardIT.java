package com.example.financas.db;

import com.example.financas.config.db.DbContextConfig;
import com.example.financas.config.db.RlsStartupGuard;
import com.example.financas.support.PostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Guardas do ADR-010: toda tabela do schema public (exceto flyway_schema_history) tem RLS ligado e policy;
 * o papel de conexao da aplicacao nao ignora o RLS ({@link RlsStartupGuard}).
 */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.clean-disabled=true",
        "spring.datasource.hikari.maximum-pool-size=1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(FlywayAutoConfiguration.class)
@Import(DbContextConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RlsSchemaGuardIT extends PostgresIT {

    private static final String TABLES_BY_SCHEMA = "SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
            + "WHERE c.relkind IN ('r', 'p') AND n.nspname = ? AND c.relname <> 'flyway_schema_history' ";

    @Autowired
    private JdbcTemplate jdbc;

    private List<String> semRls(String schema) {
        return jdbc.queryForList(TABLES_BY_SCHEMA + "AND NOT c.relrowsecurity ORDER BY 1", String.class, schema);
    }

    @Test
    void schemaPublic_todaTabelaTemRlsLigadoSemForce() {
        assertThat(semRls("public")).isEmpty();
        assertThat(jdbc.queryForList(TABLES_BY_SCHEMA + "AND c.relforcerowsecurity", String.class, "public")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = 'public' AND c.relkind = 'r' AND c.relrowsecurity", Integer.class)).isEqualTo(17);
    }

    @Test
    void schemaPublic_todaTabelaTemPolicyParaOSistema() {
        List<String> semPolicyDoSistema = jdbc.queryForList(TABLES_BY_SCHEMA
                + "AND NOT EXISTS (SELECT 1 FROM pg_policies p WHERE p.schemaname = n.nspname AND p.tablename = c.relname "
                + "AND p.roles::text = '{financas_system}') ORDER BY 1", String.class, "public");
        assertThat(semPolicyDoSistema).isEmpty();
    }

    @Test
    void policiesDoApp_naoUsamIsAdminEmTabelasFinanceiras() {
        List<String> policies = jdbc.queryForList(
                "SELECT tablename || '.' || policyname FROM pg_policies WHERE schemaname = 'public' "
                        + "AND tablename NOT IN ('users') AND (qual LIKE '%is_admin%' OR with_check LIKE '%is_admin%')", String.class);
        assertThat(policies).isEmpty();
    }

    @Test
    void usersInsert_foiRevogadoDoPapelDaAplicacao() {
        assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_app', 'users', 'INSERT')", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_app', 'users', 'SELECT, UPDATE, DELETE')", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_system', 'users', 'INSERT')", Boolean.class)).isTrue();
    }

    @Test
    void tabelaNovaSemRls_eDetectadaPeloGuarda() {
        // O app nao cria tabelas no public: simula com uma tabela temporaria (schema pg_temp da sessao).
        jdbc.execute("CREATE TEMP TABLE tabela_sem_rls (id int)");
        try {
            String tempSchema = jdbc.queryForObject("SELECT nspname FROM pg_namespace WHERE oid = pg_my_temp_schema()", String.class);
            assertThat(semRls(tempSchema)).containsExactly("tabela_sem_rls");

            jdbc.execute("ALTER TABLE tabela_sem_rls ENABLE ROW LEVEL SECURITY");
            assertThat(semRls(tempSchema)).isEmpty();
        } finally {
            jdbc.execute("DROP TABLE IF EXISTS pg_temp.tabela_sem_rls");
        }
    }

    @Test
    void startupGuard_papelDaAplicacao_passa() {
        assertThatCode(() -> RlsStartupGuard.verify(jdbc)).doesNotThrowAnyException();
    }

    @Test
    void startupGuard_papelDonoOuSuperusuario_derrubaOBootComMensagemClara() {
        JdbcTemplate owner = new JdbcTemplate(ownerDataSource());
        assertThatThrownBy(() -> RlsStartupGuard.verify(owner))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RLS inoperante")
                .hasMessageContaining("superusuario")
                .hasMessageContaining("dono de tabelas")
                .hasMessageContaining("financas_app");
    }
}
