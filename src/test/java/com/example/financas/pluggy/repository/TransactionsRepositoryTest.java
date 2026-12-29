package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.CardMovement;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.service.TransactionsService;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.report.domain.dto.ExpenseReportCategoryDTO;
import com.example.financas.report.domain.dto.ExpenseReportResponseDTO;
import com.example.financas.report.service.ExpenseReportService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@ActiveProfiles("test")
@Import({TransactionsService.class, TransactionsRepositoryTest.ClockConfig.class})
class TransactionsRepositoryTest {

    @TestConfiguration
    static class ClockConfig {
        @Bean
        java.time.Clock clock() {
            return java.time.Clock.fixed(java.time.Instant.parse("2026-03-15T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private TransactionsService transactionsService;

    @Autowired
    private TransactionsRepository transactionsRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private UserRepository userRepository;

    private User userA;
    private User userB;
    private AccountEntity accountA1;
    private AccountEntity accountA2;
    private AccountEntity accountB;

    @BeforeEach
    void setUp() {
        userA = saveUser("a@test.com", "11111111111");
        userB = saveUser("b@test.com", "22222222222");
        Item itemA = saveItem(userA);
        Item itemB = saveItem(userB);
        accountA1 = saveAccount(itemA);
        accountA2 = saveAccount(itemA);
        accountB = saveAccount(itemB);
    }

    private User saveUser(String email, String cpf) {
        User user = new User();
        user.setCpf(cpf);
        user.setEmail(email);
        user.setName("User " + email);
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        return userRepository.saveAndFlush(user);
    }

    private Item saveItem(User user) {
        Item item = new Item();
        item.setPluggyItemId(UUID.randomUUID().toString());
        item.setStatus(com.example.financas.pluggy.domain.entity.ItemStatus.UPDATED);
        item.setInstitutionName("Banco");
        item.setInstitutionImageUrl("http://img");
        item.setUser(user);
        return itemRepository.saveAndFlush(item);
    }

    private AccountEntity saveAccount(Item item) {
        AccountEntity account = new AccountEntity();
        account.setPluggyAccountId(UUID.randomUUID().toString());
        account.setType("BANK");
        account.setSubtype("CHECKING_ACCOUNT");
        account.setNumber("123");
        account.setBalance(BigDecimal.TEN);
        account.setCurrencyCode("BRL");
        account.setName("Conta");
        account.setItem(item);
        return accountRepository.saveAndFlush(account);
    }

    private Transactions saveTransaction(AccountEntity account, String pluggyId, String amount, String category, OffsetDateTime date) {
        Transactions t = new Transactions();
        t.setPluggyTransactionsId(pluggyId);
        t.setDescription("desc");
        t.setAmount(new BigDecimal(amount));
        t.setDate(date);
        t.setMonthYear("03/2026");
        t.setCategoryId(com.example.financas.category.domain.entity.Category.OTHERS_ID);
        t.setType("DEBIT");
        t.setAccount(account);
        return transactionsRepository.saveAndFlush(t);
    }

    private OffsetDateTime day(int month, int day) {
        return OffsetDateTime.of(2026, month, day, 12, 0, 0, 0, ZoneOffset.UTC);
    }

    @Test
    void findByAccount_withAccounts_returnsPluggyIds() {
        saveTransaction(accountA1, "t1", "-10.00", "Food", day(3, 1));
        saveTransaction(accountA2, "t2", "-20.00", "Food", day(3, 2));

        Set<String> result = transactionsRepository.findByAccount(List.of(accountA1, accountA2));

        assertEquals(Set.of("t1", "t2"), result);
    }

    @Test
    void findByAccount_ignoresOtherAccounts() {
        saveTransaction(accountA1, "t1", "-10.00", "Food", day(3, 1));
        saveTransaction(accountB, "t3", "-30.00", "Food", day(3, 3));

        Set<String> result = transactionsRepository.findByAccount(List.of(accountA1, accountA2));

        assertEquals(Set.of("t1"), result);
    }

    @Test
    void findByUserIdAndTransactionId_owner_returnsTransaction() {
        Transactions saved = saveTransaction(accountA1, "t1", "-10.00", "Food", day(3, 1));

        Optional<Transactions> result = transactionsRepository.findByUserIdAndTransactionId(userA.getId(), saved.getId());

        assertTrue(result.isPresent());
    }

    @Test
    void findByUserIdAndTransactionId_otherUser_returnsEmpty() {
        Transactions saved = saveTransaction(accountA1, "t1", "-10.00", "Food", day(3, 1));

        Optional<Transactions> result = transactionsRepository.findByUserIdAndTransactionId(userB.getId(), saved.getId());

        assertTrue(result.isEmpty());
    }

    @Test
    void findAllTransactions_adminWithOwnTransactions_returnsOnlyOwnNeverOthers() {
        userA.setRole(RoleUser.ADMIN);
        userRepository.saveAndFlush(userA);
        saveTransaction(accountA1, "a1", "-10.00", "Food", day(3, 1));
        saveTransaction(accountB, "b1", "-20.00", "Food", day(3, 2));
        TransactionsFilterDTO filter = new TransactionsFilterDTO(null, null, null, null, null, null, null, null, null, null);

        Page<TransactionsResponseDTO> result =
                transactionsService.findAllTransactions(PageRequest.of(0, 10), filter, userA);

        assertEquals(1, result.getTotalElements());
        assertEquals("a1", result.getContent().get(0).pluggyTransactionsId());
    }

    @Test
    void findAllTransactions_accountIdOfOtherUser_returnsEmpty() {
        saveTransaction(accountB, "b1", "-20.00", "Food", day(3, 2));
        TransactionsFilterDTO filter = new TransactionsFilterDTO(accountB.getId(), null, null, null, null, null, null, null, null, null);

        Page<TransactionsResponseDTO> result =
                transactionsService.findAllTransactions(PageRequest.of(0, 10), filter, userA);

        assertTrue(result.isEmpty());
    }

    @Test
    void absAmountRange_mixedSigns_includesLimitsAndIgnoresSign() {
        saveTransaction(accountA1, "d10", "-10.00", "Food", day(3, 1));
        saveTransaction(accountA1, "c50", "50.00", "Food", day(3, 2));
        saveTransaction(accountA1, "d80", "-80.00", "Food", day(3, 3));
        saveTransaction(accountA1, "c100", "100.00", "Food", day(3, 4));

        var spec = org.springframework.data.jpa.domain.Specification
                .where(com.example.financas.pluggy.repository.spec.TransactionSpec.hasUserId(userA.getId()))
                .and(com.example.financas.pluggy.repository.spec.TransactionSpec.hasAbsAmountAtLeast(new BigDecimal("20")))
                .and(com.example.financas.pluggy.repository.spec.TransactionSpec.hasAbsAmountAtMost(new BigDecimal("80")));

        List<String> ids = transactionsRepository.findAll(spec).stream().map(Transactions::getPluggyTransactionsId).sorted().toList();

        assertEquals(List.of("c50", "d80"), ids);
    }

    @Test
    void descriptionContains_wildcardCharacters_areLiteral() {
        saveTransaction(accountA1, "x1", "-10.00", "Food", day(3, 1));
        Transactions t = saveTransaction(accountA1, "x2", "-10.00", "Food", day(3, 2));
        t.setDescription("Desconto 50% off");
        transactionsRepository.saveAndFlush(t);
        var spec = com.example.financas.pluggy.repository.spec.TransactionSpec.descriptionContains("50%");

        assertEquals(1, transactionsRepository.findAll(spec).size());
        assertEquals(1, transactionsRepository.findAll(
                com.example.financas.pluggy.repository.spec.TransactionSpec.descriptionContains("%")).size());
        assertEquals(0, transactionsRepository.findAll(
                com.example.financas.pluggy.repository.spec.TransactionSpec.descriptionContains("d_sc")).size());
    }

    @Test
    void descriptionContains_percentAndUnderscoreTerms_matchLiterally() {
        String[] descs = {"Taxa 100% ok", "Taxa 1000 ok", "a_b", "axb"};
        for (int i = 0; i < descs.length; i++) {
            Transactions t = saveTransaction(accountA1, "e" + i, "-1.00", "Food", day(3, 1 + i));
            t.setDescription(descs[i]);
            transactionsRepository.saveAndFlush(t);
        }
        assertEquals(List.of("Taxa 100% ok"), transactionsRepository.findAll(
                com.example.financas.pluggy.repository.spec.TransactionSpec.descriptionContains("100%")).stream().map(Transactions::getDescription).toList());
        assertEquals(List.of("a_b"), transactionsRepository.findAll(
                com.example.financas.pluggy.repository.spec.TransactionSpec.descriptionContains("a_b")).stream().map(Transactions::getDescription).toList());
    }

    @Test
    void dateRange_endOfDayBoundary_includes2330AndExcludesNextMidnightSaoPaulo() {
        java.time.ZoneId sp = java.time.ZoneId.of("America/Sao_Paulo");
        saveTransaction(accountA1, "in", "-1.00", "Food", java.time.LocalDate.of(2026, 3, 10).atTime(23, 30).atZone(sp).toOffsetDateTime());
        saveTransaction(accountA1, "out", "-1.00", "Food", java.time.LocalDate.of(2026, 3, 11).atStartOfDay(sp).toOffsetDateTime());
        java.time.LocalDate end = java.time.LocalDate.of(2026, 3, 10);
        var spec = org.springframework.data.jpa.domain.Specification
                .where(com.example.financas.pluggy.repository.spec.TransactionSpec.hasUserId(userA.getId()))
                .and(com.example.financas.pluggy.repository.spec.TransactionSpec.dateBefore(end.plusDays(1).atStartOfDay(sp).toOffsetDateTime()));

        assertEquals(List.of("in"), transactionsRepository.findAll(spec).stream().map(Transactions::getPluggyTransactionsId).toList());
    }

    private void saveExpense(User user, String amount, String monthYear, OffsetDateTime date) {
        Transactions t = new Transactions();
        t.setDescription("desc");
        t.setAmount(new BigDecimal(amount));
        t.setDate(date);
        t.setMonthYear(monthYear);
        t.setCategoryId(com.example.financas.category.domain.entity.Category.OTHERS_ID);
        t.setType("DEBIT");
        t.setSource(com.example.financas.pluggy.domain.entity.TransactionSource.MANUAL);
        t.setUser(user);
        transactionsRepository.saveAndFlush(t);
    }

    @Test
    void sumMonthlyExpensesByCategory_mixedData_sumsOnlyOwnExpensesInRangeByMonth() {
        saveExpense(userA, "-10.00", "01/2026", day(1, 5));
        saveExpense(userA, "-5.50", "01/2026", day(1, 20));
        saveExpense(userA, "-7.00", "02/2026", day(2, 3));
        saveExpense(userA, "100.00", "02/2026", day(2, 4));    // receita
        saveExpense(userA, "-99.00", "03/2026", day(3, 1));    // fora do periodo
        saveExpense(userB, "-50.00", "01/2026", day(1, 5));    // outro usuario

        var result = transactionsRepository.sumMonthlyExpensesByCategory(userA.getId(), day(1, 1), day(3, 1));

        assertEquals(2, result.size());
        var jan = result.stream().filter(r -> r.monthYear().equals("01/2026")).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("15.50").compareTo(jan.total()));
        var feb = result.stream().filter(r -> r.monthYear().equals("02/2026")).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("7.00").compareTo(feb.total()));
    }

    @Test
    void findFirstDateByUserId_withAndWithoutTransactions_returnsMinOrNull() {
        saveExpense(userA, "-10.00", "02/2026", day(2, 3));
        saveExpense(userA, "100.00", "01/2026", day(1, 5));

        assertEquals(day(1, 5).toInstant(), transactionsRepository.findFirstDateByUserId(userA.getId()).toInstant());
        assertNull(transactionsRepository.findFirstDateByUserId(userB.getId()));
    }

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    private Transactions saveClassified(AccountEntity account, String pluggyId, String amount, CardMovement movement) {
        Transactions t = saveTransaction(account, pluggyId, amount, "Food", day(3, 1));
        t.setCardMovement(movement);
        return transactionsRepository.saveAndFlush(t);
    }

    private void saveOthersCategory() {
        entityManager.createNativeQuery("INSERT INTO category (id, name, kind, active, created_at, updated_at) "
                        + "VALUES (?, 'Outros', 'BOTH', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
                .setParameter(1, com.example.financas.category.domain.entity.Category.OTHERS_ID)
                .executeUpdate();
    }

    private void makeCard(AccountEntity account, boolean active) {
        account.setType("CREDIT");
        account.setActive(active);
        accountRepository.saveAndFlush(account);
    }

    /** Compra de 100 e estorno de 30 no accountA2, fatura de 100 e debito de 20 na conta, 5 manual. */
    private void seedCardMovements() {
        saveOthersCategory();
        saveTransaction(accountA2, "buy", "-100.00", "Food", day(3, 1));
        saveClassified(accountA2, "refund", "30.00", CardMovement.REFUND);
        saveClassified(accountA1, "bill", "-100.00", CardMovement.BILL_PAYMENT);
        saveTransaction(accountA1, "debit", "-20.00", "Food", day(3, 2));
        saveExpense(userA, "-5.00", "03/2026", day(3, 3));
    }

    /** As seis consultas de despesa devem concordar para um usuario com uma unica categoria e mes. */
    private void assertExpense(User user, String expected) {
        BigDecimal value = new BigDecimal(expected);
        UUID others = com.example.financas.category.domain.entity.Category.OTHERS_ID;

        var media = transactionsRepository.calculateMedia(day(3, 1), day(4, 1), List.of(user));
        assertEquals(1, media.size());
        assertEquals(0, value.compareTo(media.get(0).amountMedia()), "calculateMedia");

        var byUser = transactionsRepository.sumExpensesByUser(List.of(user.getId()), day(3, 1), day(4, 1));
        assertEquals(1, byUser.size());
        assertEquals(0, value.compareTo(byUser.get(0).total()), "sumExpensesByUser");

        assertEquals(0, value.compareTo(transactionsRepository
                .sumExpensesByUserAndPeriod(user.getId(), day(3, 1), day(4, 1))), "sumExpensesByUserAndPeriod");

        var sums = transactionsRepository.calculateAVGAndSUM(List.of(others), day(3, 1), day(3, 31), user.getId());
        assertEquals(1, sums.size());
        assertEquals(0, value.negate().compareTo(sums.get(0).SUM()), "calculateAVGAndSUM");

        var top = transactionsRepository.topExpenseCategories(user.getId(), day(3, 1), day(4, 1), PageRequest.of(0, 5));
        if (value.signum() == 0) {
            assertTrue(top.isEmpty(), "topExpenseCategories");
        } else {
            assertEquals(0, value.compareTo(top.get(0).SUM()), "topExpenseCategories");
        }

        var monthly = transactionsRepository.sumMonthlyExpensesByCategory(user.getId(), day(3, 1), day(4, 1));
        assertEquals(1, monthly.size());
        // Sem limite em zero na consulta; o ForecastService limita depois de somar as categorias.
        assertEquals(0, value.compareTo(monthly.get(0).total().max(BigDecimal.ZERO)), "sumMonthlyExpensesByCategory");
    }

    @Test
    void expenseQueries_activeCard_ignoreBillPaymentAndSubtractRefund() {
        makeCard(accountA2, true);
        seedCardMovements();

        assertExpense(userA, "95.00");
        assertEquals(0, BigDecimal.ZERO.compareTo(
                transactionsRepository.sumIncomeByUserAndPeriod(userA.getId(), day(3, 1), day(4, 1))));
    }

    private void saveOwnTransfer(AccountEntity account, String pluggyId, String amount) {
        Transactions t = saveTransaction(account, pluggyId, amount, "Food", day(3, 5));
        t.setOwnTransfer(true);
        transactionsRepository.saveAndFlush(t);
    }

    @Test
    void totals_ownTransfer_isNeitherExpenseNorIncome() {
        saveOthersCategory();
        saveTransaction(accountA1, "pix-third-party", "-20.00", "Food", day(3, 2));
        saveTransaction(accountA1, "salary", "200.00", "Food", day(3, 3));
        saveOwnTransfer(accountA1, "out", "-1000.00");
        saveOwnTransfer(accountA2, "in", "1000.00");

        assertExpense(userA, "20.00");
        BigDecimal income = new BigDecimal("200.00");
        assertEquals(0, income.compareTo(
                transactionsRepository.sumIncomeByUserAndPeriod(userA.getId(), day(3, 1), day(4, 1))));
        assertEquals(0, income.compareTo(transactionsRepository
                .calculateMedia(day(3, 1), day(4, 1), List.of(userA)).get(0).expectedReturn()));
    }

    @Test
    void expenseQueries_disconnectedCard_keepsBillPaymentOut() {
        makeCard(accountA2, true);
        seedCardMovements();
        assertExpense(userA, "95.00");

        makeCard(accountA2, false);

        assertExpense(userA, "95.00");
    }

    @Test
    void expenseQueries_onlyOtherUserHasCard_countBillPayment() {
        makeCard(accountB, true);
        saveOthersCategory();
        saveTransaction(accountB, "buyB", "-40.00", "Food", day(3, 1));
        saveClassified(accountA1, "bill", "-100.00", CardMovement.BILL_PAYMENT);

        assertExpense(userA, "100.00");
    }

    @Test
    void expenseQueries_refundGreaterThanPurchases_areZero() {
        makeCard(accountA2, true);
        saveOthersCategory();
        saveTransaction(accountA2, "buy", "-10.00", "Food", day(3, 1));
        saveClassified(accountA2, "refund", "50.00", CardMovement.REFUND);

        assertExpense(userA, "0.00");
    }

    @Test
    void calculateMedia_onlyIgnoredBillPayment_keepsUserWithZero() {
        makeCard(accountA2, true);
        saveTransaction(accountA2, "buy", "-100.00", "Food", day(2, 20));    // antes do periodo, dentro dos 40 dias
        saveClassified(accountA1, "bill", "-100.00", CardMovement.BILL_PAYMENT);

        var media = transactionsRepository.calculateMedia(day(3, 1), day(4, 1), List.of(userA));

        assertEquals(1, media.size());
        assertEquals(0, BigDecimal.ZERO.compareTo(media.get(0).amountMedia()));
    }

    /** Somar os lancamentos pela classificacao tem de dar os mesmos totais das consultas. */
    @Test
    void findIdsCounted_mixedData_matchTheTotals() {
        makeCard(accountA2, true);
        seedCardMovements();
        saveTransaction(accountA2, "card-credit", "100.00", "Food", day(3, 4));
        saveTransaction(accountA1, "salary", "200.00", "Food", day(3, 3));
        saveOwnTransfer(accountA1, "out", "-1000.00");
        saveOwnTransfer(accountA1, "in", "1000.00");
        List<UUID> ids = transactionsRepository.findAll().stream().map(Transactions::getId).toList();

        var expenses = transactionsRepository.findAllById(transactionsRepository.findIdsCountedAsExpense(ids));
        var incomes = transactionsRepository.findAllById(transactionsRepository.findIdsCountedAsIncome(ids));

        assertEquals(java.util.Set.of("-100.00", "30.00", "-20.00", "-5.00"),
                expenses.stream().map(t -> t.getAmount().toPlainString()).collect(java.util.stream.Collectors.toSet()));
        assertEquals(0, marchExpense().negate().compareTo(
                expenses.stream().map(Transactions::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertEquals(List.of("200.00"), incomes.stream().map(t -> t.getAmount().toPlainString()).toList());
    }

    @Test
    void incomeQueries_creditCardCredits_areExcludedAndManualAndBankRemain() {
        accountA2.setType("CREDIT");
        accountRepository.saveAndFlush(accountA2);
        accountB.setType("CREDIT");
        accountRepository.saveAndFlush(accountB);
        saveTransaction(accountA2, "buy", "-100.00", "Food", day(3, 1));
        saveTransaction(accountA2, "pay", "100.00", "Food", day(3, 2));
        saveTransaction(accountA1, "salary", "200.00", "Food", day(3, 3));
        saveExpense(userA, "50.00", "03/2026", day(3, 4));              // receita MANUAL, sem conta
        saveTransaction(accountB, "payB", "100.00", "Food", day(3, 2));

        assertEquals(0, new BigDecimal("250.00").compareTo(
                transactionsRepository.sumIncomeByUserAndPeriod(userA.getId(), day(3, 1), day(4, 1))));

        var media = transactionsRepository.calculateMedia(day(3, 1), day(4, 1), List.of(userA, userB));

        assertEquals(2, media.size());
        var a = media.stream().filter(d -> d.user().getId().equals(userA.getId())).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("100.00").compareTo(a.amountMedia()));
        assertEquals(0, new BigDecimal("250.00").compareTo(a.expectedReturn()));
        var b = media.stream().filter(d -> d.user().getId().equals(userB.getId())).findFirst().orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(b.amountMedia()));
        assertEquals(0, BigDecimal.ZERO.compareTo(b.expectedReturn()));
    }

    private BigDecimal marchExpense() {
        return transactionsRepository.sumExpensesByUserAndPeriod(userA.getId(), day(3, 1), day(4, 1));
    }

    private Transactions saveBill(OffsetDateTime date) {
        Transactions bill = saveClassified(accountA1, "bill-" + UUID.randomUUID(), "-100.00", CardMovement.BILL_PAYMENT);
        bill.setDate(date);
        return transactionsRepository.saveAndFlush(bill);
    }

    private void remove(Transactions t) {
        t.setRemovedAt(java.time.Instant.parse("2026-03-10T00:00:00Z"));
        transactionsRepository.saveAndFlush(t);
    }

    @Test
    void billPayment_onlyBankAccounts_countsAsExpense() {
        saveBill(day(3, 1));
        saveTransaction(accountA1, "debit", "-20.00", "Food", day(3, 1));

        assertEquals(0, new BigDecimal("120.00").compareTo(marchExpense()));
    }

    @Test
    void billPayment_beforeFirstCardPurchase_countsAsExpense() {
        makeCard(accountA2, true);
        saveBill(day(3, 1));
        saveTransaction(accountA2, "buy", "-50.00", "Food", day(3, 2));

        assertEquals(0, new BigDecimal("150.00").compareTo(marchExpense()));
    }

    @Test
    void billPayment_purchaseExactly40DaysBefore_isLeftOut() {
        makeCard(accountA2, true);
        saveTransaction(accountA2, "buy", "-50.00", "Food", day(1, 30));
        saveBill(day(3, 11));

        assertEquals(0, BigDecimal.ZERO.compareTo(marchExpense()));
    }

    @Test
    void billPayment_purchase41DaysBefore_countsAsExpense() {
        makeCard(accountA2, true);
        saveTransaction(accountA2, "buy", "-50.00", "Food", day(1, 29));
        saveBill(day(3, 11));

        assertEquals(0, new BigDecimal("100.00").compareTo(marchExpense()));
    }

    @Test
    void billPayment_removedPurchase_countsAsExpense() {
        makeCard(accountA2, true);
        remove(saveTransaction(accountA2, "buy", "-50.00", "Food", day(3, 1)));
        saveBill(day(3, 2));

        assertEquals(0, new BigDecimal("100.00").compareTo(marchExpense()));
    }

    @Autowired
    private com.example.financas.report.repository.ExpenseReportExportRepository exportRepository;

    @Test
    void removedTransactions_areInvisibleToEveryQuery() {
        saveOthersCategory();
        UUID others = com.example.financas.category.domain.entity.Category.OTHERS_ID;
        Transactions expense = saveTransaction(accountA1, "out", "-10.00", "Food", day(3, 1));
        remove(expense);
        remove(saveTransaction(accountA1, "in", "90.00", "Food", day(3, 2)));
        OffsetDateTime start = day(3, 1);
        OffsetDateTime end = day(4, 1);
        UUID id = userA.getId();

        assertEquals(0, BigDecimal.ZERO.compareTo(marchExpense()));
        assertEquals(0, BigDecimal.ZERO.compareTo(transactionsRepository.sumIncomeByUserAndPeriod(id, start, end)));
        assertTrue(transactionsRepository.calculateMedia(start, end, List.of(userA)).isEmpty());
        assertTrue(transactionsRepository.sumExpensesByUser(List.of(id), start, end).isEmpty());
        assertTrue(transactionsRepository.calculateAVGAndSUM(List.of(others), start, end, id).isEmpty());
        assertTrue(transactionsRepository.topExpenseCategories(id, start, end, PageRequest.of(0, 5)).isEmpty());
        assertTrue(transactionsRepository.sumMonthlyExpensesByCategory(id, start, end).isEmpty());
        assertTrue(transactionsRepository.sumIncomeByCategory(id, start, end).isEmpty());
        assertFalse(transactionsRepository.existsByUserAndPeriod(id, start, end));
        assertNull(transactionsRepository.findFirstDateByUserId(id));
        assertTrue(transactionsRepository.find3MonthsAgo(userA, day(1, 1)).isEmpty());
        assertTrue(transactionsRepository.findByUserIdAndTransactionId(id, expense.getId()).isEmpty());
        assertTrue(exportRepository.findExportRows(id, start, end, PageRequest.of(0, 10)).isEmpty());
        TransactionsFilterDTO legacy = new TransactionsFilterDTO(null, null, null, null, null, null, null, null, null, null);
        assertTrue(transactionsService.findAllTransactions(PageRequest.of(0, 10), legacy, userA).isEmpty());
        var crud = new com.example.financas.pluggy.service.TransactionCrudService(transactionsRepository,
                categoryRepository, null, java.time.Clock.systemUTC());
        var filter = new com.example.financas.pluggy.domain.dto.TransactionListFilterDTO(
                null, null, null, null, null, null, null, null, null);
        assertTrue(crud.list(filter, PageRequest.of(0, 10), userA).isEmpty());
        // Seguem visiveis para a importacao (sem duplicar) e para a categoria em uso (FK).
        assertEquals(Set.of("out", "in"), transactionsRepository.findByAccount(List.of(accountA1)));
        assertEquals(2, transactionsRepository
                .findByAccountInAndPluggyTransactionsIdIn(List.of(accountA1), List.of("out", "in")).size());
        assertTrue(transactionsRepository.existsByCategoryId(others));
    }

    private java.time.Instant removedAtOf(Transactions t) {
        return transactionsRepository.findById(t.getId()).orElseThrow().getRemovedAt();
    }

    @Test
    void markRemoved_onlyPluggyRowsOfTheItem_isIdempotent() {
        Item otherItem = saveItem(userA);
        AccountEntity otherItemAccount = saveAccount(otherItem);
        Transactions target = saveTransaction(accountA1, "p1", "-10.00", "Food", day(3, 1));
        Transactions second = saveTransaction(accountA2, "p2", "-10.00", "Food", day(3, 1));
        Transactions untouched = saveTransaction(accountA1, "p3", "-10.00", "Food", day(3, 1));
        Transactions sameUserOtherItem = saveTransaction(otherItemAccount, "p4", "-10.00", "Food", day(3, 1));
        Transactions otherUser = saveTransaction(accountB, "p5", "-10.00", "Food", day(3, 1));
        saveExpense(userA, "-5.00", "03/2026", day(3, 1));    // manual
        String itemId = accountA1.getItem().getPluggyItemId();
        List<String> ids = List.of("p1", "p2", "p4", "p5", "desconhecido");
        java.time.Instant first = java.time.Instant.parse("2026-03-10T00:00:00Z");

        assertEquals(2, transactionsRepository.markRemoved(itemId, ids, first));
        assertEquals(0, transactionsRepository.markRemoved(itemId, ids, first.plusSeconds(60)));
        entityManager.clear();

        assertEquals(first, removedAtOf(target));
        assertEquals(first, removedAtOf(second));
        assertNull(removedAtOf(untouched));
        assertNull(removedAtOf(sameUserOtherItem));
        assertNull(removedAtOf(otherUser));
        assertEquals(1, transactionsRepository.findAll().stream()
                .filter(t -> t.getSource() == com.example.financas.pluggy.domain.entity.TransactionSource.MANUAL
                        && t.getRemovedAt() == null).count());
    }

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private BudgetRepository budgetRepository;

    /** Resumo mensal sobre os repositorios reais, com o relogio em dezembro de 2026. */
    private ExpenseReportResponseDTO report(String month, User user) {
        java.time.Clock clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);
        return new ExpenseReportService(transactionsRepository, categoryRepository, budgetRepository, clock)
                .monthlyReport(month, user);
    }

    private void saveCategory(UUID id, String name) {
        entityManager.createNativeQuery("INSERT INTO category (id, name, kind, active, created_at, updated_at) "
                        + "VALUES (?, ?, 'BOTH', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")
                .setParameter(1, id)
                .setParameter(2, name)
                .executeUpdate();
    }

    @Test
    void sumIncomeByCategory_mixedData_groupsOnlyOwnIncomeInRange() {
        UUID salary = UUID.randomUUID();
        accountA2.setType("CREDIT");
        accountRepository.saveAndFlush(accountA2);
        Transactions pay = saveTransaction(accountA1, "salary", "200.00", "Food", day(3, 3));
        pay.setCategoryId(salary);
        transactionsRepository.saveAndFlush(pay);
        saveExpense(userA, "50.00", "03/2026", day(3, 4));                  // receita manual, sem conta
        saveTransaction(accountA1, "debit", "-20.00", "Food", day(3, 2));   // despesa
        saveTransaction(accountA2, "card", "100.00", "Food", day(3, 2));    // credito no cartao
        saveOwnTransfer(accountA1, "own", "1000.00");
        saveTransaction(accountA1, "april", "70.00", "Food", day(4, 2));    // fora do periodo
        saveTransaction(accountB, "other", "500.00", "Food", day(3, 2));    // outro usuario

        var result = transactionsRepository.sumIncomeByCategory(userA.getId(), day(3, 1), day(4, 1));

        assertEquals(2, result.size());
        var bySalary = result.stream().filter(r -> r.categoryId().equals(salary)).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("200.00").compareTo(bySalary.total()));
        var byOthers = result.stream().filter(r -> !r.categoryId().equals(salary)).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("50.00").compareTo(byOthers.total()));
    }

