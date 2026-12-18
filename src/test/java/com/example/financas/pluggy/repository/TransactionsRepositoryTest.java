package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.dto.CreateBudgetDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.UserExpenseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.service.TransactionsService;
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
        item.setStatus("UPDATED");
        item.setInstitutionName("Banco");
        item.setInstitutionImageUrl("http://img");
        item.setUser(user);
        return itemRepository.saveAndFlush(item);
    }

    private AccountEntity saveAccount(Item item) {
        AccountEntity account = new AccountEntity();
        account.setPluggyAcountId(UUID.randomUUID().toString());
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
        t.setCategory(category);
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
    void calculateAVGAndSUM_withPeriod_sumsOnlyExpensesOfUserInRange() {
        saveTransaction(accountA1, "t1", "-10.00", "Food", day(3, 1));
        saveTransaction(accountA2, "t2", "-20.50", "Food", day(3, 15));
        saveTransaction(accountA1, "t3", "100.00", "Food", day(3, 10));      // receita
        saveTransaction(accountA1, "t4", "-99.00", "Food", day(5, 1));       // fora do periodo
        saveTransaction(accountA1, "t5", "-7.00", "Other", day(3, 5));       // outra categoria
        saveTransaction(accountB, "t6", "-50.00", "Food", day(3, 5));        // outro usuario

        List<TransactionalCategoryAmountDTO> result = transactionsRepository.calculateAVGAndSUM(
                List.of("Food"), day(3, 1).minusDays(1), day(3, 31), userA.getId());

        assertEquals(1, result.size());
        assertEquals("Food", result.get(0).category());
        assertEquals(0, new BigDecimal("-30.50").compareTo(result.get(0).SUM()));
    }

    @Test
    void calculateMedia_withPeriod_sumsPositiveExpensesAndIncomesWithinRange() {
        saveTransaction(accountA1, "m1", "-30.00", "Food", day(1, 10));
        saveTransaction(accountA2, "m2", "-60.00", "Food", day(2, 10));
        saveTransaction(accountA1, "m3", "-90.00", "Food", day(3, 10));
        saveTransaction(accountA1, "m4", "1000.00", "Salary", day(2, 5));
        saveTransaction(accountA1, "m5", "-500.00", "Food", day(4, 1));     // fora (>= end)
        saveTransaction(accountA1, "m6", "-700.00", "Food", day(1, 1).minusDays(5)); // fora (< start)
        saveTransaction(accountB, "m7", "-999.00", "Food", day(2, 10));     // outro usuario

        List<CreateBudgetDTO> result = transactionsRepository.calculateMedia(
                day(1, 1), day(4, 1), List.of(userA, userB));

        assertEquals(2, result.size());
        CreateBudgetDTO dtoA = result.stream().filter(d -> d.user().getId().equals(userA.getId())).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("180.00").compareTo(dtoA.amountMedia()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(dtoA.expectedReturn()));
    }

    @Test
    void calculateMedia_userWithoutTransactionsInRange_isNotReturned() {
        saveTransaction(accountA1, "m1", "-30.00", "Food", day(1, 10));

        List<CreateBudgetDTO> result = transactionsRepository.calculateMedia(
                day(2, 1), day(4, 1), List.of(userA, userB));

        assertTrue(result.isEmpty());
    }

    @Test
    void sumExpensesByUser_withRange_returnsPositiveTotalOnlyOfExpensesInRange() {
        saveTransaction(accountA1, "e1", "-10.00", "Food", day(3, 1));
        saveTransaction(accountA2, "e2", "-20.50", "Food", day(3, 15));
        saveTransaction(accountA1, "e3", "100.00", "Salary", day(3, 10));  // receita
        saveTransaction(accountA1, "e4", "-99.00", "Food", day(4, 1));     // fora (>= end)
        saveTransaction(accountB, "e5", "-50.00", "Food", day(3, 5));

        List<UserExpenseDTO> result = transactionsRepository.sumExpensesByUser(
                List.of(userA.getId()), day(3, 1), day(4, 1));

        assertEquals(1, result.size());
        assertEquals(userA.getId(), result.get(0).userId());
        assertEquals(0, new BigDecimal("30.50").compareTo(result.get(0).total()));
    }

    @Test
    void findAllTransactions_adminWithOwnTransactions_returnsOnlyOwnNeverOthers() {
        userA.setRole(RoleUser.ADMIN);
        userRepository.saveAndFlush(userA);
        saveTransaction(accountA1, "a1", "-10.00", "Food", day(3, 1));
        saveTransaction(accountB, "b1", "-20.00", "Food", day(3, 2));
        TransactionsFilterDTO filter = new TransactionsFilterDTO(null, null, null, null, null, null, null, null);

        Page<TransactionsResponseDTO> result =
                transactionsService.findAllTransactions(PageRequest.of(0, 10), filter, userA);

        assertEquals(1, result.getTotalElements());
        assertEquals("a1", result.getContent().get(0).pluggyTransactionsId());
    }

    @Test
    void findAllTransactions_accountIdOfOtherUser_returnsEmpty() {
        saveTransaction(accountB, "b1", "-20.00", "Food", day(3, 2));
        TransactionsFilterDTO filter = new TransactionsFilterDTO(accountB.getId(), null, null, null, null, null, null, null);

        Page<TransactionsResponseDTO> result =
                transactionsService.findAllTransactions(PageRequest.of(0, 10), filter, userA);

        assertTrue(result.isEmpty());
    }
}
