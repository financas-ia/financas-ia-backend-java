package com.example.financas.pluggy.domain.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record UserExpenseDTO(
        UUID userId,
        BigDecimal total
) {
}
