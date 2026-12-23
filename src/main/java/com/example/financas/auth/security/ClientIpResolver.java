package com.example.financas.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * IP do cliente usado pelo limitador. Atras de um CDN, {@code getRemoteAddr} devolve o IP da borda, compartilhado
 * por varios usuarios; {@code auth.rate-limit.client-ip-header} indica o cabecalho em que o CDN informa o IP real
 * (no Cloudflare, {@code CF-Connecting-IP}). Vazio (padrao): usa {@code getRemoteAddr}. So configure um cabecalho
 * que o proxy de entrada SEMPRE sobrescreve, senao o cliente escolhe o proprio IP.
 */
@Component
public class ClientIpResolver {

    private final String header;

    public ClientIpResolver(@Value("${auth.rate-limit.client-ip-header:}") String header) {
        this.header = header == null ? "" : header.trim();
    }

    public String resolve(HttpServletRequest request) {
        if (!header.isEmpty()) {
            String value = request.getHeader(header);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return request.getRemoteAddr();
    }
}
