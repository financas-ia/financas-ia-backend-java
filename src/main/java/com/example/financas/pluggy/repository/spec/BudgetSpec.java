package com.example.financas.pluggy.repository.spec;

import com.example.financas.pluggy.domain.entity.Budget;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.UUID;

public class BudgetSpec {

    public static Specification<Budget> hasUserId (UUID userId) {
        return ((root, query, builder) -> {
            if (userId == null) return null;
            return builder.equal(root.get("user").get("id"), userId);
        });
    }

    public static Specification<Budget> hasMinMonthBudget(BigDecimal minMonthBudget) {
        return ((root, query, builder) -> {
            if (minMonthBudget == null) return null;
            return builder.greaterThanOrEqualTo(root.get("monthBudget"), minMonthBudget);
        });
    }

    public static Specification<Budget> hasMaxMonthBudget(BigDecimal maxMonthBudget) {
        return ((root, query, builder) -> {
            if (maxMonthBudget == null) return null;
            return builder.lessThanOrEqualTo(root.get("monthBudget"), maxMonthBudget);
        });
    }

    public static Specification<Budget> hasMinMonthForecast(BigDecimal minMonthForecast) {
        return ((root, query, builder) -> {
            if (minMonthForecast == null) return null;
            return builder.greaterThanOrEqualTo(root.get("monthForecast"), minMonthForecast);
        });
    }

    public static Specification<Budget> hasMaxMonthForecast(BigDecimal maxMonthForecast) {
        return ((root, query, builder) -> {
            if (maxMonthForecast == null) return null;
            return builder.lessThanOrEqualTo(root.get("monthForecast"), maxMonthForecast);
        });
    }

    public static Specification<Budget> hasMinMonthExpenses(BigDecimal minMonthExpenses) {
        return ((root, query, builder) -> {
            if (minMonthExpenses == null) return null;
            return builder.greaterThanOrEqualTo(root.get("monthExpenses"), minMonthExpenses);
        });
    }

    public static Specification<Budget> hasMaxMonthExpenses(BigDecimal maxMonthExpenses) {
        return ((root, query, builder) -> {
            if (maxMonthExpenses == null) return null;
            return builder.lessThanOrEqualTo(root.get("monthExpenses"), maxMonthExpenses);
        });
    }

    public static Specification<Budget> hasMounthYear(String monthYear) {
        return ((root, query, builder) ->  {
            if (monthYear == null || monthYear.isBlank()) return null;
            return builder.equal(root.get("monthYear"), monthYear);
        });
    }
}
