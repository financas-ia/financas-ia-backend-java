package com.example.financas.investment.domain.enums;

/** Em ordem crescente de risco: a comparacao por {@code ordinal} decide se um ativo e compativel com o perfil. */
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
