package com.example.financas.admin.service;

import com.example.financas.admin.domain.dto.AdminStatsDTO;
import com.example.financas.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Contagens agregadas do painel admin (#133). Roda no contexto do ADMIN autenticado (a policy de {@code users}
 * libera a leitura). Nao agrega nada de tabelas financeiras: ADMIN nao acessa dados financeiros.
 */
@Service
public class AdminStatsService {

    static final Duration ACTIVE_WINDOW = Duration.ofDays(30);

    private final UserRepository userRepository;
    private final Clock clock;

    public AdminStatsService(UserRepository userRepository, Clock clock) {
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdminStatsDTO getStats() {
        Instant since = Instant.now(this.clock).minus(ACTIVE_WINDOW);
        return new AdminStatsDTO(this.userRepository.countByDeletedAtIsNull(),
                this.userRepository.countByDeletedAtIsNullAndLastLoginAtGreaterThanEqual(since));
    }
}
