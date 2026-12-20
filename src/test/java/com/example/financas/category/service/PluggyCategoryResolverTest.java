package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.PluggyCategoryMap;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.PluggyCategoryMapRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PluggyCategoryResolverTest {

    @Mock
    private PluggyCategoryMapRepository mapRepository;
    @Mock
    private CategoryRepository categoryRepository;

    private PluggyCategoryResolverImpl resolver;
    private Category market;
    private Category others;

    @BeforeEach
    void setUp() {
        resolver = new PluggyCategoryResolverImpl(mapRepository, categoryRepository);
        market = category(UUID.randomUUID(), "Supermercado");
        others = category(Category.OTHERS_ID, "Outros");
    }

    private static Category category(UUID id, String name) {
        Category c = new Category();
        c.setId(id);
        c.setName(name);
        return c;
    }

    private PluggyCategoryMap entry(String name, Category category) {
        PluggyCategoryMap m = new PluggyCategoryMap();
        m.setPluggyCategory(name);
        m.setCategory(category);
        return m;
    }

    @Test
    void resolve_categoriaConhecida_devolveCategoriaPadraoIgnorandoCaixaEEspacos() {
        when(mapRepository.findAll()).thenReturn(List.of(entry("groceries", market)));

        assertThat(resolver.resolve("Groceries")).isSameAs(market);
        assertThat(resolver.resolve("  GROCERIES ")).isSameAs(market);
        verify(mapRepository, times(1)).findAll();
    }

    @Test
    void resolve_categoriaDesconhecida_devolveOutros() {
        when(mapRepository.findAll()).thenReturn(List.of(entry("groceries", market)));
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));

        assertThat(resolver.resolve("Algo Novo")).isSameAs(others);
    }

    @Test
    void resolve_nuloOuVazio_devolveOutrosSemLerOMapa() {
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));

        assertThat(resolver.resolve(null)).isSameAs(others);
        assertThat(resolver.resolve("")).isSameAs(others);
        assertThat(resolver.resolve("   ")).isSameAs(others);
        verify(mapRepository, never()).findAll();
        verify(categoryRepository, times(1)).findById(Category.OTHERS_ID);
    }

    @Test
    void resolve_seedAusente_falhaComMensagemClara() {
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolver.resolve(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Outros");
    }
}
