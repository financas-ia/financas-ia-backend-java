package com.example.financas.config.jwt;

import java.util.UUID;

/**
 * Identidade de um access/pre-auth token valido: o subject e o e-mail e a claim {@code uid} e o id do usuario.
 * O e-mail sozinho nao basta: a conta excluida pode ter o e-mail reaproveitado por outra pessoa, e o token antigo nao pode
 * autenticar como a conta nova. {@code userId} e nulo quando o token nao traz a claim (os filtros rejeitam).
 */
public record TokenIdentity(String email, UUID userId) {

    static UUID parseUserId(String claim) {
        if (claim == null) {
            return null;
        }
        try {
            return UUID.fromString(claim);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public boolean matches(UUID id) {
        return userId != null && userId.equals(id);
    }
}
