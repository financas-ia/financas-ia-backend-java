package com.example.financas.db;

import com.example.financas.support.PostgresIT;
import org.flywaydb.core.Flyway;
import com.example.financas.config.db.DbContextConfig;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prova que as migrations casam com as entidades: Flyway migra um Postgres vazio e o Hibernate
 * sobe com {@code ddl-auto=validate} (qualquer divergencia de tabela, coluna ou tipo reprova o contexto).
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
class SchemaMigrationIT extends PostgresIT {

    private static final List<String> TABLES = List.of(
            "users", "refresh_tokens", "password_recovery", "two_factor_codes",
            "tb_items", "account", "tb_transactions", "budget", "forecast", "tb_ia", "auth_attempts",
            "category", "pluggy_category_map", "email_change_requests", "webhook_event", "category_rule",
            "email_verification_tokens", "investment_position",
            "investor_profile", "market_indicator", "investment_recommendation", "investment_recommendation_item",
            "asset_quote", "market_data_usage", "expense_report", "expense_report_category",
            "market_asset", "asset_price_history");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Value("${spring.flyway.clean-disabled}")
    private boolean cleanDisabled;

    @Test
    void contexto_comMigrationsEValidate_sobeSemDivergenciaComAsEntidades() {
        // Se chegou aqui, o Hibernate validou o schema criado pelo Flyway.
        // Se chegou aqui, o Hibernate validou o schema criado pelo Flyway. O container e compartilhado
        // entre os ITs, entao a versao final e provada pelos objetos da V3, vistos pela conexao do app.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace "
                        + "WHERE n.nspname = 'app' AND p.proname IN ('current_user_id', 'is_admin')", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT has_function_privilege('financas_app', 'app.current_user_id()', 'EXECUTE')", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT has_function_privilege('financas_app', 'app.is_admin()', 'EXECUTE')", Boolean.class)).isTrue();
    }

    @Test
    void flyway_cleanDisabled_ehTrue() {
        assertThat(cleanDisabled).isTrue();
        assertThat(flyway.getConfiguration().isCleanDisabled()).isTrue();
    }

    @Test
    void pool_conectaComoPapelDaAplicacao() {
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo(APP_ROLE);
    }

    @Test
    void schema_contemAsTabelasEOsIndexesEsperados() {
        List<String> tables = jdbc.queryForList(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'",
                String.class);
        assertThat(tables).containsExactlyInAnyOrderElementsOf(TABLES);

        List<String> indexes = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class);
        assertThat(indexes).contains("idx_account_item_id", "idx_transaction_account_id",
                "idx_transaction_date", "idx_items_users_id", "idx_auth_attempts_window_started_at");

        List<String> uniques = jdbc.queryForList(
                "SELECT conname FROM pg_constraint WHERE contype = 'u'", String.class);
        assertThat(uniques).contains("uk_budget_user_month", "uk_auth_attempts_scope_key");
        assertThat(indexes).contains("uk_users_email_active", "uk_users_cpf_active", "uk_tb_ia_user_month");
    }

    @Test
    void transactions_v27_cardMovementAnulavelSemDefaultComCheck() {
        assertThat(jdbc.queryForObject(
                "SELECT is_nullable || ':' || coalesce(column_default, '') FROM information_schema.columns "
                        + "WHERE table_name = 'tb_transactions' AND column_name = 'card_movement'", String.class))
                .isEqualTo("YES:");
        assertThat(jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'ck_tb_transactions_card_movement'",
                String.class)).contains("BILL_PAYMENT", "REFUND");
    }

    @Test
    void transactions_v31_ownTransferObrigatorioEMapaCompleto() {
        assertThat(jdbc.queryForObject(
                "SELECT is_nullable || ':' || column_default FROM information_schema.columns "
                        + "WHERE table_name = 'tb_transactions' AND column_name = 'own_transfer'", String.class))
                .isEqualTo("NO:false");
        assertThat(jdbc.queryForList(
                "SELECT c.name FROM pluggy_category_map m JOIN category c ON c.id = m.category_id "
                        + "WHERE m.pluggy_category IN ('same person transfer - pix', 'same person transfer - ted')",
                String.class)).containsExactly("Transferências", "Transferências");
    }

    @Test
    void transactions_v34_removedAtAnulavelSemDefault() {
        assertThat(jdbc.queryForObject(
                "SELECT data_type || ':' || datetime_precision || ':' || is_nullable || ':' || coalesce(column_default, '') "
                        + "FROM information_schema.columns "
                        + "WHERE table_name = 'tb_transactions' AND column_name = 'removed_at'", String.class))
                .isEqualTo("timestamp with time zone:6:YES:");
    }

    @Test
    void expenseReport_v35_constraintsIndexPoliciesEGrants() {
        assertThat(jdbc.queryForList(
                "SELECT conname FROM pg_constraint WHERE conrelid IN ('public.expense_report'::regclass, "
                        + "'public.expense_report_category'::regclass)", String.class))
                .contains("uk_expense_report_user_month", "uk_expense_report_category",
                        "fk_expense_report_user_id", "fk_expense_report_category_report_id",
                        "fk_expense_report_category_user_id", "ck_expense_report_first_day",
                        "ck_expense_report_totals", "ck_expense_report_category_kind",
                        "ck_expense_report_category_total");
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class))
                .contains("idx_expense_report_category_user_id");
        assertThat(jdbc.queryForList(
                "SELECT policyname FROM pg_policies WHERE schemaname = 'public' AND tablename LIKE 'expense_report%'",
                String.class)).containsExactlyInAnyOrder("expense_report_owner", "expense_report_system",
                "expense_report_category_owner", "expense_report_category_system");
        for (String table : List.of("expense_report", "expense_report_category")) {
            for (String role : List.of("financas_app", "financas_system")) {
                assertThat(jdbc.queryForObject("SELECT has_table_privilege('" + role + "', '" + table
                        + "', 'SELECT, INSERT, UPDATE, DELETE')", Boolean.class)).isTrue();
            }
        }
    }

    @Test
    void items_v36_cargaCompletaObrigatoriaComPadraoFalse() {
        assertThat(jdbc.queryForObject(
                "SELECT is_nullable || ':' || column_default FROM information_schema.columns "
                        + "WHERE table_name = 'tb_items' AND column_name = 'full_sync_required'", String.class))
                .isEqualTo("NO:false");
    }

    @Test
    void categoryRule_v39_regraAutomaticaNascePorOpcaoESemNovasPermissoes() {
        String column = "SELECT is_nullable || ':' || coalesce(column_default, '') FROM information_schema.columns "
                + "WHERE table_name = ? AND column_name = ?";
        assertThat(jdbc.queryForObject(column, String.class, "category_rule", "auto_type")).isEqualTo("YES:");
        assertThat(jdbc.queryForObject(column, String.class, "category_rule", "conflict_at")).isEqualTo("YES:");
        assertThat(jdbc.queryForObject(column, String.class, "tb_transactions", "category_by_rule"))
                .isEqualTo("NO:false");
        assertThat(jdbc.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'ck_category_rule_auto_type'",
                String.class)).contains("DEBIT", "CREDIT");
        assertThat(jdbc.queryForList(
                "SELECT policyname FROM pg_policies WHERE schemaname = 'public' AND tablename = 'category_rule'",
                String.class)).containsExactlyInAnyOrder("category_rule_owner", "category_rule_system");
        for (String role : List.of("financas_app", "financas_system")) {
            for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "DELETE")) {
                assertThat(jdbc.queryForObject("SELECT has_table_privilege('" + role + "', 'category_rule', '"
                        + privilege + "')", Boolean.class)).isTrue();
            }
        }
    }

    @Test
    void marketAsset_v37_appSoLeESistemaGrava() {
        for (String table : List.of("market_asset", "asset_price_history")) {
            assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_app', '" + table + "', 'SELECT')", Boolean.class)).isTrue();
            for (String privilege : List.of("INSERT", "UPDATE", "DELETE")) {
                assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_app', '" + table + "', '" + privilege + "')",
                        Boolean.class)).as("financas_app nao pode %s em %s", privilege, table).isFalse();
            }
            for (String privilege : List.of("SELECT", "INSERT", "UPDATE")) {
                assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_system', '" + table + "', '" + privilege + "')",
                        Boolean.class)).isTrue();
            }
        }
        assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_system', 'market_asset', 'DELETE')", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT has_table_privilege('financas_system', 'asset_price_history', 'DELETE')", Boolean.class)).isTrue();
        assertThat(jdbc.queryForList("SELECT conname FROM pg_constraint WHERE conrelid IN ('public.market_asset'::regclass, "
                + "'public.asset_price_history'::regclass)", String.class))
                .contains("ck_market_asset_type", "ck_market_asset_price", "fk_asset_price_history_asset_code", "ck_asset_price_history_close");
    }

    @Test
    void papelDaAplicacao_naoEhSuperusuarioNemBypassRlsNemDono() {
        Boolean superuser = jdbc.queryForObject(
                "SELECT rolsuper FROM pg_roles WHERE rolname = 'financas_app'", Boolean.class);
        Boolean bypassRls = jdbc.queryForObject(
                "SELECT rolbypassrls FROM pg_roles WHERE rolname = 'financas_app'", Boolean.class);
        Integer ownedTables = jdbc.queryForObject(
                "SELECT count(*) FROM pg_tables WHERE tableowner = 'financas_app'", Integer.class);

        assertThat(superuser).isFalse();
        assertThat(bypassRls).isFalse();
        assertThat(ownedTables).isZero();
    }

    @Test
    void papelDeSistema_existeSemLoginESemBypassRls() {
        assertThat(jdbc.queryForObject(
                "SELECT rolcanlogin FROM pg_roles WHERE rolname = 'financas_system'", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT rolbypassrls FROM pg_roles WHERE rolname = 'financas_system'", Boolean.class)).isFalse();
    }

    @Test
    void papelDaAplicacao_naoAlteraNemApagaTabelas() {
        assertThatThrownBy(() -> jdbc.execute("ALTER TABLE users DISABLE ROW LEVEL SECURITY"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("must be owner");
        assertThatThrownBy(() -> jdbc.execute("DROP TABLE users"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("must be owner");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE users"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void papelDaAplicacao_naoLeOHistoricoDoFlyway() {
        assertThatThrownBy(() -> jdbc.queryForList("SELECT * FROM flyway_schema_history"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void authAttempts_v4_rlsLigadoPolicyUnicaSoDoSistemaEAppSemAcesso() {
        assertThat(jdbc.queryForObject(
                "SELECT relrowsecurity FROM pg_class WHERE oid = 'public.auth_attempts'::regclass", Boolean.class)).isTrue();

        List<String> policyRoles = jdbc.queryForList(
                "SELECT roles::text FROM pg_policies WHERE schemaname = 'public' AND tablename = 'auth_attempts'",
                String.class);
        assertThat(policyRoles).containsExactly("{financas_system}");

        assertThat(jdbc.queryForObject(
                "SELECT has_table_privilege('financas_system', 'auth_attempts', 'SELECT, INSERT, UPDATE, DELETE')",
                Boolean.class)).isTrue();
        for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "DELETE")) {
            assertThat(jdbc.queryForObject(
                    "SELECT has_table_privilege('financas_app', 'auth_attempts', '" + privilege + "')", Boolean.class))
                    .as("financas_app nao pode %s em auth_attempts", privilege).isFalse();
        }
        assertThatThrownBy(() -> jdbc.queryForList("SELECT * FROM auth_attempts"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");
    }
}
