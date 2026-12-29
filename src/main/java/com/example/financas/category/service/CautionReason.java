package com.example.financas.category.service;

/** Por que uma descricao pede cuidado: pode representar gastos diferentes ou nao dizer nada. */
public enum CautionReason {
    VAGUE,
    TRANSFER,
    MARKETPLACE,
    /** O usuario divergiu da regra da descricao; vem da regra, nao do classificador. */
    CONFLICT
}
