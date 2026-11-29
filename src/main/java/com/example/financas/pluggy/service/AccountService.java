package com.example.financas.pluggy.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.pluggy.domain.dto.AccountResponseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final AuthService authService;

    public AccountService(AccountRepository accountRepository, AuthService authService) {
        this.accountRepository = accountRepository;
        this.authService = authService;
    }

    @Transactional(readOnly = true)
    public List<AccountResponseDTO> findById (UUID id, User user) {
        this.authService.validateUser(id, user);
        List<AccountEntity> accounts = this.accountRepository.findByUser(id);
        return accounts
                .stream()
                .map(AccountResponseDTO::new)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<AccountResponseDTO> findAllAccounts(Pageable pageable) {
        Page<AccountEntity> accounts = this.accountRepository.findAll(pageable);
        return accounts.map(AccountResponseDTO::new);
    }
}
