package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.pluggy.domain.entity.TransactionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RuleBasedCategorizationProviderTest {

    @Mock
    private CategoryRuleService ruleService;
    @InjectMocks
    private RuleBasedCategorizationProvider provider;

    private final UUID userId = UUID.randomUUID();

    private Category category(UUID owner, CategoryKind kind) {
        Category c = new Category();
        c.setId(UUID.randomUUID());
        c.setOwnerId(owner);
        c.setName("Mercado");
        c.setKind(kind);
        c.setActive(true);
        return c;
    }

    @Test
    void suggest_comRegra_retornaRule() {
        Category c = category(userId, CategoryKind.EXPENSE);
        when(ruleService.find(userId, "padaria")).thenReturn(Optional.of(c));

        Optional<CategorySuggestion> result = provider.suggest(userId, "padaria", TransactionType.DEBIT);

        assertThat(result).hasValueSatisfying(s -> {
            assertThat(s.categoryId()).isEqualTo(c.getId());
            assertThat(s.source()).isEqualTo(CategorySuggestion.Source.RULE);
        });
    }

    @Test
    void suggest_semRegra_vazio() {
        when(ruleService.find(userId, "x")).thenReturn(Optional.empty());
        assertThat(provider.suggest(userId, "x", null)).isEmpty();
    }

    @Test
    void suggest_regraDeTipoIncompativel_vazio() {
        when(ruleService.find(userId, "salario")).thenReturn(Optional.of(category(null, CategoryKind.INCOME)));
        assertThat(provider.suggest(userId, "salario", TransactionType.DEBIT)).isEmpty();
    }

    @Test
    void suggest_categoriaDeOutroUsuario_vazio() {
        when(ruleService.find(userId, "x")).thenReturn(Optional.of(category(UUID.randomUUID(), CategoryKind.BOTH)));
        assertThat(provider.suggest(userId, "x", null)).isEmpty();
    }
}
