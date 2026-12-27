package com.example.financas.investment.domain.enums;

public enum MaturityBucket {
    PAST_DUE("Vencimento já passou"),
    UP_TO_30_DAYS("Até 30 dias"),
    UP_TO_1_YEAR("De 31 dias a 1 ano"),
    OVER_1_YEAR("Mais de 1 ano"),
    NOT_INFORMED("Sem vencimento informado");

    private final String label;

    MaturityBucket(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
