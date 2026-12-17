package com.example.financas.config.security;

import jakarta.servlet.http.HttpServletRequest;

final class BearerTokenExtractor {

    private static final String PREFIX = "Bearer ";

    private BearerTokenExtractor() {
    }

    /** Devolve o que vem depois do prefixo "Bearer " ou null se o header for ausente/vazio. */
    static String extract(HttpServletRequest request) {
        var authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith(PREFIX)) {
            return null;
        }
        var token = authHeader.substring(PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
