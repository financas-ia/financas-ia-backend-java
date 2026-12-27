package com.example.financas.pluggy.repository.spec;

import com.example.financas.pluggy.domain.entity.Transactions;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public class TransactionSpec {

    public static Specification<Transactions> hasUserId(UUID userId) {
        return (root, query, builder) -> {
            if (userId == null) return null;
            return builder.equal(root.get("user").get("id"), userId);
        };
    }

    public static Specification<Transactions> notRemoved() {
        return (root, query, builder) -> builder.isNull(root.get("removedAt"));
    }

    public static Specification<Transactions> hasDescription(String description) {
        return ((root, query, builder) -> {
            if (description == null || description.isBlank()) return null;
            String pattern = "%" + description.trim().toLowerCase() + "%";
            return builder.like(builder.lower(root.get("description")), pattern);
        });
    }

    public static Specification<Transactions> hasPluggyTransactionalId(String transactionalId) {
        return ((root, query, builder) -> {
            if (transactionalId == null || transactionalId.isBlank()) return null;
            return builder.like(root.get("pluggyTransactionsId"), transactionalId);
        });
    }

    public static Specification<Transactions> hasAccountId(UUID accountId) {
        return ((root, query, builder) -> {
            if (accountId == null) return null;
            return builder.equal(root.get("account").get("id"), accountId);
        });
    }

    public static Specification<Transactions> hasType(String type) {
        return((root, query, builder) -> {
            if (type == null || type.isBlank()) return null;
            return builder.equal(root.get("type"), type);
        });
    }

    public static Specification<Transactions> hasCategory(String category) {
        return ((root, query, builder) -> {
            if (category == null || category.isBlank()) return null;
            return builder.equal(builder.lower(root.get("categoryRef").get("name")), category.trim().toLowerCase());
        });
    }

    public static Specification<Transactions> hasMinAmount(BigDecimal minAmount) {
        return ((root, query, builder) -> {
            if (minAmount == null) return null;
            return builder.greaterThanOrEqualTo(root.get("amount"), minAmount);
        });
    }

    public static Specification<Transactions> hasMaxAmount(BigDecimal maxAmount) {
        return((root, query, builder) -> {
            if (maxAmount == null) return null;
            return builder.lessThanOrEqualTo(root.get("amount"), maxAmount);
        });
    }

    public static Specification<Transactions> hasStartDate(OffsetDateTime startDate) {
        return ((root, query, builder) -> {
            if (startDate == null) return null;
            return builder.greaterThanOrEqualTo(root.get("date"), startDate);
        });
    }

    public static Specification<Transactions> hasEndDate(OffsetDateTime endDate) {
        return ((root, query, builder) -> {
            if (endDate == null) return null;
            return builder.lessThanOrEqualTo(root.get("date"), endDate);
        });
    }

    // ----- filtros da listagem unificada (GET /transactions) -----

    public static Specification<Transactions> descriptionContains(String search) {
        return (root, query, builder) -> {
            if (search == null || search.isBlank()) return null;
            String escaped = search.trim().toLowerCase()
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            return builder.like(builder.lower(root.get("description")), "%" + escaped + "%", '\\');
        };
    }

    public static Specification<Transactions> hasCategoryIdIn(java.util.Collection<UUID> categoryIds) {
        return (root, query, builder) -> {
            if (categoryIds == null || categoryIds.isEmpty()) return null;
            return root.get("categoryId").in(categoryIds);
        };
    }

    public static Specification<Transactions> hasSource(com.example.financas.pluggy.domain.entity.TransactionSource source) {
        return (root, query, builder) -> {
            if (source == null) return null;
            return builder.equal(root.get("source"), source);
        };
    }

    /** Faixa sobre o valor absoluto, limites inclusivos. */
    public static Specification<Transactions> hasAbsAmountAtLeast(BigDecimal min) {
        return (root, query, builder) -> {
            if (min == null) return null;
            return builder.greaterThanOrEqualTo(builder.abs(root.<BigDecimal>get("amount")), min);
        };
    }

    public static Specification<Transactions> hasAbsAmountAtMost(BigDecimal max) {
        return (root, query, builder) -> {
            if (max == null) return null;
            return builder.lessThanOrEqualTo(builder.abs(root.<BigDecimal>get("amount")), max);
        };
    }

    /** {@code date >= fromInclusive}. */
    public static Specification<Transactions> dateFrom(OffsetDateTime fromInclusive) {
        return hasStartDate(fromInclusive);
    }

    /** {@code date < toExclusive}. */
    public static Specification<Transactions> dateBefore(OffsetDateTime toExclusive) {
        return (root, query, builder) -> {
            if (toExclusive == null) return null;
            return builder.lessThan(root.get("date"), toExclusive);
        };
    }
}
