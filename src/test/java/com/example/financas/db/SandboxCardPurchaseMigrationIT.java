package com.example.financas.db;

import com.example.financas.support.PostgresIT;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V37: compras de cartao do conector sandbox gravadas como credito passam a despesa; o resto nao muda. */
class SandboxCardPurchaseMigrationIT extends PostgresIT {

    private JdbcTemplate jdbc;
    private DriverManagerDataSource dataSource;
    private UUID user;

    private void newDbAtV36() {
        String name = "mig_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource owner = ownerDataSource();
        new JdbcTemplate(owner).execute("CREATE DATABASE " + name);
        dataSource = new DriverManagerDataSource(owner.getUrl().replaceFirst("/financas\\b", "/" + name),
                owner.getUsername(), owner.getPassword());
        migrateTo("36");
        jdbc = new JdbcTemplate(dataSource);
        user = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                + "VALUES (?, 'a@x.com', '52998224725', 'Ana', 'hash', DATE '1990-01-01', '1', 'USER', false, now())", user);
    }

    private void migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(version).load().migrate();
    }

    private UUID seedItem(String institution) {
        UUID item = UUID.randomUUID();
        jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                + "VALUES (?, ?, 'UPDATED', ?, 'http://img', ?)", item, "pl-" + item, institution, user);
        return item;
    }

    private UUID seedAccount(UUID item, String type) {
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                + "VALUES (?, ?, ?, 'SUB', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, type, item);
        return account;
    }

    private UUID seed(UUID account, String type, String amount, String cardMovement) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, source, account_id, user_id, card_movement) "
                + "VALUES (?, ?, 'desc', ?::numeric, now(), '12/2026', ?, 'PLUGGY', ?, ?, ?)",
                id, "p-" + id, amount, type, account, user, cardMovement);
        return id;
    }

    private void assertRow(UUID id, String type, String amount) {
        assertThat(jdbc.queryForObject("SELECT type FROM tb_transactions WHERE id = ?", String.class, id)).isEqualTo(type);
        assertThat(jdbc.queryForObject("SELECT amount FROM tb_transactions WHERE id = ?", BigDecimal.class, id))
                .isEqualByComparingTo(amount);
    }

    @Test
    void migrate_cartaoSandbox_compraViraDespesaEEstornoFica() {
        newDbAtV36();
        UUID item = seedItem("Pluggy Bank");
        UUID card = seedAccount(item, "CREDIT");
        UUID purchase = seed(card, "CREDIT", "55.90", null);
        UUID refund = seed(card, "CREDIT", "30.00", "REFUND");
        UUID salary = seed(seedAccount(item, "BANK"), "CREDIT", "8500.00", null);

        migrateTo("37");

        assertRow(purchase, "DEBIT", "-55.90");
        assertRow(refund, "CREDIT", "30.00");
        assertRow(salary, "CREDIT", "8500.00");
        assertThat(jdbc.queryForMap("SELECT sandbox, full_sync_required FROM tb_items WHERE id = ?", item))
                .containsEntry("sandbox", true).containsEntry("full_sync_required", true);
    }

    @Test
    void migrate_bancoReal_naoMuda() {
        newDbAtV36();
        UUID item = seedItem("MeuPluggy");
        UUID payment = seed(seedAccount(item, "CREDIT"), "CREDIT", "100.00", null);

        migrateTo("37");

        assertRow(payment, "CREDIT", "100.00");
        assertThat(jdbc.queryForMap("SELECT sandbox, full_sync_required FROM tb_items WHERE id = ?", item))
                .containsEntry("sandbox", false).containsEntry("full_sync_required", false);
    }
}
