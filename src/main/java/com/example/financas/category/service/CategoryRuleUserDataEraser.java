package com.example.financas.category.service;

import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.shared.lifecycle.UserDataEraser;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Purga as regras de categorizacao do usuario. A FK para category tem ON DELETE CASCADE, entao a ordem em relacao ao
 * eraser de categorias nao importa; idempotente.
 */
@Component
public class CategoryRuleUserDataEraser implements UserDataEraser {

    private final CategoryRuleRepository ruleRepository;

    public CategoryRuleUserDataEraser(CategoryRuleRepository ruleRepository) {
        this.ruleRepository = ruleRepository;
    }

    @Override
    public void erase(UUID userId) {
        ruleRepository.deleteAllByUserId(userId);
    }
}
