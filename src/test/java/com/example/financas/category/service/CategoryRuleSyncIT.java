package com.example.financas.category.service;

import com.example.financas.category.domain.dto.AuthorizeCategoryRuleDTO;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.pluggy.domain.dto.UpdateTransactionDTO;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.service.PluggyTransactionStore;
import com.example.financas.pluggy.service.TransactionCrudService;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Regra automatica na sincronizacao (mesmo contexto do webhook) e conflito, em PostgreSQL real com RLS. */
class CategoryRuleSyncIT extends PluggyPostgresBase {

    @Autowired
    private PluggyTransactionStore store;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private CategoryRuleManagementService managementService;
    @Autowired
    private TransactionCrudService crudService;

    @AfterEach
    void clean() {
        owner().update("DELETE FROM category_rule");
        cleanSeed();
    }

    private static User userOf(UUID id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    /** Sem o dono preenchido, como sai do mapper: ele vem da conta. */
    private void sync(Person person, String pluggyId) {
        UserContext.runAs(person.userId(), () -> inTx(() -> {
            Transactions t = new Transactions();
            t.setAccount(accountRepository.findById(person.account1()).orElseThrow());
            t.setPluggyTransactionsId(pluggyId);
            t.setDescription("NETFLIX.COM");
            t.setAmount(new BigDecimal("-55.90"));
            t.setType("DEBIT");
            t.setDate(OffsetDateTime.parse("2026-12-01T10:00:00Z"));
            t.setMonthYear("12/2026");
            t.setCategoryId(Category.OTHERS_ID);
            return store.upsert(List.of(t));
        }));
    }

    private Map<String, Object> row(String pluggyId) {
        return owner().queryForMap("SELECT id, category_id, category_by_rule FROM tb_transactions "
                + "WHERE pluggy_transactions_id = ?", pluggyId);
    }

    private UUID authorize(Person person, String pluggyId, UUID categoryId) {
        UUID transactionId = (UUID) row(pluggyId).get("id");
        return UserContext.runAs(person.userId(), () -> managementService.authorize(
                new AuthorizeCategoryRuleDTO(transactionId, categoryId), userOf(person.userId())).id());
    }

    private static String newId() {
        return "tx-" + UUID.randomUUID();
    }

    @Test
    void sync_regraDoDono_aplicaSoNasNovasENuncaNasDeOutroUsuario() {
        Person person = seedPerson();
        Person other = seedPerson();
        UUID leisure = defaultCategoryId("Lazer");
        String first = newId();
        sync(person, first);

        UUID ruleId = authorize(person, first, leisure);
        assertThat(authorize(person, first, leisure)).isEqualTo(ruleId);

        String next = newId();
        String foreign = newId();
        sync(person, next);
        sync(other, foreign);
        sync(person, first);

        assertThat(row(next)).containsEntry("category_id", leisure).containsEntry("category_by_rule", true);
        assertThat(row(foreign)).containsEntry("category_id", Category.OTHERS_ID);
        assertThat(row(first)).containsEntry("category_id", Category.OTHERS_ID);

        UserContext.runAs(person.userId(), () -> managementService.delete(ruleId, userOf(person.userId())));
        sync(person, next);
        String afterRemoval = newId();
        sync(person, afterRemoval);

        assertThat(row(next)).containsEntry("category_id", leisure).containsEntry("category_by_rule", true);
        assertThat(row(afterRemoval)).containsEntry("category_id", Category.OTHERS_ID)
                .containsEntry("category_by_rule", false);
    }

    @Test
    void sync_regraComCategoriaPropriaInativada_ficaEmOutros() {
        Person person = seedPerson();
        UUID own = UUID.randomUUID();
        owner().update("INSERT INTO category (id, owner_id, name, kind) VALUES (?, ?, 'Streaming', 'EXPENSE')",
                own, person.userId());
        String first = newId();
        sync(person, first);
        authorize(person, first, own);
        owner().update("UPDATE category SET active = false WHERE id = ?", own);

        String next = newId();
        sync(person, next);

        assertThat(row(next)).containsEntry("category_id", Category.OTHERS_ID)
                .containsEntry("category_by_rule", false);
    }

    @Test
    void correcaoDivergente_desligaAAutomacaoEMantemACategoriaDaRegra() {
        Person person = seedPerson();
        UUID leisure = defaultCategoryId("Lazer");
        UUID food = defaultCategoryId("Alimentacao");
        String first = newId();
        sync(person, first);
        authorize(person, first, leisure);
        String second = newId();
        sync(person, second);
        UUID id = (UUID) row(second).get("id");

        UserContext.runAs(person.userId(), () -> crudService.update(id,
                new UpdateTransactionDTO(null, null, null, null, food), userOf(person.userId())));
        String third = newId();
        sync(person, third);

        assertThat(row(second)).containsEntry("category_id", food).containsEntry("category_by_rule", false);
        assertThat(row(third)).containsEntry("category_id", Category.OTHERS_ID);
        assertThat(owner().queryForMap("SELECT category_id, auto_type, conflict_at IS NOT NULL AS conflict "
                + "FROM category_rule WHERE user_id = ?", person.userId()))
                .containsEntry("category_id", leisure).containsEntry("auto_type", null)
                .containsEntry("conflict", true);
    }
}
