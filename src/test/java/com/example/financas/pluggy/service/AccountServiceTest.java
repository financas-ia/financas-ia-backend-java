package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.dto.AccountResponseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @InjectMocks
    private AccountService accountService;

    private final Pageable pageable = PageRequest.of(0, 10);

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

        when(accountRepository.findByUser(userId, pageable))
                .thenReturn(new PageImpl<>(List.of(accountEntity), pageable, 1));

        Page<AccountResponseDTO> result = accountService.findMyAccounts(user, pageable);

        verify(accountRepository, times(1)).findByUser(userId, pageable);
        assertEquals(1, result.getTotalElements());
        assertEquals("12345-6", result.getContent().get(0).number());
    }

    @Test
    void findMyAccounts_admin_queriesOnlyOwnId() {
        UUID adminId = UUID.randomUUID();
        User admin = userWithId(adminId, RoleUser.ADMIN);
        when(accountRepository.findByUser(adminId, pageable)).thenReturn(Page.empty(pageable));

        Page<AccountResponseDTO> result = accountService.findMyAccounts(admin, pageable);

        assertTrue(result.isEmpty());
        verify(accountRepository).findByUser(adminId, pageable);
        verify(accountRepository, never()).findAll(any(Pageable.class));
    }
}
