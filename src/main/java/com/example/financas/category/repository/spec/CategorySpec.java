package com.example.financas.category.repository.spec;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import org.springframework.data.jpa.domain.Specification;

import java.util.UUID;

public class CategorySpec {

    /** Padrao do sistema (sem dono) ou do proprio usuario. */
    public static Specification<Category> visibleTo(UUID userId) {
        return (root, query, cb) -> cb.or(cb.isNull(root.get("ownerId")), cb.equal(root.get("ownerId"), userId));
    }

    public static Specification<Category> hasActive(Boolean active) {
        return (root, query, cb) -> active == null ? null : cb.equal(root.get("active"), active);
    }

    /** Filtrar por INCOME ou EXPENSE inclui as categorias BOTH, que servem aos dois tipos. */
    public static Specification<Category> hasKind(CategoryKind kind) {
        return (root, query, cb) -> {
            if (kind == null) return null;
            if (kind == CategoryKind.BOTH) return cb.equal(root.get("kind"), CategoryKind.BOTH);
            return cb.or(cb.equal(root.get("kind"), kind), cb.equal(root.get("kind"), CategoryKind.BOTH));
        };
    }
}
