package com.example.financas.pluggy.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.exceptions.dto.BadRequestException;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountRequestDTO;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionsCalculateServiceTest {

    @Mock
    private TransactionsRepository transactionsRepository;

    @Mock
    private AuthService authService;

    private TransactionsService transactionsService;
    private User user;
    private UUID userId;

    @BeforeEach
    void setUp() {
        transactionsService = new TransactionsService(transactionsRepository, authService);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
    }

    @Test
    void calculateAvgAndSUM_repeatingDecimal_roundsAverageToTwoDecimals() {
        TransactionalCategoryAmountRequestDTO request = new TransactionalCategoryAmountRequestDTO(
                null,
                List.of("Food"),
                OffsetDateTime.parse("2026-01-15T00:00:00Z"),
                OffsetDateTime.parse("2026-03-10T00:00:00Z"));
        when(authService.validateUserAndDefineUserId(null, user)).thenReturn(userId);
        when(transactionsRepository.calculateAVGAndSUM(List.of("Food"), request.startDate(), request.endDate(), userId))
                .thenReturn(List.of(new TransactionalCategoryAmountDTO("Food", new BigDecimal("100.00"))));

        List<TransactionalCategoryAmountDTO> result = transactionsService.calculateAvgAndSUM(request, user);

        assertEquals(1, result.size());
        assertEquals(new BigDecimal("100.00"), result.get(0).SUM());
        assertEquals(new BigDecimal("33.33"), result.get(0).AVG());
    }

    @Test
    void calculateAvgAndSUM_nullStartDate_throwsBadRequest() {
        TransactionalCategoryAmountRequestDTO request = new TransactionalCategoryAmountRequestDTO(
                null,
                List.of("Food"),
                null,
                OffsetDateTime.parse("2026-03-10T00:00:00Z"));
        when(authService.validateUserAndDefineUserId(null, user)).thenReturn(userId);

        assertThrows(BadRequestException.class, () -> transactionsService.calculateAvgAndSUM(request, user));
    }

    @Test
    void calculateAvgAndSUM_startDateAfterEndDate_throwsBadRequest() {
        TransactionalCategoryAmountRequestDTO request = new TransactionalCategoryAmountRequestDTO(
                null,
                List.of("Food"),
                OffsetDateTime.parse("2026-04-01T00:00:00Z"),
                OffsetDateTime.parse("2026-03-01T00:00:00Z"));
        when(authService.validateUserAndDefineUserId(null, user)).thenReturn(userId);

        assertThrows(BadRequestException.class, () -> transactionsService.calculateAvgAndSUM(request, user));
    }
}
