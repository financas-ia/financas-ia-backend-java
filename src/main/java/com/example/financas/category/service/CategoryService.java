package com.example.financas.category.service;

import com.example.financas.category.domain.dto.CategoryFilterDTO;
import com.example.financas.category.domain.dto.CategoryResponseDTO;
import com.example.financas.category.domain.dto.CreateCategoryDTO;
import com.example.financas.category.domain.dto.UpdateCategoryDTO;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.spec.CategorySpec;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class CategoryService {

    private static final String NOT_FOUND = "Categoria nao encontrada.";
    private static final String NAME_CONFLICT = "Ja existe uma categoria ativa com esse nome.";

    private final CategoryRepository categoryRepository;
    private final TransactionsRepository transactionsRepository;

    public CategoryService(CategoryRepository categoryRepository, TransactionsRepository transactionsRepository) {
        this.categoryRepository = categoryRepository;
        this.transactionsRepository = transactionsRepository;
    }

    /** Padrao e proprias do usuario autenticado; so ativas por padrao. */
    @Transactional(readOnly = true)
    public Page<CategoryResponseDTO> findAll(Pageable pageable, CategoryFilterDTO filter, User user) {
        Boolean active = filter.active() == null ? Boolean.TRUE : filter.active();
        Specification<Category> spec = Specification
                .where(CategorySpec.visibleTo(user.getId()))
                .and(CategorySpec.hasActive(active))
                .and(CategorySpec.hasKind(filter.kind()));
        return categoryRepository.findAll(spec, pageable).map(CategoryResponseDTO::new);
    }

    @Transactional
    public CategoryResponseDTO create(CreateCategoryDTO dto, User user) {
        String name = dto.name().trim();
        if (name.isEmpty()) {
            throw new BadRequestException("O nome da categoria nao pode ser vazio.");
        }
        if (categoryRepository.existsActiveName(user.getId(), name, null)) {
            throw new ConflictException(NAME_CONFLICT);
        }
        Category category = new Category();
        category.setOwnerId(user.getId());
        category.setName(name);
        category.setIcon(dto.icon());
        category.setKind(dto.kind());
        category.setActive(true);
        return new CategoryResponseDTO(categoryRepository.saveAndFlush(category));
    }

    @Transactional
    public CategoryResponseDTO update(UUID id, UpdateCategoryDTO dto, User user) {
        Category category = findEditable(id, user);

        String name = dto.name() == null ? category.getName() : dto.name().trim();
        if (name.isEmpty()) {
            throw new BadRequestException("O nome da categoria nao pode ser vazio.");
        }
        boolean active = dto.active() == null ? category.isActive() : dto.active();
        if (active && categoryRepository.existsActiveName(user.getId(), name, category.getId())) {
            throw new ConflictException(NAME_CONFLICT);
        }
        category.setName(name);
        if (dto.icon() != null) {
            category.setIcon(dto.icon());
        }
        category.setActive(active);
        return new CategoryResponseDTO(categoryRepository.saveAndFlush(category));
    }

    /** Em uso por lancamentos: inativa (preserva o historico); sem uso: apaga. */
    @Transactional
    public CategoryResponseDTO delete(UUID id, User user) {
        Category category = findEditable(id, user);
        if (transactionsRepository.existsByCategoryId(category.getId())) {
            category.setActive(false);
            return new CategoryResponseDTO(categoryRepository.saveAndFlush(category));
        }
        categoryRepository.delete(category);
        categoryRepository.flush();
        return new CategoryResponseDTO(category);
    }

    private Category findEditable(UUID id, User user) {
        Category category = categoryRepository.findById(id).orElseThrow(() -> new NotFoundException(NOT_FOUND));
        if (category.getOwnerId() == null) {
            throw new ForbiddenException("Categorias padrao nao podem ser alteradas.");
        }
        if (!category.getOwnerId().equals(user.getId())) {
            throw new NotFoundException(NOT_FOUND);
        }
        return category;
    }
}
