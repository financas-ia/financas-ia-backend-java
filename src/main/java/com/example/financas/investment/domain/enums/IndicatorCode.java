package com.example.financas.investment.domain.enums;

/** Series do SGS (Banco Central) usadas como contexto. */
public enum IndicatorCode {
    SELIC_TARGET(432, "Selic meta (% ao ano)"),
    CDI_DAILY(12, "CDI (% ao dia)"),
    IPCA_MONTHLY(433, "IPCA (% no mês)");

    private final int series;
    private final String label;

    IndicatorCode(int series, String label) {
        this.series = series;
        this.label = label;
    }

    public int series() {
        return series;
    }

    public String label() {
        return label;
    }
}
