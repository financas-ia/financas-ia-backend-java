package com.example.financas.investment.domain.enums;

import java.util.Locale;

/** De onde vem o rendimento da renda fixa. */
public enum YieldType {
    FIXED_RATE("Prefixado"),
    CDI("Ligado ao CDI"),
    SELIC("Ligado à Selic"),
    INFLATION("Ligado à inflação"),
    NOT_INFORMED("Tipo de rendimento não informado");

    private final String label;

    YieldType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** O indice vale mais que a taxa fixa: IPCA + taxa e inflacao. Sem indice e com taxa fixa, prefixado. */
    public static YieldType of(String rateType, boolean hasFixedRate) {
        String type = rateType == null ? "" : rateType.toUpperCase(Locale.ROOT);
        if (type.contains("CDI") || type.equals("DI")) {
            return CDI;
        }
        if (type.contains("SELIC")) {
            return SELIC;
        }
        if (type.contains("IPCA") || type.contains("IGP") || type.contains("INPC")) {
            return INFLATION;
        }
        return type.startsWith("PRE") || type.isEmpty() && hasFixedRate ? FIXED_RATE : NOT_INFORMED;
    }
}
