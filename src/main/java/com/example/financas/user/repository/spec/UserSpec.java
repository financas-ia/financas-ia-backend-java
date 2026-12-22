package com.example.financas.user.repository.spec;

import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

public class UserSpec {

    /** Usuarios com exclusao pedida (em carencia ou anonimizados) nao aparecem nas listagens. */
    public static Specification<User> notDeleted() {
        return (root, query, builder) -> builder.isNull(root.get("deletedAt"));
    }

    public static Specification<User> hasUserId (UUID userId) {
        return((root, query, builder) -> {
            if (userId == null) return null;
            return builder.equal(root.get("id"), userId);
        });
    }

    public static Specification<User> hasEmail(String email) {
        return ((root, query, builder) -> {
            if (email == null || email.isBlank()) return null;
            return containsIgnoreCase(builder, root.get("email"), IdentityNormalizer.normalizeEmail(email));
        });
    }

    public static Specification<User> hasCpf(String cpf) {
        return ((root, query, builder) -> {
            if (cpf == null || cpf.isBlank()) return null;
            return builder.equal(root.get("cpf"), IdentityNormalizer.normalizeCpf(cpf));
        });
    }

    public static Specification<User> hasName(String name) {
        return ((root, query, builder) -> {
            if (name == null || name.isBlank()) return null;
            return containsIgnoreCase(builder, root.get("name"), name.trim().toLowerCase(Locale.ROOT));
        });
    }

    /** Busca por substring; {@code %}, {@code _} e a barra do termo sao literais. {@code term} ja vem em minusculas. */
    private static Predicate containsIgnoreCase(CriteriaBuilder builder, Expression<String> field, String term) {
        String escaped = term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return builder.like(builder.lower(field), "%" + escaped + "%", '\\');
    }

    public static Specification<User> hasMinDateOfBirth(LocalDate minDate) {
        return ((root, query, builder) -> {
            if (minDate == null) return null;
            return (builder.greaterThanOrEqualTo(root.get("dateOfBirth"), minDate));
        });
    }

    public static Specification<User> hasMaxDateOfBirth(LocalDate maxDate) {
        return ((root, query, builder) -> {
            if (maxDate == null) return null;
            return (builder.lessThanOrEqualTo(root.get("dateOfBirth"), maxDate));
        });
    }

    public static Specification<User> hasRole(RoleUser role) {
        return ((root, query, builder) -> {
            if (role == null) return null;
            return (builder.equal(root.get("role"), role));
        });
    }
}
