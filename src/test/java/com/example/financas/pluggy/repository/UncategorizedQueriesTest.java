package com.example.financas.pluggy.repository;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Consultas da revisao em lote de "Outros" e do desfazer. */
@DataJpaTest
@ActiveProfiles("test")
class UncategorizedQueriesTest {

    @Autowired
    private TransactionsRepository transactionsRepository;
    @Autowired
    private CategoryRuleRepository ruleRepository;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private UserRepository userRepository;

    private User owner;
    private User other;
    private AccountEntity account;
    private AccountEntity otherAccount;

    @BeforeEach
    void setUp() {
        owner = saveUser("a@test.com", "11111111111");
        other = saveUser("b@test.com", "22222222222");
        account = saveAccount(saveItem(owner));
        otherAccount = saveAccount(saveItem(other));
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

    private Transactions save(AccountEntity target, UUID categoryId, boolean overridden, TransactionSource source) {
        Transactions t = new Transactions();
        t.setPluggyTransactionsId(UUID.randomUUID().toString());
        t.setDescription("desc");
        t.setAmount(new BigDecimal("-10.00"));
        t.setDate(OffsetDateTime.parse("2026-12-01T10:00:00Z"));
        t.setMonthYear("12/2026");
        t.setType("DEBIT");
        t.setAccount(target);
        t.setCategoryId(categoryId);
        t.setCategoryOverridden(overridden);
        t.setSource(source);
        return transactionsRepository.saveAndFlush(t);
    }

    private Transactions reload(Transactions t) {
        return transactionsRepository.findById(t.getId()).orElseThrow();
    }

    @Test
    void findCategorizationSummaries_soDoUsuario() {
        Transactions mine = save(account, UUID.randomUUID(), true, TransactionSource.PLUGGY);
        Transactions foreign = save(otherAccount, Category.OTHERS_ID, false, TransactionSource.PLUGGY);

        List<CategorizationCandidateDTO> out = transactionsRepository.findCategorizationSummaries(owner.getId(),
                List.of(mine.getId(), foreign.getId()));

        assertThat(out).extracting(CategorizationCandidateDTO::id).containsExactly(mine.getId());
        assertThat(out.get(0).account()).isEqualTo("Conta");
    }

    @Test
    void manterEmOutros_saiDasCandidatasEODesfazerDevolve() {
        Transactions t = save(account, Category.OTHERS_ID, false, TransactionSource.PLUGGY);
        List<UUID> ids = List.of(t.getId());

        assertThat(transactionsRepository.applyCategoryToCandidates(owner.getId(), ids, Category.OTHERS_ID,
                Category.OTHERS_ID)).isEqualTo(1);
        assertThat(transactionsRepository.findCategorizationCandidates(owner.getId(), Category.OTHERS_ID,
                PageRequest.of(0, 10))).isEmpty();
        assertThat(transactionsRepository.applyCategoryToCandidates(owner.getId(), ids, Category.OTHERS_ID,
                Category.OTHERS_ID)).isZero();

        assertThat(transactionsRepository.revertToOthers(owner.getId(), ids, Category.OTHERS_ID, Category.OTHERS_ID))
                .isEqualTo(1);
        assertThat(transactionsRepository.findCategorizationCandidates(owner.getId(), Category.OTHERS_ID,
                PageRequest.of(0, 10))).extracting(CategorizationCandidateDTO::id).containsExactly(t.getId());
    }

    @Test
    void revertToOthers_soOImportadoEscolhidoNaCategoriaDoDono() {
        UUID chosen = UUID.randomUUID();
        Transactions ok = save(account, chosen, true, TransactionSource.PLUGGY);
        Transactions changed = save(account, UUID.randomUUID(), true, TransactionSource.PLUGGY);
        Transactions notChosen = save(account, chosen, false, TransactionSource.PLUGGY);
        Transactions manual = save(account, chosen, true, TransactionSource.MANUAL);
        Transactions foreign = save(otherAccount, chosen, true, TransactionSource.PLUGGY);

        int reverted = transactionsRepository.revertToOthers(owner.getId(),
                List.of(ok.getId(), changed.getId(), notChosen.getId(), manual.getId(), foreign.getId()), chosen,
                Category.OTHERS_ID);

        assertThat(reverted).isEqualTo(1);
        assertThat(reload(ok).getCategoryId()).isEqualTo(Category.OTHERS_ID);
        assertThat(reload(ok).isCategoryOverridden()).isFalse();
        assertThat(reload(foreign).getCategoryId()).isEqualTo(chosen);
        assertThat(reload(manual).getCategoryId()).isEqualTo(chosen);
    }

    @Test
    void findByUserIdAndDescriptionKeyIn_soRegrasDoUsuario() {
        saveRule(owner, "netflix");
        saveRule(owner, "spotify");
        saveRule(other, "netflix");

        List<CategoryRule> out = ruleRepository.findByUserIdAndDescriptionKeyIn(owner.getId(),
                List.of("netflix", "outra"));

        assertThat(out).singleElement().satisfies(r -> assertThat(r.getUserId()).isEqualTo(owner.getId()));
    }

    private void saveRule(User user, String key) {
        CategoryRule rule = new CategoryRule();
        rule.setUserId(user.getId());
        rule.setDescriptionKey(key);
        rule.setCategoryId(UUID.randomUUID());
        rule.setCreatedAt(Instant.parse("2026-12-01T00:00:00Z"));
        rule.setUpdatedAt(Instant.parse("2026-12-01T00:00:00Z"));
        ruleRepository.saveAndFlush(rule);
    }
}
