package com.example.financas.ia.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Atalho que o frontend oferece junto da resposta do chat; decidido pelo backend, nunca pelo modelo. */
public record ChatActionDTO(
        @Schema(description = "Tipo da ação; o frontend ignora os que não conhece") Type type,
        @Schema(description = "Transações em \"Outros\" disponíveis para revisão") long count) {

    public enum Type {
        REVIEW_UNCATEGORIZED
    }

    public static ChatActionDTO reviewUncategorized(long count) {
        return new ChatActionDTO(Type.REVIEW_UNCATEGORIZED, count);
    }
}