    @Test
    void monthlyReport_billPaymentOwnTransferAndOtherUser_countsOnlyOwnPurchaseForAdmin() {
        userA.setRole(RoleUser.ADMIN);
        userRepository.saveAndFlush(userA);
        saveOthersCategory();
        makeCard(accountA2, true);
        saveTransaction(accountA2, "buy", "-100.00", "Food", day(3, 1));
        saveClassified(accountA1, "bill", "-100.00", CardMovement.BILL_PAYMENT);
        saveOwnTransfer(accountA1, "out", "-1000.00");
        saveOwnTransfer(accountA1, "in", "1000.00");
        saveTransaction(accountB, "b-out", "-999.00", "Food", day(3, 1));
        saveTransaction(accountB, "b-in", "999.00", "Food", day(3, 1));

        ExpenseReportResponseDTO report = report("2026-03", userA);

        assertEquals(new BigDecimal("100.00"), report.totalExpenses());
        assertEquals(new BigDecimal("0.00"), report.totalIncome());
        assertEquals(new BigDecimal("-100.00"), report.balance());
    }

    @Test
    void monthlyReport_saoPauloMonthBoundary_splitsBetweenNovemberAndDecember() {
        saveOthersCategory();
        saveTransaction(accountA1, "nov", "-10.00", "Food", OffsetDateTime.parse("2026-12-01T02:59:59Z"));
        saveTransaction(accountA1, "dec", "-20.00", "Food", OffsetDateTime.parse("2026-12-01T03:00:00Z"));

        assertEquals(new BigDecimal("10.00"), report("2026-11", userA).totalExpenses());
        assertEquals(new BigDecimal("20.00"), report("2026-12", userA).totalExpenses());
    }

