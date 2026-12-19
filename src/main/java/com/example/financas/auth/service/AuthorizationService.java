package com.example.financas.auth.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.user.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class AuthorizationService implements UserDetailsService {

    private final UserRepository userRepository;

    public AuthorizationService (UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        // Sem usuario autenticado ainda (login e filtros JWT): a leitura roda em contexto de sistema (ADR-010).
        return SystemContext.run("auth:load-user", () -> userRepository.findByEmail(IdentityNormalizer.normalizeEmail(username)))
                .orElseThrow(() -> new UsernameNotFoundException("Not found user"));
    }
}
