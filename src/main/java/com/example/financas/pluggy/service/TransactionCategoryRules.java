package com.example.financas.pluggy.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;

import java.math.BigDecimal;
import java.util.UUID;

/** Regras de categoria de um lancamento, comuns a correcao individual e a aplicacao em lote. */
public final class TransactionCategoryRules {

    private TransactionCategoryRules() {
    }

    /** Padrao ou propria e ativa; categoria de outro usuario e tratada como inexistente (404). */
    public static Category resolveCategory(CategoryRepository categoryRepository, UUID categoryId, UUID userId) {
        Category category = categoryRepository.findById(categoryId)
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Categoria nao encontrada."));
        if (!category.isActive()) {
            throw new BadRequestException("A categoria esta inativa.");
        }
        return category;
    }

    public static void validateKind(Category category, TransactionType type) {
        if (!compatible(category.getKind(), type)) {
            throw new BadRequestException("A categoria nao e compativel com o tipo do lancamento.");
        }
    }

    static boolean compatible(CategoryKind kind, TransactionType type) {
        CategoryKind required = type == TransactionType.CREDIT ? CategoryKind.INCOME : CategoryKind.EXPENSE;
        return kind == CategoryKind.BOTH || kind == required;
    }

    public static TransactionType typeOf(Transactions t) {
        return typeOf(t.getAmount(), t.getType());
    }

    static TransactionType typeOf(BigDecimal amount, String type) {
        return amount.signum() < 0 || "DEBIT".equals(type) ? TransactionType.DEBIT : TransactionType.CREDIT;
    }
}
