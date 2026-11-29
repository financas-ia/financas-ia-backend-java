package com.example.financas.pluggy.domain.dto;

import com.example.financas.user.domain.entity.User;

import java.math.BigDecimal;

public record CreateBudgetDTO(
        User user,
        BigDecimal amountMedia,
        BigDecimal expectedReturn
) {
}
