package com.example.financas.config.db;

import com.example.financas.user.domain.entity.User;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Contexto de banco da thread atual (ADR-010). Decide o que o {@link RlsJpaTransactionManager} grava
 * no inicio de cada transacao: primeiro o override explicito ({@link SystemContext} ou
 * {@link UserContext}), depois o {@code SecurityContext}; sem nenhum dos dois, nada e definido
 * (o banco devolve zero linhas quando o RLS estiver ligado).
 */
public final class DbContext {

    private static final String ROLE_ADMIN = "ROLE_ADMIN";

    /**
     * Contexto resolvido para uma transacao.
     *
     * @param userId dono dos dados; {@code null} no contexto de sistema
     * @param admin  {@code true} so quando a Authentication tem {@code ROLE_ADMIN}
     * @param system {@code true} para {@code SET LOCAL ROLE financas_system}
     * @param reason motivo do contexto de sistema (auditoria); {@code null} nos demais
     */
    public record Resolved(UUID userId, boolean admin, boolean system, String reason) {
    }

    private static final ThreadLocal<Resolved> OVERRIDE = new ThreadLocal<>();

    private DbContext() {
    }

    static <T> T with(Resolved override, Supplier<T> action) {
        Resolved previous = OVERRIDE.get();
        OVERRIDE.set(override);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                OVERRIDE.remove();
            } else {
                OVERRIDE.set(previous);
            }
        }
    }

    /** Contexto a aplicar numa transacao que comeca agora; vazio quando nao ha contexto algum. */
    public static Optional<Resolved> resolve() {
        Resolved override = OVERRIDE.get();
        if (override != null) {
            return Optional.of(override);
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                || !(auth.getPrincipal() instanceof User user) || user.getId() == null) {
            return Optional.empty();
        }
        // A flag de ADMIN vem das authorities da Authentication, nunca de user.getRole():
        // o principal do pre-auth token e um User ADMIN que carrega so ROLE_PRE_AUTH.
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> ROLE_ADMIN.equals(a.getAuthority()));
        return Optional.of(new Resolved(user.getId(), admin, false, null));
    }
}
