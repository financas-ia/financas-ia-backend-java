package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.entity.TransactionType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Categorias que podem ser sugeridas: ativas, do usuario ou padrao (nunca de outro usuario), compativeis com o tipo
 * do lancamento (DEBIT aceita EXPENSE e BOTH; CREDIT aceita INCOME e BOTH; sem tipo, todas).
 */
@Component
public class CategoryCandidates {

    private final CategoryRepository categoryRepository;

    public CategoryCandidates(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    public List<Category> list(UUID userId, TransactionType type) {
        return categoryRepository.findActiveVisible(userId).stream()
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(userId))
                .filter(c -> compatible(c, type))
                .toList();
    }

    public static boolean compatible(Category category, TransactionType type) {
        if (type == null || category.getKind() == null || category.getKind() == CategoryKind.BOTH) {
            return true;
        }
        return type == TransactionType.DEBIT
                ? category.getKind() == CategoryKind.EXPENSE
                : category.getKind() == CategoryKind.INCOME;
    }
}