    @Test
    void monthlyReport_inactiveAccount_keepsItsExpenses() {
        saveOthersCategory();
        accountA1.setActive(false);
        accountRepository.saveAndFlush(accountA1);
        saveTransaction(accountA1, "old", "-10.00", "Food", day(3, 1));

        ExpenseReportResponseDTO report = report("2026-03", userA);

        assertTrue(report.hasData());
        assertEquals(new BigDecimal("10.00"), report.totalExpenses());
    }

    @Test
    void monthlyReport_refundInAnotherCategory_listsGrossPurchaseAndAdjustment() {
        UUID shopping = UUID.randomUUID();
        saveOthersCategory();
        saveCategory(shopping, "Compras");
        makeCard(accountA2, true);
        Transactions buy = saveTransaction(accountA2, "buy", "-100.00", "Food", day(3, 1));
        buy.setCategoryId(shopping);
        transactionsRepository.saveAndFlush(buy);
        saveClassified(accountA2, "refund", "30.00", CardMovement.REFUND);

        ExpenseReportResponseDTO report = report("2026-03", userA);

        assertEquals(new BigDecimal("70.00"), report.totalExpenses());
        assertEquals(new BigDecimal("-30.00"), report.refundAdjustment());
        assertEquals(List.of("Compras"),
                report.expenseCategories().stream().map(ExpenseReportCategoryDTO::categoryName).toList());
        assertEquals(new BigDecimal("100.00"), report.expenseCategories().get(0).total());
    }

