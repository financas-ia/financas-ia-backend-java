package com.example.financas.db;

import com.example.financas.support.PostgresIT;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Migra um banco proprio ate a V6, semeia dados e roda a V7 (normalizacao de e-mail e CPF). */
class NormalizeEmailCpfMigrationIT extends PostgresIT {

    private record Db(JdbcTemplate jdbc, Flyway flyway) {
    }

    private Db newDbAtV6() {
        String name = "mig_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource owner = ownerDataSource();
        new JdbcTemplate(owner).execute("CREATE DATABASE " + name);
        String url = owner.getUrl().replaceFirst("/financas\\b", "/" + name);
        DriverManagerDataSource ds = new DriverManagerDataSource(url, owner.getUsername(), owner.getPassword());
        Flyway fw = Flyway.configure().dataSource(ds).locations("classpath:db/migration").target("6").load();
        fw.migrate();
        return new Db(new JdbcTemplate(ds), Flyway.configure().dataSource(ds).locations("classpath:db/migration").load());
    }

    private static UUID insert(JdbcTemplate jdbc, String email, String cpf) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                + "VALUES (?, ?, ?, 'Ana', 'hash', DATE '1990-01-01', '1', 'USER', false, now())", id, email, cpf);
        return id;
    }

    @Test
    void migrate_dadosFormatadosComCpfValido_normalizaSemAlterarOutrasColunas() {
        Db db = newDbAtV6();
        UUID id = insert(db.jdbc(), "Ana@X.com", "529.982.247-25");

        db.flyway().migrate();

        assertThat(db.jdbc().queryForObject("SELECT email FROM users WHERE id = ?", String.class, id)).isEqualTo("ana@x.com");
        assertThat(db.jdbc().queryForObject("SELECT cpf FROM users WHERE id = ?", String.class, id)).isEqualTo("52998224725");
        assertThat(db.jdbc().queryForObject("SELECT password FROM users WHERE id = ?", String.class, id)).isEqualTo("hash");
    }

    @Test
    void migrate_baseVazia_criaChecks() {
        Db db = newDbAtV6();
        db.flyway().migrate();

        assertThat(db.jdbc().queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conname IN ('ck_users_email_canonical','ck_users_cpf_digits')",
                Integer.class)).isEqualTo(2);
        assertThatThrownBy(() -> insert(db.jdbc(), "Ana@X.com", "52998224725")).hasMessageContaining("ck_users_email_canonical");
        assertThatThrownBy(() -> insert(db.jdbc(), "ana@x.com", "529.982.247-25")).hasMessageContaining("ck_users_cpf_digits");
        insert(db.jdbc(), "ana@x.com", "52998224725");
    }

    @Test
    void migrate_emailDuplicadoAposNormalizar_falhaListandoIdsENaoAltera() {
        Db db = newDbAtV6();
        UUID a = insert(db.jdbc(), "a@x.com", "52998224725");
        UUID b = insert(db.jdbc(), "A@X.COM", "11144477735");

        assertThatThrownBy(() -> db.flyway().migrate())
                .hasMessageContaining(a.toString()).hasMessageContaining(b.toString());
        assertThat(db.jdbc().queryForObject("SELECT email FROM users WHERE id = ?", String.class, b)).isEqualTo("A@X.COM");
    }

    @Test
    void migrate_cpfDuplicadoAposRemoverMascara_falhaListandoIds() {
        Db db = newDbAtV6();
        UUID a = insert(db.jdbc(), "a@x.com", "52998224725");
        UUID b = insert(db.jdbc(), "b@x.com", "529.982.247-25");

        assertThatThrownBy(() -> db.flyway().migrate())
                .hasMessageContaining(a.toString()).hasMessageContaining(b.toString());
    }

    @Test
    void migrate_cpfCurtoRepetidoOuComDvInvalido_falhaCitandoId() {
        for (String bad : new String[]{"1234567890", "11111111111", "52998224726"}) {
            Db db = newDbAtV6();
            UUID id = insert(db.jdbc(), "a@x.com", bad);
            assertThatThrownBy(() -> db.flyway().migrate()).hasMessageContaining(id.toString());
        }
    }
}
