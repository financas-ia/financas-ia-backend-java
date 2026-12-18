package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.dto.AccountResponseDTO;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public Page<AccountResponseDTO> findMyAccounts(User user, Pageable pageable) {
        return this.accountRepository.findByUser(user.getId(), pageable)
                .map(AccountResponseDTO::new);
    }
}
