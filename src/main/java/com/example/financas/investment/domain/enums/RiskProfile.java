package com.example.financas.investment.domain.enums;

/** Resultado do questionario, em ordem crescente de risco. Informativo: nao gera indicacao de investimento. */
public enum RiskProfile {
    CONSERVATIVE("Conservador"),
    MODERATE("Moderado"),
    AGGRESSIVE("Arrojado");

    private final String label;

    RiskProfile(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
