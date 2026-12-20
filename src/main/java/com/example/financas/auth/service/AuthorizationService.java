package com.example.financas.auth.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;

@Service
public class AuthorizationService implements UserDetailsService {

    private final UserRepository userRepository;

    private final Clock clock;

    public AuthorizationService (UserRepository userRepository, Clock clock) {
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // Sem usuario autenticado ainda (login e filtros JWT): a leitura roda em contexto de sistema (ADR-010).
        // Conta ativa tem prioridade. Sem ela, uma conta em carencia de exclusao (reativavel) e devolvida para o login
        // poder conferir a senha e reativar; os filtros JWT rejeitam usuario com deletedAt (token antigo vira 401).
        String email = IdentityNormalizer.normalizeEmail(username);
        Supplier<Optional<User>> lookup = () -> {
            Optional<User> active = userRepository.findByEmail(email);
            if (active.isPresent()) {
                return active;
            }
            return userRepository.findReactivableByEmail(email, Instant.now(clock)).stream().findFirst();
        };
        return SystemContext.run("auth:load-user", lookup)
                .orElseThrow(() -> new UsernameNotFoundException("Not found user"));
    }
}
