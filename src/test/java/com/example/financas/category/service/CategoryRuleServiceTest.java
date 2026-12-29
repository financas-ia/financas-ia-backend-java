package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.shared.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryRuleServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private CategoryRuleRepository ruleRepository;
    private CategoryRepository categoryRepository;
    private CategoryRuleService service;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        ruleRepository = mock(CategoryRuleRepository.class);
        categoryRepository = mock(CategoryRepository.class);
        service = new CategoryRuleService(ruleRepository, categoryRepository,
                new DescriptionClassifier(java.util.List.of("mercado livre")), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private Category category(UUID owner, boolean active) {
        Category c = new Category();
        c.setId(UUID.randomUUID());
        c.setOwnerId(owner);
        c.setActive(active);
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        return c;
    }

    private void rule(String key, Category c) {
        CategoryRule r = new CategoryRule();
        r.setUserId(userId);
        r.setDescriptionKey(key);
        r.setCategoryId(c.getId());
        when(ruleRepository.findByUserIdAndDescriptionKey(userId, key)).thenReturn(Optional.of(r));
    }

    @Test
    void learn_categoriaPadrao_fazUpsertComChaveNormalizada() {
        Category c = category(null, true);

        service.learn(userId, "UBER *TRIP 1234", c.getId());

        verify(ruleRepository).upsert(any(UUID.class), org.mockito.ArgumentMatchers.eq(userId),
                org.mockito.ArgumentMatchers.eq("uber trip"), org.mockito.ArgumentMatchers.eq(c.getId()),
                org.mockito.ArgumentMatchers.eq(NOW));
    }

    @Test
    void learn_categoriaDoUsuario_aprende() {
        Category c = category(userId, true);

        service.learn(userId, "padaria", c.getId());

        verify(ruleRepository).upsert(any(), any(), anyString(), any(), any());
    }

    @Test
    void learn_categoriaDeOutroUsuario_lancaNotFoundENaoAprende() {
        Category c = category(UUID.randomUUID(), true);

        assertThatThrownBy(() -> service.learn(userId, "padaria", c.getId())).isInstanceOf(NotFoundException.class);
        verify(ruleRepository, never()).upsert(any(), any(), any(), any(), any());
    }

    @Test
    void learn_categoriaInexistente_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(categoryRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.learn(userId, "padaria", id)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void learn_descricaoVaziaAposNormalizar_naoAprende() {
        Category c = category(null, true);

        service.learn(userId, "1234 5678", c.getId());

        verify(ruleRepository, never()).upsert(any(), any(), any(), any(), any());
    }

    @Test
    void find_regraExistente_devolveCategoria() {
        Category c = category(null, true);
        rule("uber trip", c);

        assertThat(service.find(userId, "uber trip 9876")).contains(c);
    }

    @Test
    void find_semRegra_devolveVazio() {
        when(ruleRepository.findByUserIdAndDescriptionKey(userId, "x")).thenReturn(Optional.empty());

        assertThat(service.find(userId, "x")).isEmpty();
    }

    @Test
    void find_descricaoVazia_devolveVazioSemConsultar() {
        assertThat(service.find(userId, "123456")).isEmpty();
        verify(ruleRepository, never()).findByUserIdAndDescriptionKey(any(), any());
    }

    @Test
    void find_categoriaInativa_devolveVazio() {
        Category c = category(userId, false);
        rule("padaria", c);

        assertThat(service.find(userId, "padaria")).isEmpty();
    }

    @Test
    void learn_descricaoVaga_naoAprende() {
        Category c = category(null, true);

        for (String description : new String[]{"PIX enviado", "Pagamento", "Boleto", "Sem descri\u00e7\u00e3o"}) {
            service.learn(userId, description, c.getId());
        }

        verify(ruleRepository, never()).upsert(any(), any(), any(), any(), any());
    }

    @Test
    void learn_categoriaOutros_naoAprende() {
        Category others = category(null, true);
        others.setId(Category.OTHERS_ID);
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));

        service.learn(userId, "netflix.com", Category.OTHERS_ID);

        verify(ruleRepository, never()).upsert(any(), any(), any(), any(), any());
    }

    @Test
    void find_regraAntigaComOutros_devolveVazio() {
        Category others = category(null, true);
        others.setId(Category.OTHERS_ID);
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));
        rule("padaria", others);

        assertThat(service.find(userId, "padaria")).isEmpty();
    }

    @Test
    void find_regraAntigaDeDescricaoVaga_devolveVazioSemConsultar() {
        rule("pagamento", category(null, true));

        assertThat(service.find(userId, "Pagamento")).isEmpty();
        verify(ruleRepository, never()).findByUserIdAndDescriptionKey(any(), any());
    }
}
