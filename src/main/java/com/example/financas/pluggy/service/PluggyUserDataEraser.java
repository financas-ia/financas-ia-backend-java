package com.example.financas.pluggy.service;

import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.ForecastRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.lifecycle.UserDataEraser;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Purga dos dados financeiros do usuario, dentro da transacao do job (contexto de sistema). Ordem respeita as FKs:
 * transacoes, forecasts, budgets, contas, itens e, por ultimo, as categorias proprias (as transacoes ja se foram).
 * Idempotente: sem linhas, nao faz nada.
 */
@Component
public class PluggyUserDataEraser implements UserDataEraser {

    private final TransactionsRepository transactionsRepository;
    private final ForecastRepository forecastRepository;
    private final BudgetRepository budgetRepository;
    private final AccountRepository accountRepository;
    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;

    public PluggyUserDataEraser(TransactionsRepository transactionsRepository, ForecastRepository forecastRepository,
                                BudgetRepository budgetRepository, AccountRepository accountRepository,
                                ItemRepository itemRepository, CategoryRepository categoryRepository) {
        this.transactionsRepository = transactionsRepository;
        this.forecastRepository = forecastRepository;
        this.budgetRepository = budgetRepository;
        this.accountRepository = accountRepository;
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
    }

    @Override
    public void erase(UUID userId) {
        transactionsRepository.deleteAllByUserId(userId);
        forecastRepository.deleteAllByUserId(userId);
        budgetRepository.deleteAllByUserId(userId);
        accountRepository.deleteAllByUserId(userId);
        itemRepository.deleteAllByUserId(userId);
        categoryRepository.deleteAllByOwnerId(userId);
    }
}
