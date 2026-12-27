package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.dto.AccountResponseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @InjectMocks
    private AccountService accountService;

    private final Pageable pageable = PageRequest.of(0, 10);
    private final Pageable safePageable = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"));

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    private User userWithId(UUID id, RoleUser role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return user;
    }

    @Test
    void findMyAccounts_owner_returnsOwnAccounts() {
        UUID userId = UUID.randomUUID();
        User user = userWithId(userId, RoleUser.USER);

        AccountEntity accountEntity = new AccountEntity();
        accountEntity.setId(UUID.randomUUID());
        accountEntity.setPluggyAccountId("pluggy123");
        accountEntity.setType("Corrente");
        accountEntity.setSubtype("Pessoal");
        accountEntity.setNumber("12345-6");
        accountEntity.setBalance(new BigDecimal("1000.00"));
        accountEntity.setCurrencyCode("BRL");
        accountEntity.setName("Conta Principal");
        Item item = new Item();
        item.setInstitutionName("Banco Exemplo");
        item.setInstitutionImageUrl("http://img/banco.png");
        item.setId(UUID.randomUUID());
        item.setPluggyItemId("pluggy-item-123");
        accountEntity.setItem(item);

        when(accountRepository.findByUser(userId, safePageable))
                .thenReturn(new PageImpl<>(List.of(accountEntity), pageable, 1));

        Page<AccountResponseDTO> result = accountService.findMyAccounts(user, pageable);

        verify(accountRepository, times(1)).findByUser(userId, safePageable);
        assertEquals(1, result.getTotalElements());
        assertEquals("12345-6", result.getContent().get(0).number());
        assertEquals("Banco Exemplo", result.getContent().get(0).institutionName());
        assertEquals("http://img/banco.png", result.getContent().get(0).institutionImageUrl());
        assertEquals(item.getId(), result.getContent().get(0).itemId());
        assertTrue(result.getContent().get(0).active());
    }

    @Test
    void findMyAccounts_inactiveAccount_isListedAsInactive() {
        UUID userId = UUID.randomUUID();
        User user = userWithId(userId, RoleUser.USER);
        Item item = new Item();
        item.setId(UUID.randomUUID());
        AccountEntity accountEntity = new AccountEntity();
        accountEntity.setId(UUID.randomUUID());
        accountEntity.setItem(item);
        accountEntity.setActive(false);

        when(accountRepository.findByUser(userId, safePageable))
                .thenReturn(new PageImpl<>(List.of(accountEntity), pageable, 1));

        Page<AccountResponseDTO> result = accountService.findMyAccounts(user, pageable);

        assertEquals(1, result.getTotalElements());
        assertEquals(accountEntity.getId(), result.getContent().get(0).id());
        assertEquals(item.getId(), result.getContent().get(0).itemId());
        assertFalse(result.getContent().get(0).active());
    }

    @Test
    void findMyAccounts_admin_queriesOnlyOwnId() {
        UUID adminId = UUID.randomUUID();
        User admin = userWithId(adminId, RoleUser.ADMIN);
        when(accountRepository.findByUser(adminId, safePageable)).thenReturn(Page.empty(pageable));

        Page<AccountResponseDTO> result = accountService.findMyAccounts(admin, pageable);

        assertTrue(result.isEmpty());
        verify(accountRepository).findByUser(adminId, safePageable);
        verify(accountRepository, never()).findAll(any(Pageable.class));
    }

    @ParameterizedTest
    @CsvSource({"created_at,createdAt", "createdAt,createdAt", "updated_at,updatedAt", "updatedAt,updatedAt",
            "balance,balance"})
    void findMyAccounts_allowedSort_mapsToEntityProperty(String requested, String property) {
        User user = userWithId(UUID.randomUUID(), RoleUser.USER);
        Pageable expected = PageRequest.of(1, 5,
                Sort.by(Sort.Direction.ASC, property).and(Sort.by(Sort.Direction.DESC, "id")));
        when(accountRepository.findByUser(user.getId(), expected)).thenReturn(Page.empty(expected));

        accountService.findMyAccounts(user, PageRequest.of(1, 5, Sort.by(Sort.Direction.ASC, requested)));

        verify(accountRepository).findByUser(user.getId(), expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "item", "item.user.password", "pluggyAccountId", "active"})
    void findMyAccounts_unknownSort_throwsBadRequest(String requested) {
        User user = userWithId(UUID.randomUUID(), RoleUser.USER);
        Pageable invalid = PageRequest.of(0, 10, Sort.by(requested));

        assertThrows(BadRequestException.class, () -> accountService.findMyAccounts(user, invalid));

        verifyNoInteractions(accountRepository);
    }
}
