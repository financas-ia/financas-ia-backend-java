package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@ActiveProfiles("test")
class AccountRepositoryTest {

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    private User userA;
    private User userB;
    private User userC;

    @BeforeEach
    void setUp() {
        userA = saveUser("a@test.com", "11111111111");
        userB = saveUser("b@test.com", "22222222222");
        userC = saveUser("c@test.com", "33333333333");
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

    private AccountEntity saveAccount(Item item, String name) {
        AccountEntity account = new AccountEntity();
        account.setPluggyAccountId(UUID.randomUUID().toString());
        account.setType("BANK");
        account.setSubtype("CHECKING_ACCOUNT");
        account.setNumber("123");
        account.setBalance(BigDecimal.TEN);
        account.setCurrencyCode("BRL");
        account.setName(name);
        account.setItem(item);
        AccountEntity saved = accountRepository.saveAndFlush(account);
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return saved;
    }

    @Test
    void findByUser_twoUsersWithAccounts_returnsOnlyOwnInDescendingOrder() {
        Item itemA = saveItem(userA);
        Item itemB = saveItem(userB);
        saveAccount(itemA, "A1");
        saveAccount(itemB, "B1");
        saveAccount(itemA, "A2");
        saveAccount(itemB, "B2");
        saveAccount(itemA, "A3");

        Page<AccountEntity> result = accountRepository.findByUser(
                userA.getId(), PageRequest.of(0, 10, Sort.by("createdAt").descending()));

        assertEquals(3, result.getTotalElements());
        List<String> names = result.getContent().stream().map(AccountEntity::getName).toList();
        assertEquals(List.of("A3", "A2", "A1"), names);
    }

    @Test
    void findByUser_pageSmallerThanTotal_keepsTotalElements() {
        Item itemA = saveItem(userA);
        saveAccount(itemA, "A1");
        saveAccount(itemA, "A2");
        saveAccount(itemA, "A3");
        saveAccount(saveItem(userB), "B1");

        Page<AccountEntity> result = accountRepository.findByUser(
                userA.getId(), PageRequest.of(0, 2, Sort.by("createdAt").descending()));

        assertEquals(3, result.getTotalElements());
        assertEquals(2, result.getContent().size());
    }

    @Test
    void findByUser_accountsOfDifferentItems_loadsItemInSameQuery() {
        saveAccount(saveItem(userA), "A1");
        saveAccount(saveItem(userA), "A2");
        entityManager.clear();

        Page<AccountEntity> result = accountRepository.findByUser(
                userA.getId(), PageRequest.of(0, 10, Sort.by("createdAt").descending()));

        assertEquals(2, result.getContent().size());
        assertTrue(result.getContent().stream().allMatch(account -> Hibernate.isInitialized(account.getItem())));
    }

    @Test
    void findByUser_userWithoutAccounts_returnsEmptyPage() {
        saveAccount(saveItem(userA), "A1");

        Page<AccountEntity> result = accountRepository.findByUser(
                userC.getId(), PageRequest.of(0, 10, Sort.by("createdAt").descending()));

        assertTrue(result.isEmpty());
        assertEquals(0, result.getTotalElements());
    }
}
