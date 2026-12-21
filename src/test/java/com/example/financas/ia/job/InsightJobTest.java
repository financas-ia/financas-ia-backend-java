package com.example.financas.ia.job;

import com.example.financas.ia.domain.IaSource;
import com.example.financas.ia.domain.dto.InsightResponseDTO;
import com.example.financas.ia.service.InsightService;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InsightJobTest {

    private static final YearMonth NOVEMBER = YearMonth.of(2026, 11);

    private UserRepository userRepository;
    private InsightService insightService;
    private InsightJob job;
    private final UUID u1 = UUID.fromString("00000000-0000-7000-8000-000000000001");
    private final UUID u2 = UUID.fromString("00000000-0000-7000-8000-000000000002");
    private final UUID u3 = UUID.fromString("00000000-0000-7000-8000-000000000003");

    @BeforeEach
    void setup() {
        userRepository = mock(UserRepository.class);
        insightService = mock(InsightService.class);
        // 01/12/2026 06:00 em Sao Paulo: o job processa o mes anterior (11/2026)
        Clock clock = Clock.fixed(Instant.parse("2026-12-01T09:00:00Z"), ZoneId.of("UTC"));
        // o service real calcula o mes pelo Clock; aqui o mock devolve o mesmo valor
        when(insightService.previousMonth()).thenReturn(YearMonth.now(clock.withZone(ZoneId.of("America/Sao_Paulo"))).minusMonths(1));
        job = new InsightJob(userRepository, insightService, 2);
    }

    private InsightResponseDTO dto() {
        return new InsightResponseDTO(UUID.randomUUID(), "11/2026", "x", IaSource.SCHEDULED, Instant.now());
    }

    @Test
    void generateMonthlyInsights_multipleBatches_processesAllUsersForPreviousMonth() {
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenReturn(List.of(u1, u2));
        when(userRepository.findAllIds(eq(u2), any(Pageable.class))).thenReturn(List.of(u3));
        when(userRepository.findAllIds(eq(u3), any(Pageable.class))).thenReturn(List.of());
        when(insightService.generateForUser(any(), eq(NOVEMBER), eq(IaSource.SCHEDULED))).thenReturn(Optional.of(dto()));

        job.generateMonthlyInsights();

        verify(insightService).generateForUser(u1, NOVEMBER, IaSource.SCHEDULED);
        verify(insightService).generateForUser(u2, NOVEMBER, IaSource.SCHEDULED);
        verify(insightService).generateForUser(u3, NOVEMBER, IaSource.SCHEDULED);
    }

    @Test
    void generateMonthlyInsights_oneUserFails_othersContinue() {
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenReturn(List.of(u1, u2));
        when(userRepository.findAllIds(eq(u2), any(Pageable.class))).thenReturn(List.of());
        when(insightService.generateForUser(eq(u1), any(), any())).thenThrow(new ServiceUnavailableException("x"));
        when(insightService.generateForUser(eq(u2), any(), any())).thenReturn(Optional.of(dto()));

        job.generateMonthlyInsights();

        verify(insightService).generateForUser(u1, NOVEMBER, IaSource.SCHEDULED);
        verify(insightService).generateForUser(u2, NOVEMBER, IaSource.SCHEDULED);
    }

    @Test
    void generateMonthlyInsights_noUsers_doesNothing() {
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenReturn(List.of());

        job.generateMonthlyInsights();

        verify(insightService, never()).generateForUser(any(), any(), any());
        verify(userRepository, times(1)).findAllIds(any(), any(Pageable.class));
    }
}
