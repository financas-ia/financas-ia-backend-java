package com.example.financas.db;

import com.example.financas.support.PostgresIT;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Migra um banco proprio ate a V8, semeia transacoes Pluggy e roda as migrations seguintes (V11: backfill). */
class UnifiedTransactionsMigrationIT extends PostgresIT {

    private static final String OTHERS = "a0000000-0000-7000-8000-000000000001";

    private record Db(JdbcTemplate jdbc, Flyway flyway) {
    }

    private Db newDbAtV8() {
        String name = "mig_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource owner = ownerDataSource();
        new JdbcTemplate(owner).execute("CREATE DATABASE " + name);
        String url = owner.getUrl().replaceFirst("/financas\\b", "/" + name);
        DriverManagerDataSource ds = new DriverManagerDataSource(url, owner.getUsername(), owner.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("8").load().migrate();
        return new Db(new JdbcTemplate(ds), Flyway.configure().dataSource(ds).locations("classpath:db/migration").load());
    }

    private static UUID user(JdbcTemplate jdbc, String email, String cpf) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                + "VALUES (?, ?, ?, 'Ana', 'hash', DATE '1990-01-01', '1', 'USER', false, now())", id, email, cpf);
        return id;
    }

    private static UUID account(JdbcTemplate jdbc, UUID user) {
        UUID item = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + item, user);
        jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, item);
        return account;
    }

    private static UUID tx(JdbcTemplate jdbc, UUID account, String pluggyId, String category) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, category, type, account_id) "
                + "VALUES (?, ?, 'Compra', -5.00, now(), '12/2026', ?, 'DEBIT', ?)", id, pluggyId, category, account);
        return id;
    }

    @Test
    void migrate_transacoesPluggyExistentes_recebemDonoSourceECategoriaSemPerda() {
        Db db = newDbAtV8();
        UUID u1 = user(db.jdbc(), "a@x.com", "52998224725");
        UUID u2 = user(db.jdbc(), "b@x.com", "11144477735");
        UUID a1 = account(db.jdbc(), u1);
        UUID a2 = account(db.jdbc(), u2);
        UUID groceries = tx(db.jdbc(), a1, "p1", "Groceries");
        UUID padded = tx(db.jdbc(), a1, "p2", "  EATING OUT ");
        UUID unknown = tx(db.jdbc(), a2, "p3", "Categoria Que Nao Existe");
        UUID others = tx(db.jdbc(), a2, "p4", "Others");

        db.flyway().migrate();

        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM tb_transactions", Integer.class)).isEqualTo(4);
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM tb_transactions WHERE source = 'PLUGGY' AND user_id IS NOT NULL "
                + "AND category_id IS NOT NULL AND NOT category_overridden", Integer.class)).isEqualTo(4);
        assertThat(owner(db, groceries)).isEqualTo(u1);
        assertThat(owner(db, padded)).isEqualTo(u1);
        assertThat(owner(db, unknown)).isEqualTo(u2);
        assertThat(categoryName(db, groceries)).isEqualTo("Supermercado");
        assertThat(categoryName(db, padded)).isEqualTo("Alimentação");
        assertThat(categoryName(db, unknown)).isEqualTo("Outros");
        assertThat(categoryName(db, others)).isEqualTo("Outros");
        // A V16 remove a coluna texto.
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_name = 'tb_transactions' AND column_name = 'category'", Integer.class)).isZero();
    }

    @Test
    void migrate_baseVazia_criaSeedEMapaConsistentes() {
        Db db = newDbAtV8();
        db.flyway().migrate();

        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM category WHERE owner_id IS NULL AND active", Integer.class))
                .isBetween(15, 20);
        assertThat(db.jdbc().queryForObject("SELECT id::text FROM category WHERE name = 'Outros' AND owner_id IS NULL", String.class))
                .isEqualTo(OTHERS);
        List<Map<String, Object>> orphans = db.jdbc().queryForList(
                "SELECT m.pluggy_category FROM pluggy_category_map m LEFT JOIN category c ON c.id = m.category_id AND c.owner_id IS NULL WHERE c.id IS NULL");
        assertThat(orphans).isEmpty();
        assertThat(db.jdbc().queryForObject("SELECT c.name FROM pluggy_category_map m JOIN category c ON c.id = m.category_id "
                + "WHERE m.pluggy_category = 'groceries'", String.class)).isEqualTo("Supermercado");
        assertThat(db.jdbc().queryForObject("SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_name = 'tb_transactions' AND column_name = 'account_id'", String.class)).isEqualTo("YES");
    }

    @Test
    void migrate_transacaoOrfa_abortaENaoAltera() {
        Db db = newDbAtV8();
        db.jdbc().execute("ALTER TABLE tb_transactions DROP CONSTRAINT fk_tb_transactions_account_id");
        UUID orphan = tx(db.jdbc(), UUID.randomUUID(), "p1", "Groceries");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> db.flyway().migrate())
                .hasMessageContaining("sem dono");
        assertThat(db.jdbc().queryForObject("SELECT count(*) FROM tb_transactions WHERE id = ?", Integer.class, orphan)).isEqualTo(1);
    }

    private static UUID owner(Db db, UUID tx) {
        return db.jdbc().queryForObject("SELECT user_id FROM tb_transactions WHERE id = ?", UUID.class, tx);
    }

    private static String categoryName(Db db, UUID tx) {
        return db.jdbc().queryForObject("SELECT c.name FROM tb_transactions t JOIN category c ON c.id = t.category_id WHERE t.id = ?",
                String.class, tx);
    }
}
