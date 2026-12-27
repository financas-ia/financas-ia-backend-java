package com.example.financas.report.repository;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.CardMovement;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.ItemStatus;
import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.report.domain.dto.ReportExportRowDTO;
import com.example.financas.report.service.ExpenseReportExportService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@Import({ExpenseReportExportService.class, ExpenseReportExportRepositoryTest.ClockConfig.class})
class ExpenseReportExportRepositoryTest {

    @TestConfiguration
    static class ClockConfig {
        @Bean
        java.time.Clock clock() {
            return java.time.Clock.fixed(java.time.Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    private static final OffsetDateTime START = OffsetDateTime.parse("2026-11-01T00:00:00-03:00");
    private static final OffsetDateTime END = OffsetDateTime.parse("2026-12-01T00:00:00-03:00");

    @Autowired
    private ExpenseReportExportRepository repository;
    @Autowired
    private ExpenseReportExportService service;
    @Autowired
    private TransactionsRepository transactionsRepository;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private CategoryRepository categoryRepository;

    private User userA;
    private User userB;
    private AccountEntity bankA;
    private AccountEntity cardA;
    private AccountEntity bankB;
    private UUID categoryId;

    @BeforeEach
    void setUp() {
        userA = saveUser("a@test.com", "11111111111");
        userB = saveUser("b@test.com", "22222222222");
        Item itemA = saveItem(userA);
        bankA = saveAccount(itemA, "BANK", "Conta");
        cardA = saveAccount(itemA, "CREDIT", "Cartão");
        bankB = saveAccount(saveItem(userB), "BANK", "Conta B");
        Category category = new Category();
        category.setName("Compras");
        category.setKind(CategoryKind.BOTH);
        categoryId = categoryRepository.saveAndFlush(category).getId();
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
        item.setStatus(ItemStatus.UPDATED);
        item.setInstitutionName("Banco");
        item.setInstitutionImageUrl("http://img");
        item.setUser(user);
        return itemRepository.saveAndFlush(item);
    }

    private AccountEntity saveAccount(Item item, String type, String name) {
        AccountEntity account = new AccountEntity();
        account.setPluggyAccountId(UUID.randomUUID().toString());
        account.setType(type);
        account.setSubtype("CHECKING_ACCOUNT");
        account.setNumber("123");
        account.setBalance(BigDecimal.TEN);
        account.setCurrencyCode("BRL");
        account.setName(name);
        account.setItem(item);
        return accountRepository.saveAndFlush(account);
    }

    private Transactions transaction(String description, String amount, String date) {
        Transactions t = new Transactions();
        t.setDescription(description);
        t.setAmount(new BigDecimal(amount));
        t.setDate(OffsetDateTime.parse(date));
        t.setMonthYear("11/2026");
        t.setType("DEBIT");
        t.setCategoryId(categoryId);
        return t;
    }

    private Transactions save(AccountEntity account, String description, String amount, String date) {
        Transactions t = transaction(description, amount, date);
        t.setAccount(account);
        return transactionsRepository.saveAndFlush(t);
    }

    private void saveManual(User user, String description, String amount, String date) {
        Transactions t = transaction(description, amount, date);
        t.setSource(TransactionSource.MANUAL);
        t.setUser(user);
        transactionsRepository.saveAndFlush(t);
    }

    private void classify(Transactions t, CardMovement movement) {
        t.setCardMovement(movement);
        transactionsRepository.saveAndFlush(t);
    }

    private List<ReportExportRowDTO> rows(User user) {
        return repository.findExportRows(user.getId(), START, END, PageRequest.of(0, 100));
    }

    /** Compra, estorno e pagamento de fatura no cartao ativo, salario, lancamento manual e transferencia propria. */
    private void seedMonth() {
        save(cardA, "compra", "-100.00", "2026-11-02T12:00:00Z");
        classify(save(cardA, "estorno", "10.00", "2026-11-03T12:00:00Z"), CardMovement.REFUND);
        save(cardA, "credito da fatura", "100.00", "2026-11-04T12:00:00Z");
        classify(save(bankA, "pagamento da fatura", "-100.00", "2026-11-04T13:00:00Z"), CardMovement.BILL_PAYMENT);
        save(bankA, "salario", "500.00", "2026-11-05T12:00:00Z");
        saveManual(userA, "feira", "-10.00", "2026-11-06T12:00:00Z");
        Transactions transfer = save(bankA, "para mim", "-1000.00", "2026-11-07T12:00:00Z");
        transfer.setOwnTransfer(true);
        transactionsRepository.saveAndFlush(transfer);
    }

    @Test
    void findExportRows_mixedMonth_returnsOnlyExpenseAndIncomeRowsInDateOrder() {
        seedMonth();

        List<ReportExportRowDTO> result = rows(userA);

        assertThat(result).extracting(ReportExportRowDTO::description)
                .containsExactly("compra", "estorno", "salario", "feira");
        assertThat(result).extracting(ReportExportRowDTO::expense).containsExactly(true, true, false, true);
        assertThat(result.get(1).amount()).isEqualByComparingTo("10.00");
    }

    @Test
    void findExportRows_accountAndManual_fillsNamesOnlyForImported() {
        seedMonth();

        List<ReportExportRowDTO> result = rows(userA);

        assertThat(result.get(0).category()).isEqualTo("Compras");
        assertThat(result.get(0).account()).isEqualTo("Cartão");
        assertThat(result.get(0).institution()).isEqualTo("Banco");
        assertThat(result.get(3).source()).isEqualTo(TransactionSource.MANUAL);
        assertThat(result.get(3).account()).isNull();
        assertThat(result.get(3).institution()).isNull();
    }

    @Test
    void findExportRows_twoUsers_neverReturnsTheOtherEvenForAdmin() {
        userA.setRole(RoleUser.ADMIN);
        userRepository.saveAndFlush(userA);
        save(bankA, "de A", "-10.00", "2026-11-02T12:00:00Z");
        save(bankB, "de B", "-20.00", "2026-11-02T12:00:00Z");
        saveManual(userB, "manual de B", "-30.00", "2026-11-02T12:00:00Z");

        assertThat(rows(userA)).extracting(ReportExportRowDTO::description).containsExactly("de A");
        assertThat(rows(userB)).extracting(ReportExportRowDTO::description)
                .containsExactlyInAnyOrder("de B", "manual de B");
    }

    @Test
    void findExportRows_monthBoundaries_usesSaoPauloInterval() {
        save(bankA, "antes", "-1.00", "2026-11-01T02:59:59Z");
        save(bankA, "primeiro", "-1.00", "2026-11-01T03:00:00Z");
        save(bankA, "ultimo", "-1.00", "2026-12-01T02:59:59Z");
        save(bankA, "depois", "-1.00", "2026-12-01T03:00:00Z");

        assertThat(rows(userA)).extracting(ReportExportRowDTO::description).containsExactly("primeiro", "ultimo");
    }

    @Test
    void findExportRows_pageSize_limitsRows() {
        seedMonth();

        assertThat(repository.findExportRows(userA.getId(), START, END, PageRequest.of(0, 2))).hasSize(2);
    }

    @Test
    void export_amountColumn_sumsToIncomeMinusExpense() {
        seedMonth();

        String csv = new String(service.export("2026-11", userA).content(), StandardCharsets.UTF_8);

        BigDecimal sum = csv.lines().skip(1)
                .map(line -> new BigDecimal(line.substring(line.lastIndexOf(';') + 1).replace(',', '.')))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal income = transactionsRepository.sumIncomeByUserAndPeriod(userA.getId(), START, END);
        BigDecimal expense = transactionsRepository.sumExpensesByUserAndPeriod(userA.getId(), START, END);
        assertThat(sum).isEqualByComparingTo(income.subtract(expense)).isEqualByComparingTo("400.00");
    }
}
