package com.example.financas.pluggy.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.pluggy.domain.dto.CategorizeRequestDTO;
import com.example.financas.pluggy.domain.dto.CategorizeResponseDTO;
import com.example.financas.pluggy.domain.dto.UpdateTransactionDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Aplicacao em lote e correcao concorrendo com a sincronizacao, em PostgreSQL real com RLS. */
class TransactionCategorizationIT extends PluggyPostgresBase {

    @Autowired
    private PluggyTransactionStore store;
    @Autowired
    private TransactionCategorizationService categorizationService;
    @Autowired
    private TransactionCrudService crudService;
    @Autowired
    private UncategorizedReviewService reviewService;
    @Autowired
    private TransactionsRepository transactionsRepository;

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

    private static Transactions incoming(Person person, String pluggyId, UUID categoryId) {
        AccountEntity account = new AccountEntity();
        account.setId(person.account1());
        Transactions t = new Transactions();
        t.setAccount(account);
        t.setUser(userOf(person.userId()));
        t.setPluggyTransactionsId(pluggyId);
        t.setDescription("NETFLIX.COM");
        t.setAmount(new BigDecimal("-55.90"));
        t.setType("DEBIT");
        t.setDate(OffsetDateTime.parse("2026-12-01T10:00:00Z"));
        t.setMonthYear("12/2026");
        t.setCategoryId(categoryId);
        return t;
    }

    private void sync(Person person, String pluggyId, UUID categoryId) {
        UserContext.runAs(person.userId(), () -> inTx(() -> store.upsert(List.of(incoming(person, pluggyId, categoryId)))));
    }

    private Map<String, Object> row(String pluggyId) {
        return owner().queryForMap("SELECT id, category_id, category_overridden FROM tb_transactions "
                + "WHERE pluggy_transactions_id = ?", pluggyId);
    }

    private CategorizeResponseDTO categorize(Person person, UUID categoryId, UUID id) {
        return UserContext.runAs(person.userId(), () -> categorizationService.categorize(
                new CategorizeRequestDTO(List.of(new CategorizeRequestDTO.Assignment(categoryId, List.of(id)))),
                userOf(person.userId())));
    }

    /**
     * Executa {@code correction} enquanto a sincronizacao ja leu a linha e ainda nao confirmou: a correcao precisa
     * esperar o commit.
     */
    private <T> T duringSync(Person person, String pluggyId, UUID syncCategory, Supplier<T> correction) throws Exception {
        CountDownLatch read = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Void> sync = CompletableFuture.runAsync(() -> UserContext.runAs(person.userId(), () -> inTx(() -> {
                store.upsert(List.of(incoming(person, pluggyId, syncCategory)));
                read.countDown();
                await(finish);
                return null;
            })), executor);
            assertThat(read.await(10, TimeUnit.SECONDS)).isTrue();
            CompletableFuture<T> corrected = CompletableFuture.supplyAsync(correction, executor);
            assertThatThrownBy(() -> corrected.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            finish.countDown();
            sync.get(10, TimeUnit.SECONDS);
            return corrected.get(10, TimeUnit.SECONDS);
        } finally {
            finish.countDown();
            executor.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void categorize_thenSyncedAgainWithoutCategory_keepsChosenOne() {
        Person person = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);

        CategorizeResponseDTO result = categorize(person, chosen, (UUID) row(pluggyId).get("id"));
        sync(person, pluggyId, Category.OTHERS_ID);

        assertThat(result.applied()).isEqualTo(1);
        assertThat(row(pluggyId)).containsEntry("category_id", chosen).containsEntry("category_overridden", true);
    }

    @Test
    void categorize_duringSync_isNotLost() throws Exception {
        Person person = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);
        UUID id = (UUID) row(pluggyId).get("id");

        CategorizeResponseDTO result = duringSync(person, pluggyId, Category.OTHERS_ID,
                () -> categorize(person, chosen, id));

        assertThat(result.appliedIds()).containsExactly(id);
        assertThat(row(pluggyId)).containsEntry("category_id", chosen).containsEntry("category_overridden", true);
    }

