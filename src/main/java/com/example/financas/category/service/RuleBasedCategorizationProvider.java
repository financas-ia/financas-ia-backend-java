package com.example.financas.category.service;

import com.example.financas.pluggy.domain.entity.TransactionType;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Sugere a categoria aprendida (A1) para a descricao; ignora regra cuja categoria nao combina com o tipo. */
@Component
public class RuleBasedCategorizationProvider implements CategorizationProvider {

    private final CategoryRuleService ruleService;

    public RuleBasedCategorizationProvider(CategoryRuleService ruleService) {
        this.ruleService = ruleService;
    }

    @Override
    public Optional<CategorySuggestion> suggest(UUID userId, String description, TransactionType type) {
        return ruleService.find(userId, description)
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(userId))
                .filter(c -> CategoryCandidates.compatible(c, type))
                .map(c -> new CategorySuggestion(c.getId(), c.getName(), CategorySuggestion.Source.RULE));
    }
}
