package com.example.financas.category.service;

import com.example.financas.category.domain.dto.CategoryFilterDTO;
import com.example.financas.category.domain.dto.CategoryResponseDTO;
import com.example.financas.category.domain.dto.CreateCategoryDTO;
import com.example.financas.category.domain.dto.UpdateCategoryDTO;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private TransactionsRepository transactionsRepository;
    @InjectMocks
    private CategoryService service;

    private User user;

    @BeforeEach
    void setup() {
        user = new User();
        user.setId(UUID.randomUUID());
    }

    private Category category(UUID owner, String name) {
        Category c = new Category();
        c.setId(UUID.randomUUID());
        c.setOwnerId(owner);
        c.setName(name);
        c.setKind(CategoryKind.EXPENSE);
        c.setActive(true);
        return c;
    }

    @Test
    @SuppressWarnings("unchecked")
    void findAll_semFiltro_listaPadraoEProprias() {
        Category c = category(null, "Outros");
        when(categoryRepository.findAll(any(Specification.class), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(c)));

        var page = service.findAll(PageRequest.of(0, 20), new CategoryFilterDTO(null, null), user);

        assertThat(page.getContent()).singleElement().extracting(CategoryResponseDTO::defaultCategory).isEqualTo(true);
    }

    @Test
    void create_nomeNovo_salvaComDonoENomeAparado() {
        when(categoryRepository.existsActiveName(user.getId(), "Pets", null)).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(Category.class))).thenAnswer(i -> i.getArgument(0));

        CategoryResponseDTO out = service.create(new CreateCategoryDTO("  Pets ", "paw", CategoryKind.EXPENSE), user);

        assertThat(out.name()).isEqualTo("Pets");
        assertThat(out.active()).isTrue();
        assertThat(out.defaultCategory()).isFalse();
    }

    @Test
    void create_nomeRepetido_lancaConflict() {
        when(categoryRepository.existsActiveName(user.getId(), "pets", null)).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CreateCategoryDTO("pets", null, CategoryKind.EXPENSE), user))
                .isInstanceOf(ConflictException.class);
        verify(categoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void create_nomeSoEspacos_lancaBadRequest() {
        assertThatThrownBy(() -> service.create(new CreateCategoryDTO("   ", null, CategoryKind.EXPENSE), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void update_renomear_atualiza() {
        Category c = category(user.getId(), "Pets");
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(categoryRepository.existsActiveName(user.getId(), "Animais", c.getId())).thenReturn(false);
        when(categoryRepository.saveAndFlush(c)).thenReturn(c);

        assertThat(service.update(c.getId(), new UpdateCategoryDTO("Animais", null, null), user).name()).isEqualTo("Animais");
    }

    @Test
    void update_nomeDeOutraAtiva_lancaConflict() {
        Category c = category(user.getId(), "Pets");
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(categoryRepository.existsActiveName(user.getId(), "Casa", c.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.update(c.getId(), new UpdateCategoryDTO("Casa", null, null), user))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void update_categoriaPadrao_lancaForbidden() {
        Category c = category(null, "Outros");
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));

        assertThatThrownBy(() -> service.update(c.getId(), new UpdateCategoryDTO("X", null, null), user))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void update_categoriaDeOutroUsuario_lancaNotFound() {
        Category c = category(UUID.randomUUID(), "Pets");
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));

        assertThatThrownBy(() -> service.update(c.getId(), new UpdateCategoryDTO("X", null, null), user))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void delete_emUso_inativaSemApagar() {
        Category c = category(user.getId(), "Pets");
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(transactionsRepository.existsByCategoryId(c.getId())).thenReturn(true);
        when(categoryRepository.saveAndFlush(c)).thenReturn(c);

        CategoryResponseDTO out = service.delete(c.getId(), user);

        assertThat(out.active()).isFalse();
        verify(categoryRepository, never()).delete(any(Category.class));
    }

    @Test
    void delete_semUso_apagaDeFato() {
        Category c = category(user.getId(), "Pets");
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(transactionsRepository.existsByCategoryId(c.getId())).thenReturn(false);

        service.delete(c.getId(), user);

        verify(categoryRepository).delete(c);
    }

    @Test
    void delete_categoriaPadrao_lancaForbidden() {
        Category c = category(null, "Outros");
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));

        assertThatThrownBy(() -> service.delete(c.getId(), user)).isInstanceOf(ForbiddenException.class);
        verify(categoryRepository, never()).delete(any(Category.class));
    }

    @Test
    void delete_inexistente_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(categoryRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(id, user)).isInstanceOf(NotFoundException.class);
    }
}
