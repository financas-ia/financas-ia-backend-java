package com.example.financas.pluggy.service;

import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.config.db.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** RLS e purga: listagem isolada por usuario e eraser que apaga tudo de um usuario sem tocar outro. */
class PluggyUserDataEraserIT extends PluggyPostgresBase {

    @Autowired
    private PluggyUserDataEraser eraser;
    @Autowired
    private ItemRepository itemRepository;

    @AfterEach
    void clean() {
        cleanSeed();
    }

    private long count(String table, String userColumn, UUID user) {
        return owner().queryForObject("SELECT count(*) FROM " + table + " WHERE " + userColumn + " = ?", Long.class, user);
    }

    @Test
    void list_doisUsuarios_cadaUmVeSoOsSeus() {
        Person a = seedPerson();
        Person b = seedPerson();

        long seenByA = UserContext.runAs(a.userId(), () -> inTx(() ->
                itemRepository.findByUserId(a.userId(), PageRequest.of(0, 10)).getTotalElements()));
        long crossRead = UserContext.runAs(a.userId(), () -> inTx(() ->
                itemRepository.findByUserId(b.userId(), PageRequest.of(0, 10)).getTotalElements()));

        assertThat(seenByA).isEqualTo(1);
        assertThat(crossRead).isZero();
    }

    @Test
    void erase_apagaDadosFinanceirosDoUsuarioSemTocarOutro() {
        Person a = seedPerson();
        Person b = seedPerson();
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T00:00:00-03:00");
        seedTransaction(b.account1(), "-20.00", "Food", "2026-03-01T00:00:00-03:00");
        seedBudget(a.userId(), "03/2026", "10.00");
        seedBudget(b.userId(), "03/2026", "20.00");
        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        owner().update("INSERT INTO category (id, owner_id, name, kind) VALUES (?, ?, 'Minha A', 'EXPENSE')", categoryA, a.userId());
        owner().update("INSERT INTO category (id, owner_id, name, kind) VALUES (?, ?, 'Minha B', 'EXPENSE')", categoryB, b.userId());
        long defaults = owner().queryForObject("SELECT count(*) FROM category WHERE owner_id IS NULL", Long.class);

        asSystem(() -> {
            eraser.erase(a.userId());
            return null;
        });

        assertThat(count("tb_transactions", "user_id", a.userId())).isZero();
        assertThat(count("budget", "users_id", a.userId())).isZero();
        assertThat(count("tb_items", "users_id", a.userId())).isZero();
        assertThat(owner().queryForObject("SELECT count(*) FROM account WHERE item_id IN (SELECT id FROM tb_items WHERE users_id = ?)",
                Long.class, a.userId())).isZero();
        assertThat(count("tb_transactions", "user_id", b.userId())).isEqualTo(1);
        assertThat(count("budget", "users_id", b.userId())).isEqualTo(1);
        assertThat(count("tb_items", "users_id", b.userId())).isEqualTo(1);
        assertThat(count("category", "owner_id", a.userId())).isZero();
        assertThat(count("category", "owner_id", b.userId())).isEqualTo(1);
        assertThat(owner().queryForObject("SELECT count(*) FROM category WHERE owner_id IS NULL", Long.class)).isEqualTo(defaults);
    }
}