    @Test
    void correction_duringSyncThatChangesTheCategory_isNotLost() throws Exception {
        Person person = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        UUID fromPluggy = defaultCategoryId("Alimentacao");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);
        UUID id = (UUID) row(pluggyId).get("id");

        duringSync(person, pluggyId, fromPluggy, () -> UserContext.runAs(person.userId(), () -> crudService.update(id,
                new UpdateTransactionDTO(null, null, null, null, chosen), userOf(person.userId()))));

        assertThat(row(pluggyId)).containsEntry("category_id", chosen).containsEntry("category_overridden", true);
    }

    /** Sem o bloqueio do PATCH, "Outros" igual ao lido nao seria gravado e ficaria a categoria da sincronizacao. */
    @Test
    void correctionToOthers_duringSyncThatChangesTheCategory_keepsOthers() throws Exception {
        Person person = seedPerson();
        UUID fromPluggy = defaultCategoryId("Alimentacao");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);
        UUID id = (UUID) row(pluggyId).get("id");

        duringSync(person, pluggyId, fromPluggy, () -> UserContext.runAs(person.userId(), () -> crudService.update(id,
                new UpdateTransactionDTO(null, null, null, null, Category.OTHERS_ID), userOf(person.userId()))));

        assertThat(row(pluggyId)).containsEntry("category_id", Category.OTHERS_ID)
                .containsEntry("category_overridden", true);
    }

    /** Sem o bloqueio do lote, a linha seria dada como aplicada com base na leitura anterior ao commit. */
    @Test
    void categorize_duringSyncThatChangesTheCategory_skipsTheRow() throws Exception {
        Person person = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        UUID fromPluggy = defaultCategoryId("Alimentacao");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);
        UUID id = (UUID) row(pluggyId).get("id");

        CategorizeResponseDTO result = duringSync(person, pluggyId, fromPluggy, () -> categorize(person, chosen, id));

        assertThat(result.applied()).isZero();
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.appliedIds()).isEmpty();
        assertThat(row(pluggyId)).containsEntry("category_id", fromPluggy).containsEntry("category_overridden", false);
    }

    private CategorizeRequestDTO requestFor(UUID categoryId, UUID id) {
        return new CategorizeRequestDTO(List.of(new CategorizeRequestDTO.Assignment(categoryId, List.of(id))));
    }

    @Test
    void undo_afterCategorize_returnsToOthersAndSyncKeepsItThere() {
        Person person = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);
        UUID id = (UUID) row(pluggyId).get("id");
        categorize(person, chosen, id);

        CategorizeResponseDTO result = UserContext.runAs(person.userId(),
                () -> categorizationService.undo(requestFor(chosen, id), userOf(person.userId())));

        sync(person, pluggyId, Category.OTHERS_ID);

        assertThat(result.appliedIds()).containsExactly(id);
        assertThat(row(pluggyId)).containsEntry("category_id", Category.OTHERS_ID)
                .containsEntry("category_overridden", false);
    }

    @Test
    void undo_otherUser_returnsNotFoundAndKeepsTheRow() {
        Person person = seedPerson();
        Person intruder = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);
        UUID id = (UUID) row(pluggyId).get("id");
        categorize(person, chosen, id);

        assertThatThrownBy(() -> UserContext.runAs(intruder.userId(),
                () -> categorizationService.undo(requestFor(chosen, id), userOf(intruder.userId()))))
                .isInstanceOf(com.example.financas.shared.exception.NotFoundException.class);

        assertThat(row(pluggyId)).containsEntry("category_id", chosen).containsEntry("category_overridden", true);
    }

    /** Desfazer enquanto a sincronizacao segura a linha espera o commit e vale. */
    @Test
    void undo_duringSync_isNotLost() throws Exception {
        Person person = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        String pluggyId = "tx-" + UUID.randomUUID();
        sync(person, pluggyId, Category.OTHERS_ID);
        UUID id = (UUID) row(pluggyId).get("id");
        categorize(person, chosen, id);

        CategorizeResponseDTO result = duringSync(person, pluggyId, Category.OTHERS_ID,
                () -> UserContext.runAs(person.userId(),
                        () -> categorizationService.undo(requestFor(chosen, id), userOf(person.userId()))));

        assertThat(result.appliedIds()).containsExactly(id);
        assertThat(row(pluggyId)).containsEntry("category_id", Category.OTHERS_ID)
                .containsEntry("category_overridden", false);
    }

    /** Sem transacao externa, como no chat: sem a do proprio metodo o RLS devolveria zero. */
    @Test
    void countCandidates_underRlsWithoutOuterTransaction_countsOnlyOwn() {
        Person person = seedPerson();
        Person other = seedPerson();
        sync(person, "tx-" + UUID.randomUUID(), Category.OTHERS_ID);
        sync(person, "tx-" + UUID.randomUUID(), Category.OTHERS_ID);
        sync(other, "tx-" + UUID.randomUUID(), Category.OTHERS_ID);

        long mine = UserContext.runAs(person.userId(),
                () -> transactionsRepository.countCategorizationCandidates(person.userId(), Category.OTHERS_ID));
        long foreign = UserContext.runAs(person.userId(),
                () -> transactionsRepository.countCategorizationCandidates(other.userId(), Category.OTHERS_ID));

        assertThat(mine).isEqualTo(2);
        assertThat(foreign).isZero();
    }

    /** Sem Redis nem Gemini: a amostra do dono e resolvida pela regra aprendida. */
    @Test
    void review_underRls_showsOnlyOwnGroupsAndRejectsForeignSample() {
        Person person = seedPerson();
        Person other = seedPerson();
        UUID chosen = defaultCategoryId("Lazer");
        String corrected = "tx-" + UUID.randomUUID();
        String pending = "tx-" + UUID.randomUUID();
        String foreign = "tx-" + UUID.randomUUID();
        sync(person, corrected, Category.OTHERS_ID);
        sync(person, pending, Category.OTHERS_ID);
        sync(other, foreign, Category.OTHERS_ID);
        UserContext.runAs(person.userId(), () -> crudService.update((UUID) row(corrected).get("id"),
                new UpdateTransactionDTO(null, null, null, null, chosen), userOf(person.userId())));
        UUID pendingId = (UUID) row(pending).get("id");
        UUID foreignId = (UUID) row(foreign).get("id");

        var mine = UserContext.runAs(person.userId(),
                () -> reviewService.groups(PageRequest.of(0, 20), userOf(person.userId())));
        var theirs = UserContext.runAs(other.userId(),
                () -> reviewService.groups(PageRequest.of(0, 20), userOf(other.userId())));
        var suggestions = UserContext.runAs(person.userId(),
                () -> reviewService.suggest(List.of(pendingId), userOf(person.userId())));

        assertThat(mine.content()).singleElement().satisfies(g -> {
            assertThat(g.sampleTransactionId()).isEqualTo(pendingId);
            assertThat(g.count()).isEqualTo(1);
            assertThat(g.suggestion().categoryId()).isEqualTo(chosen);
        });
        assertThat(theirs.content()).singleElement().satisfies(g -> {
            assertThat(g.sampleTransactionId()).isEqualTo(foreignId);
            assertThat(g.suggestion()).isNull();
        });
        assertThat(suggestions.suggestions()).singleElement()
                .satisfies(s -> assertThat(s.suggestion().categoryId()).isEqualTo(chosen));
        assertThatThrownBy(() -> UserContext.runAs(person.userId(),
                () -> reviewService.suggest(List.of(pendingId, foreignId), userOf(person.userId()))))
                .isInstanceOf(com.example.financas.shared.exception.NotFoundException.class);
    }
}
