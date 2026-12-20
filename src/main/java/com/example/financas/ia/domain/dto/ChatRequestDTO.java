package com.example.financas.ia.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Mensagem do usuario. Nao ha conversationId: a conversa e sempre derivada do usuario autenticado. */
public record ChatRequestDTO(
        @NotBlank(message = "A mensagem é obrigatória")
        @Size(max = 1000, message = "A mensagem excede o tamanho máximo permitido")
        String message) {
}
