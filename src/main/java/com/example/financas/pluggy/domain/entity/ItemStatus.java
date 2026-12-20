package com.example.financas.pluggy.domain.entity;

/** Status do item (conexao bancaria). Os valores espelham os da Pluggy, mais {@code ERROR} (falha de sincronizacao). */
public enum ItemStatus {
    UPDATING, WAITING_USER_INPUT, WAITING_USER_ACTION, MERGING, UPDATED, LOGIN_ERROR, OUTDATED, ERROR;

    /** Converte o status devolvido pela Pluggy; valor desconhecido vira {@code OUTDATED} (exige nova sincronizacao). */
    public static ItemStatus fromPluggy(String value) {
        if (value == null) {
            return OUTDATED;
        }
        try {
            return valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return OUTDATED;
        }
    }
}
