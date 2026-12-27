package com.example.financas.db;

import com.example.financas.support.PostgresIT;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V26: sinal dos lancamentos de cartao ja gravados passa a seguir o type; o resto nao muda. */
class CreditCardSignMigrationIT extends PostgresIT {

    private static final String V26 = "db/migration/V26__normalize_credit_card_amount_sign.sql";

    private record Db(JdbcTemplate jdbc, Flyway flyway, UUID bank, UUID card, UUID user) {
    }

    private Db newDbAtV25() {
        String name = "mig_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource owner = ownerDataSource();
        new JdbcTemplate(owner).execute("CREATE DATABASE " + name);
        String url = owner.getUrl().replaceFirst("/financas\\b", "/" + name);
        DriverManagerDataSource ds = new DriverManagerDataSource(url, owner.getUsername(), owner.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("25").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        UUID user = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                + "VALUES (?, 'a@x.com', '52998224725', 'Ana', 'hash', DATE '1990-01-01', '1', 'USER', false, now())", user);
        UUID item = UUID.randomUUID();
        jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + item, user);
        UUID bank = seedAccount(jdbc, item, "BANK");
        UUID card = seedAccount(jdbc, item, "CREDIT");
        Flyway flyway = Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("26").load();
        return new Db(jdbc, flyway, bank, card, user);
    }

    private static UUID seedAccount(JdbcTemplate jdbc, UUID item, String type) {
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                + "VALUES (?, ?, ?, 'SUB', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, type, item);
        return account;
    }

    /** {@code account} nulo grava lancamento MANUAL. */
    private static UUID seed(Db db, UUID account, String type, String amount) {
        UUID id = UUID.randomUUID();
        db.jdbc().update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, source, account_id, user_id) "
                + "VALUES (?, ?, 'desc', ?::numeric, now(), '12/2026', ?, ?, ?, ?)",
                id, account == null ? null : "p-" + id, amount, type, account == null ? "MANUAL" : "PLUGGY", account, db.user());
        return id;
    }

    private static BigDecimal amount(Db db, UUID id) {
        return db.jdbc().queryForObject("SELECT amount FROM tb_transactions WHERE id = ?", BigDecimal.class, id);
    }

    @Test
    void migrate_lancamentosDeCartaoComSinalInvertido_passamASeguirOType() {
        Db db = newDbAtV25();
        UUID purchase = seed(db, db.card(), "DEBIT", "100.00");
        UUID payment = seed(db, db.card(), "CREDIT", "-100.00");

        db.flyway().migrate();

        assertThat(amount(db, purchase)).isEqualByComparingTo("-100.00");
        assertThat(amount(db, payment)).isEqualByComparingTo("100.00");
    }

    @Test
    void migrate_linhasCorretasBancoEManual_naoMudam() {
        Db db = newDbAtV25();
        UUID cardPurchase = seed(db, db.card(), "DEBIT", "-30.00");
        UUID cardPayment = seed(db, db.card(), "CREDIT", "40.00");
        UUID bankDebit = seed(db, db.bank(), "DEBIT", "50.00");
        UUID bankCredit = seed(db, db.bank(), "CREDIT", "-60.00");
        UUID manual = seed(db, null, "DEBIT", "70.00");

        db.flyway().migrate();

        assertThat(amount(db, cardPurchase)).isEqualByComparingTo("-30.00");
        assertThat(amount(db, cardPayment)).isEqualByComparingTo("40.00");
        assertThat(amount(db, bankDebit)).isEqualByComparingTo("50.00");
        assertThat(amount(db, bankCredit)).isEqualByComparingTo("-60.00");
        assertThat(amount(db, manual)).isEqualByComparingTo("70.00");
    }

    @Test
    void updateDaV26_executadoDeNovo_alteraZeroLinhas() throws IOException {
        Db db = newDbAtV25();
        seed(db, db.card(), "DEBIT", "100.00");
        seed(db, db.card(), "CREDIT", "-100.00");
        db.flyway().migrate();

        String sql = new ClassPathResource(V26).getContentAsString(StandardCharsets.UTF_8);

        assertThat(db.jdbc().update(sql)).isZero();
    }
}
