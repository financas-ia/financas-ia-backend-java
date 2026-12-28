package com.example.financas.report.repository;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.CardMovement;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.ItemStatus;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.report.domain.dto.ExpenseReportClosingSummaryDTO;
import com.example.financas.report.domain.entity.ExpenseReport;
import com.example.financas.report.service.ExpenseReportClosingService;
import com.example.financas.report.service.ExpenseReportService;
import com.example.financas.report.service.ExpenseReportUserDataEraser;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Fechamento de ponta a ponta em H2: substituicao, isolamento entre usuarios, divergencia e purga. */
@DataJpaTest
@ActiveProfiles("test")
@Import({ExpenseReportService.class, ExpenseReportClosingService.class, ExpenseReportUserDataEraser.class,
        ExpenseReportClosingRepositoryTest.ClockConfig.class})
class ExpenseReportClosingRepositoryTest {

    @TestConfiguration
    static class ClockConfig {
        @Bean
        java.time.Clock clock() {
            return java.time.Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private ExpenseReportClosingService service;
    @Autowired
    private ExpenseReportUserDataEraser eraser;
    @Autowired
    private ExpenseReportRepository reportRepository;
    @Autowired
    private ExpenseReportCategoryRepository categoryLineRepository;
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
    private Category category;

    @BeforeEach
    void setUp() {
        userA = saveUser("a@test.com", "11111111111");
        userB = saveUser("b@test.com", "22222222222");
        Item itemA = saveItem(userA);
        bankA = saveAccount(itemA, "BANK");
        cardA = saveAccount(itemA, "CREDIT");
        bankB = saveAccount(saveItem(userB), "BANK");
        Category shopping = new Category();
        shopping.setName("Compras");
        shopping.setKind(CategoryKind.BOTH);
        category = categoryRepository.saveAndFlush(shopping);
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

    private AccountEntity saveAccount(Item item, String type) {
        AccountEntity account = new AccountEntity();
        account.setPluggyAccountId(UUID.randomUUID().toString());
        account.setType(type);
        account.setSubtype("CHECKING_ACCOUNT");
        account.setNumber("123");
        account.setBalance(BigDecimal.TEN);
        account.setCurrencyCode("BRL");
        account.setName("Conta");
        account.setItem(item);
        return accountRepository.saveAndFlush(account);
    }

    private Transactions save(AccountEntity account, String amount, String date) {
        Transactions t = new Transactions();
        t.setDescription("lancamento");
        t.setAmount(new BigDecimal(amount));
        t.setDate(OffsetDateTime.parse(date));
        t.setMonthYear(date.substring(5, 7) + "/" + date.substring(0, 4));
        t.setType("DEBIT");
        t.setCategoryId(category.getId());
        t.setAccount(account);
        return transactionsRepository.saveAndFlush(t);
    }

    private void seedNovember() {
        save(bankA, "-100.00", "2026-11-02T12:00:00Z");
        save(bankA, "500.00", "2026-11-05T12:00:00Z");
        save(bankB, "-80.00", "2026-11-03T12:00:00Z");
    }

    @Test
    void generate_twice_replacesCategoriesWithoutDuplicating() {
        seedNovember();

        assertThat(service.generate("2026-11", userA).created()).isTrue();
        ExpenseReportClosingService.ClosingResult redo = service.generate("2026-11", userA);

        assertThat(redo.created()).isFalse();
        assertThat(reportRepository.count()).isEqualTo(1);
        assertThat(categoryLineRepository.count()).isEqualTo(2);
        assertThat(redo.closing().totalExpenses()).isEqualByComparingTo("100.00");
    }

    @Test
    void find_otherUsersClosing_isNotFoundAndListIsIsolated() {
        seedNovember();
        service.generate("2026-11", userA);

        assertThatThrownBy(() -> service.find("2026-11", userB)).isInstanceOf(NotFoundException.class);
        assertThat(service.list(userB, PageRequest.of(0, 10))).isEmpty();
    }

    @Test
    void list_severalMonths_returnsMostRecentFirst() {
        save(bankA, "-10.00", "2026-09-10T12:00:00Z");
        save(bankA, "-20.00", "2026-10-10T12:00:00Z");
        seedNovember();
        service.generate("2026-10", userA);
        service.generate("2026-09", userA);
        service.generate("2026-11", userA);

        assertThat(service.list(userA, PageRequest.of(0, 10)).getContent())
                .extracting(ExpenseReportClosingSummaryDTO::month)
                .containsExactly("2026-11", "2026-10", "2026-09");
    }

    @Test
    void find_afterEditAndRename_keepsSavedValuesAndNames() {
        seedNovember();
        service.generate("2026-11", userA);
        category.setName("Lojas");
        categoryRepository.saveAndFlush(category);

        assertThat(service.find("2026-11", userA).outdated()).isFalse();

        save(bankA, "-50.00", "2026-11-20T12:00:00Z");
        var found = service.find("2026-11", userA);

        assertThat(found.outdated()).isTrue();
        assertThat(found.totalExpenses()).isEqualByComparingTo("100.00");
        assertThat(found.currentTotals().totalExpenses()).isEqualByComparingTo("150.00");
        assertThat(found.expenseCategories().get(0).categoryName()).isEqualTo("Compras");
    }

    @Test
    void find_afterCardDisconnected_keepsSavedValues() {
        seedNovember();
        save(cardA, "-30.00", "2026-11-04T12:00:00Z");
        Transactions bill = save(bankA, "-70.00", "2026-11-08T12:00:00Z");
        bill.setCardMovement(CardMovement.BILL_PAYMENT);
        transactionsRepository.saveAndFlush(bill);
        service.generate("2026-11", userA);
        cardA.setActive(false);
        accountRepository.saveAndFlush(cardA);

        var found = service.find("2026-11", userA);

        assertThat(found.totalExpenses()).isEqualByComparingTo("130.00");
        assertThat(found.outdated()).isFalse();
    }

    @Test
    void closeAndReview_editBeforeAndInsideTheReviewWindow_revisesOnlyTheMonthInside() {
        save(bankA, "-10.00", "2026-09-10T12:00:00Z");
        save(bankA, "-20.00", "2026-10-10T12:00:00Z");
        service.generate("2026-09", userA);
        service.generate("2026-10", userA);
        save(bankA, "-5.00", "2026-09-11T12:00:00Z");
        save(bankA, "-5.00", "2026-10-11T12:00:00Z");

        var result = service.closeAndReview(userA.getId(), null, java.time.YearMonth.of(2026, 10));

        assertThat(result.revised()).isEqualTo(1);
        assertThat(service.find("2026-10", userA).totalExpenses()).isEqualByComparingTo("25.00");
        var outside = service.find("2026-09", userA);
        assertThat(outside.totalExpenses()).isEqualByComparingTo("10.00");
        assertThat(outside.outdated()).isTrue();
    }

    @Test
    void save_secondClosingOfSameUserAndMonth_violatesUniqueness() {
        seedNovember();
        service.generate("2026-11", userA);
        ExpenseReport duplicate = new ExpenseReport();
        duplicate.setUserId(userA.getId());
        duplicate.setReferenceMonth(LocalDate.of(2026, 11, 1));
        duplicate.setTotalExpenses(BigDecimal.ZERO);
        duplicate.setTotalIncome(BigDecimal.ZERO);
        duplicate.setTransfersTotal(BigDecimal.ZERO);
        duplicate.setInvestmentsTotal(BigDecimal.ZERO);
        duplicate.setRuleVersion(1);
        duplicate.setGeneratedAt(Instant.parse("2026-12-15T12:00:00Z"));

        assertThatThrownBy(() -> reportRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void erase_twice_removesOnlyThatUser() {
        seedNovember();
        service.generate("2026-11", userA);
        service.generate("2026-11", userB);

        eraser.erase(userA.getId());
        eraser.erase(userA.getId());

        assertThat(reportRepository.findByUserIdAndReferenceMonth(userA.getId(), LocalDate.of(2026, 11, 1))).isEmpty();
        assertThat(reportRepository.count()).isEqualTo(1);
        assertThat(categoryLineRepository.count()).isEqualTo(1);
    }
}
