package com.example.financas.pluggy.repository;

import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.pluggy.domain.dto.CreateBudgetDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.UserExpenseDTO;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Consultas de {@link TransactionsRepository} que dependem da semantica do PostgreSQL
 * (timestamptz, numeric(38,2), fuso America/Sao_Paulo), com RLS ligado e pool como financas_app.
 */
class TransactionsRepositoryIT extends PluggyPostgresBase {

    @Autowired
    private TransactionsRepository transactionsRepository;
    @Autowired
    private UserRepository userRepository;

    private Person a;
    private Person b;

    @BeforeEach
    void seed() {
        a = seedPerson();
        b = seedPerson();
    }

    @AfterEach
    void clean() {
        cleanSeed();
    }

    private static OffsetDateTime at(String iso) {
        return OffsetDateTime.parse(iso);
    }

    @Test
    void calculateAVGAndSUM_withPeriod_sumsOnlyExpensesOfUserInRange() {
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(a.account2(), "-20.50", "Food", "2026-03-15T12:00:00Z");
        seedTransaction(a.account1(), "100.00", "Food", "2026-03-10T12:00:00Z");   // receita
        seedTransaction(a.account1(), "-99.00", "Food", "2026-05-01T12:00:00Z");   // fora do periodo
        seedTransaction(a.account1(), "-7.00", "Other", "2026-03-05T12:00:00Z");   // outra categoria
        seedTransaction(b.account1(), "-50.00", "Food", "2026-03-05T12:00:00Z");   // outro usuario

        List<TransactionalCategoryAmountDTO> result = UserContext.runAs(a.userId(), () -> inTx(() ->
                transactionsRepository.calculateAVGAndSUM(List.of(defaultCategoryId("Food")),
                        at("2026-02-28T12:00:00Z"), at("2026-03-31T12:00:00Z"), a.userId())));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).category()).isEqualTo("Food");
        assertThat(result.get(0).SUM()).isEqualByComparingTo("-30.50");
    }

    @Test
    void calculateAVGAndSUM_userBAsksForUserAId_returnsEmptyByRls() {
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T12:00:00Z");

        List<TransactionalCategoryAmountDTO> result = UserContext.runAs(b.userId(), () -> inTx(() ->
                transactionsRepository.calculateAVGAndSUM(List.of(defaultCategoryId("Food")),
                        at("2026-02-28T12:00:00Z"), at("2026-03-31T12:00:00Z"), a.userId())));

        assertThat(result).isEmpty();
    }

    @Test
    void calculateMedia_withPeriod_sumsExpensesAndIncomesWithinRange() {
        seedTransaction(a.account1(), "-30.00", "Food", "2026-01-10T12:00:00Z");
        seedTransaction(a.account2(), "-60.00", "Food", "2026-02-10T12:00:00Z");
        seedTransaction(a.account1(), "-90.00", "Food", "2026-03-10T12:00:00Z");
        seedTransaction(a.account1(), "1000.00", "Salary", "2026-02-05T12:00:00Z");
        seedTransaction(a.account1(), "-500.00", "Food", "2026-04-01T12:00:00Z");  // fora (>= end)
        seedTransaction(a.account1(), "-700.00", "Food", "2025-12-27T12:00:00Z");  // fora (< start)
        seedTransaction(b.account1(), "-999.00", "Food", "2026-02-10T12:00:00Z");  // outro usuario

        List<CreateBudgetDTO> result = asSystem(() -> {
            List<User> users = List.of(userRepository.findById(a.userId()).orElseThrow(),
                    userRepository.findById(b.userId()).orElseThrow());
            return transactionsRepository.calculateMedia(
                    at("2026-01-01T00:00:00Z"), at("2026-04-01T00:00:00Z"), users);
        });

        assertThat(result).hasSize(2);
        CreateBudgetDTO dtoA = result.stream().filter(d -> d.user().getId().equals(a.userId())).findFirst().orElseThrow();
        assertThat(dtoA.amountMedia()).isEqualByComparingTo("180.00");
        assertThat(dtoA.expectedReturn()).isEqualByComparingTo("1000.00");
        CreateBudgetDTO dtoB = result.stream().filter(d -> d.user().getId().equals(b.userId())).findFirst().orElseThrow();
        assertThat(dtoB.amountMedia()).isEqualByComparingTo("999.00");
    }

    @Test
    void calculateMedia_userWithoutTransactionsInRange_isNotReturned() {
        seedTransaction(a.account1(), "-30.00", "Food", "2026-01-10T12:00:00Z");

        List<CreateBudgetDTO> result = asSystem(() -> {
            List<User> users = List.of(userRepository.findById(a.userId()).orElseThrow(),
                    userRepository.findById(b.userId()).orElseThrow());
            return transactionsRepository.calculateMedia(
                    at("2026-02-01T00:00:00Z"), at("2026-04-01T00:00:00Z"), users);
        });

        assertThat(result).isEmpty();
    }

    @Test
    void sumExpensesByUser_withRange_returnsPositiveTotalOnlyOfExpensesInRange() {
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(a.account2(), "-20.50", "Food", "2026-03-15T12:00:00Z");
        seedTransaction(a.account1(), "100.00", "Salary", "2026-03-10T12:00:00Z");  // receita
        seedTransaction(a.account1(), "-99.00", "Food", "2026-04-01T12:00:00Z");    // fora (>= end)
        seedTransaction(b.account1(), "-50.00", "Food", "2026-03-05T12:00:00Z");

        List<UserExpenseDTO> result = asSystem(() -> transactionsRepository.sumExpensesByUser(
                List.of(a.userId()), at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z")));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).userId()).isEqualTo(a.userId());
        assertThat(result.get(0).total()).isEqualByComparingTo("30.50");
    }

    @Test
    void sumExpensesByUser_asUser_seesOnlyOwnRowsEvenAskingForOthers() {
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(b.account1(), "-50.00", "Food", "2026-03-05T12:00:00Z");

        List<UserExpenseDTO> result = UserContext.runAs(a.userId(), () -> inTx(() ->
                transactionsRepository.sumExpensesByUser(List.of(a.userId(), b.userId()),
                        at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z"))));

        assertThat(result).extracting(UserExpenseDTO::userId).containsExactly(a.userId());
        assertThat(result.get(0).total()).isEqualByComparingTo(new BigDecimal("10.00"));
    }

    /** Cartao (account2): compra de 100 e pagamento de 100; conta BANK com 200 e receita MANUAL de 50. */
    private void seedCardScenario() {
        owner().update("UPDATE account SET type = 'CREDIT' WHERE id = ?", a.account2());
        seedTransaction(a.account2(), "-100.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(a.account2(), "100.00", "Food", "2026-03-02T12:00:00Z");
        seedTransaction(a.account1(), "200.00", "Salary", "2026-03-03T12:00:00Z");
        owner().update("INSERT INTO tb_transactions (id, description, amount, date, month_year, category_id, type, source, user_id) "
                + "VALUES (?, 'manual', 50.00, '2026-03-04T12:00:00Z', '03/2026', ?, 'CREDIT', 'MANUAL', ?)",
                UUID.randomUUID(), defaultCategoryId("Salary"), a.userId());
    }

    @Test
    void incomeAndExpenseByUserAndPeriod_withCardCredit_excludesItFromIncome() {
        seedCardScenario();

        BigDecimal income = UserContext.runAs(a.userId(), () -> inTx(() -> transactionsRepository
                .sumIncomeByUserAndPeriod(a.userId(), at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z"))));
        BigDecimal expense = UserContext.runAs(a.userId(), () -> inTx(() -> transactionsRepository
                .sumExpensesByUserAndPeriod(a.userId(), at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z"))));

        assertThat(income).isEqualByComparingTo("250.00");
        assertThat(expense).isEqualByComparingTo("100.00");
    }

    private void classify(UUID account, String amount, String movement) {
        owner().update("UPDATE tb_transactions SET card_movement = ? WHERE account_id = ? AND amount = ?::numeric",
                movement, account, amount);
    }

    /** A: cartao (account2) com compra de 100 e estorno de 30, fatura de 100 na conta. B: so conta, com fatura de 80. */
    private void seedCardMovements() {
        owner().update("UPDATE account SET type = 'CREDIT' WHERE id = ?", a.account2());
        seedTransaction(a.account2(), "-100.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(a.account2(), "30.00", "Food", "2026-03-02T12:00:00Z");
        seedTransaction(a.account1(), "-100.00", "Food", "2026-03-03T12:00:00Z");
        seedTransaction(b.account1(), "-80.00", "Food", "2026-03-03T12:00:00Z");
        classify(a.account2(), "30.00", "REFUND");
        classify(a.account1(), "-100.00", "BILL_PAYMENT");
        classify(b.account1(), "-80.00", "BILL_PAYMENT");
    }

    @Test
    void expenseQueries_asSystem_applyCardRulesPerUser() {
        seedCardMovements();

        List<CreateBudgetDTO> media = asSystem(() -> transactionsRepository.calculateMedia(
                at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z"),
                List.of(userRepository.findById(a.userId()).orElseThrow(),
                        userRepository.findById(b.userId()).orElseThrow())));
        List<UserExpenseDTO> byUser = asSystem(() -> transactionsRepository.sumExpensesByUser(
                List.of(a.userId(), b.userId()), at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z")));

        assertThat(media).hasSize(2);
        assertThat(media).filteredOn(d -> d.user().getId().equals(a.userId()))
                .singleElement().satisfies(d -> assertThat(d.amountMedia()).isEqualByComparingTo("70.00"));
        assertThat(media).filteredOn(d -> d.user().getId().equals(b.userId()))
                .singleElement().satisfies(d -> assertThat(d.amountMedia()).isEqualByComparingTo("80.00"));
        assertThat(byUser).filteredOn(d -> d.userId().equals(a.userId()))
                .singleElement().satisfies(d -> assertThat(d.total()).isEqualByComparingTo("70.00"));
        assertThat(byUser).filteredOn(d -> d.userId().equals(b.userId()))
                .singleElement().satisfies(d -> assertThat(d.total()).isEqualByComparingTo("80.00"));
    }

    @Test
    void expenseQueries_asUser_applyCardRules() {
        seedCardMovements();
        OffsetDateTime start = at("2026-03-01T00:00:00Z");
        OffsetDateTime end = at("2026-04-01T00:00:00Z");

        UserContext.runAs(a.userId(), () -> inTx(() -> {
            assertThat(transactionsRepository.sumExpensesByUserAndPeriod(a.userId(), start, end))
                    .isEqualByComparingTo("70.00");
            assertThat(transactionsRepository.calculateAVGAndSUM(List.of(defaultCategoryId("Food")), start, end, a.userId()))
                    .singleElement().satisfies(d -> assertThat(d.SUM()).isEqualByComparingTo("-70.00"));
            assertThat(transactionsRepository.topExpenseCategories(a.userId(), start, end, PageRequest.of(0, 5)))
                    .singleElement().satisfies(d -> assertThat(d.SUM()).isEqualByComparingTo("70.00"));
            assertThat(transactionsRepository.sumMonthlyExpensesByCategory(a.userId(), start, end))
                    .singleElement().satisfies(d -> assertThat(d.total()).isEqualByComparingTo("70.00"));
            return null;
        }));
    }

    @Test
    void findIdsCounted_asUser_applyCardRulesAndHideOtherUserByRls() {
        seedCardMovements();
        seedTransaction(a.account1(), "200.00", "Salary", "2026-03-04T12:00:00Z");
        List<java.util.UUID> ids = owner().queryForList("SELECT id FROM tb_transactions", java.util.UUID.class);

        UserContext.runAs(a.userId(), () -> inTx(() -> {
            assertThat(transactionsRepository.findAllById(transactionsRepository.findIdsCountedAsExpense(ids)))
                    .extracting(t -> t.getAmount().toPlainString()).containsExactlyInAnyOrder("-100.00", "30.00");
            assertThat(transactionsRepository.findAllById(transactionsRepository.findIdsCountedAsIncome(ids)))
                    .extracting(t -> t.getAmount().toPlainString()).containsExactly("200.00");
            return null;
        }));
    }

    @Test
    void totals_ownTransfer_isNeitherExpenseNorIncome() {
        seedTransaction(a.account1(), "-20.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(a.account1(), "200.00", "Salary", "2026-03-02T12:00:00Z");
        seedTransaction(a.account1(), "-1000.00", "Food", "2026-03-03T12:00:00Z");
        seedTransaction(a.account2(), "1000.00", "Food", "2026-03-03T12:00:00Z");
        owner().update("UPDATE tb_transactions SET own_transfer = true WHERE user_id = ? AND abs(amount) = 1000", a.userId());
        OffsetDateTime start = at("2026-03-01T00:00:00Z");
        OffsetDateTime end = at("2026-04-01T00:00:00Z");

        UserContext.runAs(a.userId(), () -> inTx(() -> {
            assertThat(transactionsRepository.sumExpensesByUserAndPeriod(a.userId(), start, end))
                    .isEqualByComparingTo("20.00");
            assertThat(transactionsRepository.sumIncomeByUserAndPeriod(a.userId(), start, end))
                    .isEqualByComparingTo("200.00");
            assertThat(transactionsRepository.sumMonthlyExpensesByCategory(a.userId(), start, end))
                    .singleElement().satisfies(d -> assertThat(d.total()).isEqualByComparingTo("20.00"));
            return null;
        }));
    }

    @Test
    void expenseQueries_refundGreaterThanPurchases_areZero() {
        owner().update("UPDATE account SET type = 'CREDIT' WHERE id = ?", a.account2());
        seedTransaction(a.account2(), "-10.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(a.account2(), "50.00", "Food", "2026-03-02T12:00:00Z");
        classify(a.account2(), "50.00", "REFUND");
        OffsetDateTime start = at("2026-03-01T00:00:00Z");
        OffsetDateTime end = at("2026-04-01T00:00:00Z");

        UserContext.runAs(a.userId(), () -> inTx(() -> {
            assertThat(transactionsRepository.sumExpensesByUserAndPeriod(a.userId(), start, end))
                    .isEqualByComparingTo("0.00");
            assertThat(transactionsRepository.calculateAVGAndSUM(List.of(defaultCategoryId("Food")), start, end, a.userId()))
                    .singleElement().satisfies(d -> assertThat(d.SUM()).isEqualByComparingTo("0.00"));
            assertThat(transactionsRepository.topExpenseCategories(a.userId(), start, end, PageRequest.of(0, 5)))
                    .isEmpty();
            return null;
        }));
    }

    @Test
    void calculateMedia_withCardCredit_excludesItFromIncomeAndKeepsExpense() {
        seedCardScenario();
        owner().update("UPDATE account SET type = 'CREDIT' WHERE id = ?", b.account1());
        seedTransaction(b.account1(), "100.00", "Food", "2026-03-02T12:00:00Z");   // so pagamento de cartao

        List<CreateBudgetDTO> result = asSystem(() -> {
            List<User> users = List.of(userRepository.findById(a.userId()).orElseThrow(),
                    userRepository.findById(b.userId()).orElseThrow());
            return transactionsRepository.calculateMedia(
                    at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z"), users);
        });

        assertThat(result).hasSize(2);
        CreateBudgetDTO dtoA = result.stream().filter(d -> d.user().getId().equals(a.userId())).findFirst().orElseThrow();
        assertThat(dtoA.amountMedia()).isEqualByComparingTo("100.00");
        assertThat(dtoA.expectedReturn()).isEqualByComparingTo("250.00");
        CreateBudgetDTO dtoB = result.stream().filter(d -> d.user().getId().equals(b.userId())).findFirst().orElseThrow();
        assertThat(dtoB.amountMedia()).isEqualByComparingTo("0.00");
        assertThat(dtoB.expectedReturn()).isEqualByComparingTo("0.00");
    }

    @Test
    void sumIncomeByCategory_asUser_groupsOwnIncomeAndHidesOtherUserByRls() {
        seedCardScenario();                                                          // 200 na conta e 50 manual
        seedTransaction(a.account1(), "1000.00", "Food", "2026-03-05T12:00:00Z");
        owner().update("UPDATE tb_transactions SET own_transfer = true WHERE user_id = ? AND amount = 1000", a.userId());
        seedTransaction(b.account1(), "999.00", "Salary", "2026-03-05T12:00:00Z");
        OffsetDateTime start = at("2026-03-01T00:00:00Z");
        OffsetDateTime end = at("2026-04-01T00:00:00Z");

        UserContext.runAs(a.userId(), () -> inTx(() -> {
            assertThat(transactionsRepository.sumIncomeByCategory(a.userId(), start, end))
                    .singleElement().satisfies(d -> {
                        assertThat(d.categoryId()).isEqualTo(defaultCategoryId("Salary"));
                        assertThat(d.total()).isEqualByComparingTo("250.00");
                    });
            assertThat(transactionsRepository.sumIncomeByCategory(b.userId(), start, end)).isEmpty();
            return null;
        }));
    }

    private BigDecimal marchExpense(Person person) {
        return UserContext.runAs(person.userId(), () -> inTx(() -> transactionsRepository.sumExpensesByUserAndPeriod(
                person.userId(), at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z"))));
    }

    private void seedBill(Person person, String date) {
        seedTransaction(person.account1(), "-100.00", "Food", date);
        classify(person.account1(), "-100.00", "BILL_PAYMENT");
    }

    private void makeCard(Person person) {
        owner().update("UPDATE account SET type = 'CREDIT' WHERE id = ?", person.account2());
    }

    @Test
    void billPayment_disconnectedCard_keepsBillPaymentOut() {
        makeCard(a);
        seedTransaction(a.account2(), "-50.00", "Food", "2026-03-01T12:00:00Z");
        seedBill(a, "2026-03-05T12:00:00Z");
        assertThat(marchExpense(a)).isEqualByComparingTo("50.00");

        owner().update("UPDATE account SET active = false WHERE id = ?", a.account2());

        assertThat(marchExpense(a)).isEqualByComparingTo("50.00");
    }

    @Test
    void billPayment_purchaseExactly40DaysBefore_isLeftOut() {
        makeCard(a);
        seedTransaction(a.account2(), "-50.00", "Food", "2026-01-30T12:00:00Z");
        seedBill(a, "2026-03-11T12:00:00Z");

        assertThat(marchExpense(a)).isEqualByComparingTo("0.00");
    }

    @Test
    void billPayment_purchase41DaysBeforeOrAfterOrOfOtherUser_countsAsExpense() {
        makeCard(a);
        makeCard(b);
        seedTransaction(a.account2(), "-50.00", "Food", "2026-01-29T12:00:00Z");
        seedTransaction(a.account2(), "-20.00", "Food", "2026-03-12T12:00:00Z");
        seedTransaction(b.account2(), "-70.00", "Food", "2026-03-01T12:00:00Z");
        seedBill(a, "2026-03-11T12:00:00Z");

        assertThat(marchExpense(a)).isEqualByComparingTo("120.00");
        assertThat(asSystem(() -> transactionsRepository.sumExpensesByUser(List.of(a.userId()),
                at("2026-03-01T00:00:00Z"), at("2026-04-01T00:00:00Z"))))
                .singleElement().satisfies(d -> assertThat(d.total()).isEqualByComparingTo("120.00"));
    }

    private String pluggyItemId(Person person) {
        return owner().queryForObject("SELECT pluggy_item_id FROM tb_items WHERE users_id = ?", String.class,
                person.userId());
    }

    private List<String> pluggyIds(Person person) {
        return owner().queryForList("SELECT pluggy_transactions_id FROM tb_transactions WHERE user_id = ?",
                String.class, person.userId());
    }

    @Test
    void markRemoved_asOwner_marksOnlyOwnItemAndLeavesTotals() {
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T12:00:00Z");
        seedTransaction(b.account1(), "-30.00", "Food", "2026-03-01T12:00:00Z");
        List<String> ids = new java.util.ArrayList<>(pluggyIds(a));
        ids.addAll(pluggyIds(b));
        String itemA = pluggyItemId(a);
        String itemB = pluggyItemId(b);
        java.time.Instant removedAt = java.time.Instant.parse("2026-03-10T00:00:00Z");

        int foreign = UserContext.runAs(a.userId(), () -> inTx(() ->
                transactionsRepository.markRemoved(itemB, ids, removedAt)));
        int own = UserContext.runAs(a.userId(), () -> inTx(() ->
                transactionsRepository.markRemoved(itemA, ids, removedAt)));

        assertThat(foreign).isZero();
        assertThat(own).isEqualTo(1);
        assertThat(marchExpense(a)).isEqualByComparingTo("0.00");
        assertThat(marchExpense(b)).isEqualByComparingTo("30.00");
    }

    @Test
    void sumIncomeByCategory_saoPauloMonthBoundary_endIsExclusive() {
        seedTransaction(a.account1(), "10.00", "Salary", "2026-12-01T02:59:59Z");
        seedTransaction(a.account1(), "20.00", "Salary", "2026-12-01T03:00:00Z");

        UserContext.runAs(a.userId(), () -> inTx(() -> {
            assertThat(transactionsRepository.sumIncomeByCategory(a.userId(),
                    at("2026-11-01T00:00:00-03:00"), at("2026-12-01T00:00:00-03:00")))
                    .singleElement().satisfies(d -> assertThat(d.total()).isEqualByComparingTo("10.00"));
            return null;
        }));
    }
}