    private static final UUID OTHERS = com.example.financas.category.domain.entity.Category.OTHERS_ID;

    private List<UUID> candidateIds(User user) {
        return transactionsRepository.findCategorizationCandidates(user.getId(), OTHERS, PageRequest.of(0, 100))
                .stream().map(com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO::id).toList();
    }

    @Test
    void findCategorizationCandidates_onlyUntouchedImportedOthersOfTheOwner_newestFirst() {
        Transactions older = saveTransaction(accountA1, "older", "-10.00", "Food", day(3, 1));
        Transactions newer = saveTransaction(accountA2, "newer", "20.00", "Food", day(3, 9));
        saveTransaction(accountB, "other-user", "-10.00", "Food", day(3, 2));
        Transactions overridden = saveTransaction(accountA1, "overridden", "-10.00", "Food", day(3, 3));
        overridden.setCategoryOverridden(true);
        Transactions identified = saveTransaction(accountA1, "identified", "-10.00", "Food", day(3, 4));
        identified.setCategoryId(UUID.randomUUID());
        Transactions bill = saveTransaction(accountA1, "bill", "-10.00", "Food", day(3, 5));
        bill.setCardMovement(CardMovement.BILL_PAYMENT);
        Transactions own = saveTransaction(accountA1, "own", "-10.00", "Food", day(3, 6));
        own.setOwnTransfer(true);
        Transactions removed = saveTransaction(accountA1, "removed", "-10.00", "Food", day(3, 7));
        removed.setRemovedAt(java.time.Instant.parse("2026-03-10T00:00:00Z"));
        Transactions manual = saveTransaction(accountA1, "manual", "-10.00", "Food", day(3, 8));
        manual.setSource(com.example.financas.pluggy.domain.entity.TransactionSource.MANUAL);
        transactionsRepository.saveAllAndFlush(List.of(overridden, identified, bill, own, removed, manual));

        assertEquals(List.of(newer.getId(), older.getId()), candidateIds(userA));
        assertEquals(2, transactionsRepository.countCategorizationCandidates(userA.getId(), OTHERS));
        assertEquals(1, transactionsRepository.countCategorizationCandidates(userB.getId(), OTHERS));
        assertEquals(0, transactionsRepository.countCategorizationCandidates(UUID.randomUUID(), OTHERS));
        assertEquals("Conta", transactionsRepository
                .findCategorizationCandidates(userA.getId(), OTHERS, PageRequest.of(0, 1)).get(0).account());
        assertEquals(Set.of(older.getId()), transactionsRepository.findCategorizationCandidateIds(userA.getId(),
                List.of(older.getId(), overridden.getId(), manual.getId()), OTHERS));
    }

