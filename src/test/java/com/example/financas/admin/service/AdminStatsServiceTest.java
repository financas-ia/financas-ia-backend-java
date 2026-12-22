package com.example.financas.admin.service;

import com.example.financas.admin.domain.dto.AdminStatsDTO;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminStatsServiceTest {

    @Test
    void getStats_countsAccountsAndActiveInLast30Days() {
        UserRepository userRepository = mock(UserRepository.class);
        Clock clock = Clock.fixed(Instant.parse("2026-12-31T12:00:00Z"), ZoneOffset.UTC);
        when(userRepository.countByDeletedAtIsNull()).thenReturn(10L);
        when(userRepository.countByDeletedAtIsNullAndLastLoginAtGreaterThanEqual(Instant.parse("2026-12-01T12:00:00Z")))
                .thenReturn(4L);

        AdminStatsDTO stats = new AdminStatsService(userRepository, clock).getStats();

        assertEquals(new AdminStatsDTO(10, 4), stats);
    }
}
