package com.example.financas.db;

import com.example.financas.support.PostgresIT;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V20: colunas monetarias para numeric(19, 2), com valores preservados, pre-checagem e RLS/grants intactos. */
class MoneyPrecisionMigrationIT extends PostgresIT {

    private static final List<String[]> COLUMNS = List.of(
            new String[]{"account", "balance"}, new String[]{"tb_transactions", "amount"},
            new String[]{"budget", "month_budget"}, new String[]{"budget", "month_forecast"},
            new String[]{"budget", "month_expenses"}, new String[]{"budget", "expected_returns"},
            new String[]{"forecast", "predicted_amount"});

    private record Db(JdbcTemplate jdbc, Flyway flyway, UUID account, UUID user) {
    }

    private Db newDbAtV19() {
        String name = "mig_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource owner = ownerDataSource();
        new JdbcTemplate(owner).execute("CREATE DATABASE " + name);
        String url = owner.getUrl().replaceFirst("/financas\\b", "/" + name);
        DriverManagerDataSource ds = new DriverManagerDataSource(url, owner.getUsername(), owner.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("19").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        UUID user = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                + "VALUES (?, 'a@x.com', '52998224725', 'Ana', 'hash', DATE '1990-01-01', '1', 'USER', false, now())", user);
        UUID item = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + item, user);
        jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 1234.56, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, item);
        return new Db(jdbc, Flyway.configure().dataSource(ds).locations("classpath:db/migration").load(), account, user);
    }

    private static void seedRest(Db db, String amount) {
        db.jdbc().update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, account_id, user_id) "
                + "VALUES (?, 'p1', 'Compra', " + amount + ", now(), '12/2026', 'DEBIT', ?, ?)", UUID.randomUUID(), db.account(), db.user());
        db.jdbc().update("INSERT INTO budget (id, month_budget, month_forecast, month_expenses, month_year, expected_returns, users_id, created_at) "
                + "VALUES (?, 100.10, 200.20, 300.30, '12/2026', 400.40, ?, now())", UUID.randomUUID(), db.user());
        db.jdbc().update("INSERT INTO forecast (id, user_id, month_year, predicted_amount, method, history_months, created_at, updated_at) "
                + "VALUES (?, ?, '12/2026', 500.50, 'WMA', 3, now(), now())", UUID.randomUUID(), db.user());
    }

    @Test
    void migrate_comDados_preservaValoresEAjustaPrecisao() {
        Db db = newDbAtV19();
        seedRest(db, "-77.77");

        db.flyway().migrate();

        for (String[] c : COLUMNS) {
            Map<String, Object> col = db.jdbc().queryForMap("SELECT numeric_precision, numeric_scale FROM information_schema.columns "
                    + "WHERE table_name = ? AND column_name = ?", c[0], c[1]);
            assertThat(col.get("numeric_precision")).as(c[0] + "." + c[1]).isEqualTo(19);
            assertThat(col.get("numeric_scale")).as(c[0] + "." + c[1]).isEqualTo(2);
        }
        assertThat(db.jdbc().queryForObject("SELECT balance FROM account", BigDecimal.class)).isEqualByComparingTo("1234.56");
        assertThat(db.jdbc().queryForObject("SELECT amount FROM tb_transactions", BigDecimal.class)).isEqualByComparingTo("-77.77");
        assertThat(db.jdbc().queryForObject("SELECT month_budget + month_forecast + month_expenses + expected_returns FROM budget",
                BigDecimal.class)).isEqualByComparingTo("1001.00");
        assertThat(db.jdbc().queryForObject("SELECT predicted_amount FROM forecast", BigDecimal.class)).isEqualByComparingTo("500.50");
    }

    @Test
    void migrate_valorMaiorOuIgualA1e17_abortaSemAlterarNada() {
        Db db = newDbAtV19();
        seedRest(db, "100000000000000000.00");

        assertThatThrownBy(() -> db.flyway().migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("V20 abortada");

        assertThat(db.jdbc().queryForObject("SELECT numeric_precision FROM information_schema.columns "
                + "WHERE table_name = 'account' AND column_name = 'balance'", Integer.class)).isEqualTo(38);
        assertThat(db.jdbc().queryForObject("SELECT numeric_precision FROM information_schema.columns "
                + "WHERE table_name = 'tb_transactions' AND column_name = 'amount'", Integer.class)).isEqualTo(38);
    }

    @Test
    void migrate_depoisDaV20_bancoRejeitaVinteDigitosInteiros() {
        Db db = newDbAtV19();
        db.flyway().migrate();

        assertThatThrownBy(() -> db.jdbc().update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, account_id, user_id) "
                + "VALUES (?, 'p9', 'Compra', 12345678901234567890.00, now(), '12/2026', 'DEBIT', ?, ?)", UUID.randomUUID(), db.account(), db.user()))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("numeric field overflow");
    }

    @Test
    void migrate_rlsEGrants_permanecemIntactos() {
        Db db = newDbAtV19();
        String policies = "SELECT tablename || ':' || policyname || ':' || cmd FROM pg_policies "
                + "WHERE tablename IN ('account','tb_transactions','budget','forecast') ORDER BY 1";
        String rls = "SELECT relname || ':' || relrowsecurity || ':' || relforcerowsecurity FROM pg_class "
                + "WHERE relname IN ('account','tb_transactions','budget','forecast') ORDER BY 1";
        String grants = "SELECT table_name || ':' || grantee || ':' || privilege_type FROM information_schema.role_table_grants "
                + "WHERE table_schema = 'public' AND table_name IN ('account','tb_transactions','budget','forecast') "
                + "AND grantee IN ('financas_app','financas_system') ORDER BY 1";
        List<String> before = snapshot(db, policies, rls, grants);

        db.flyway().migrate();

        assertThat(snapshot(db, policies, rls, grants)).isEqualTo(before);
        assertThat(before).isNotEmpty();
    }

    private static List<String> snapshot(Db db, String... queries) {
        return java.util.Arrays.stream(queries).flatMap(q -> db.jdbc().queryForList(q, String.class).stream()).toList();
    }
}