    @Test
    void lockByUserIdAndIds_ignoresRowsOfOtherUsers() {
        Transactions mine = saveTransaction(accountA1, "a", "-10.00", "Food", day(3, 1));
        Transactions foreign = saveTransaction(accountB, "b", "-10.00", "Food", day(3, 1));

        assertEquals(List.of(mine.getId()), transactionsRepository
                .lockByUserIdAndIds(userA.getId(), List.of(mine.getId(), foreign.getId()))
                .stream().map(Transactions::getId).toList());
    }

    @Test
    void findByUserIdAndTransactionIdForUpdate_returnsOnlyOwnNotRemoved() {
        Transactions mine = saveTransaction(accountA1, "a", "-10.00", "Food", day(3, 1));

        assertTrue(transactionsRepository.findByUserIdAndTransactionIdForUpdate(userA.getId(), mine.getId()).isPresent());
        assertTrue(transactionsRepository.findByUserIdAndTransactionIdForUpdate(userB.getId(), mine.getId()).isEmpty());
    }

    @Test
    void applyCategoryToCandidates_changesOnlyOwnCandidatesAndIsIdempotent() {
        UUID chosen = UUID.randomUUID();
        UUID earlier = UUID.randomUUID();
        saveCategory(chosen, "Lazer");
        Transactions candidate = saveTransaction(accountA1, "a", "-10.00", "Food", day(3, 1));
        Transactions corrected = saveTransaction(accountA1, "b", "-10.00", "Food", day(3, 1));
        corrected.setCategoryId(earlier);
        corrected.setCategoryOverridden(true);
        transactionsRepository.saveAndFlush(corrected);
        Transactions foreign = saveTransaction(accountB, "c", "-10.00", "Food", day(3, 1));
        List<UUID> ids = List.of(candidate.getId(), corrected.getId(), foreign.getId());

        assertEquals(1, transactionsRepository.applyCategoryToCandidates(userA.getId(), ids, chosen, OTHERS));
        assertEquals(0, transactionsRepository.applyCategoryToCandidates(userA.getId(), ids, chosen, OTHERS));

        Transactions applied = transactionsRepository.findById(candidate.getId()).orElseThrow();
        assertEquals(chosen, applied.getCategoryId());
        assertTrue(applied.isCategoryOverridden());
        assertEquals(earlier, transactionsRepository.findById(corrected.getId()).orElseThrow().getCategoryId());
        assertEquals(OTHERS, transactionsRepository.findById(foreign.getId()).orElseThrow().getCategoryId());
    }
}
