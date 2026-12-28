package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.enums.AssetClass;

import java.math.BigDecimal;
import java.util.List;

/** {@code difference} e so a conta simulado menos atual; nao e uma orientacao de movimentacao. */
public record SimulationDTO(BigDecimal currentTotal, BigDecimal simulatedTotal, List<ClassSimulation> classes, String disclaimer) {

    public record ClassSimulation(AssetClass assetClass, String label, BigDecimal currentAmount, BigDecimal currentPercent,
                                  BigDecimal simulatedAmount, BigDecimal simulatedPercent, BigDecimal difference) {
    }
}
