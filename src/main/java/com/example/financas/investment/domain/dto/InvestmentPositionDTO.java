package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.entity.InvestmentPosition;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** {@code amountProfit} nulo significa "nao informado pela instituicao", nunca zero. */
public record InvestmentPositionDTO(UUID id, String type, String subtype, String code, String name, String issuer,
                                    BigDecimal balance, BigDecimal amountOriginal, BigDecimal amountProfit,
                                    BigDecimal quantity, BigDecimal unitValue, BigDecimal rate, String rateType,
                                    BigDecimal fixedAnnualRate, LocalDate dueDate, LocalDate referenceDate,
                                    Instant updatedAt) {

    public InvestmentPositionDTO(InvestmentPosition p) {
        this(p.getId(), p.getType(), p.getSubtype(), p.getCode(), p.getName(), p.getIssuer(), p.getBalance(),
                p.getAmountOriginal(), p.getAmountProfit(), p.getQuantity(), p.getUnitValue(), p.getRate(), p.getRateType(),
                p.getFixedAnnualRate(), p.getDueDate(), p.getReferenceDate(), p.getSyncedAt());
    }
}
