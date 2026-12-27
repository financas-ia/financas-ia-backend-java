package com.example.financas.investment.domain.enums;

/** Classe usada na analise da carteira. {@code OTHER}: fundos multimercado, previdencia, COE e o que nao foi reconhecido. */
public enum AssetClass {
    FIXED_INCOME("Renda fixa"),
    EQUITIES("Ações e ETFs"),
    REAL_ESTATE_FUNDS("Fundos imobiliários (FIIs)"),
    OTHER("Outros");

    private final String label;

    AssetClass(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
