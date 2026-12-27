package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.enums.AllocationStatus;
import com.example.financas.investment.domain.enums.AssetClass;

import java.math.BigDecimal;

/** Parte atual da classe na carteira e a faixa do perfil, em percentual. */
public record ClassAllocation(AssetClass assetClass, BigDecimal currentPercent, BigDecimal minPercent,
                              BigDecimal maxPercent, AllocationStatus status) {
}
