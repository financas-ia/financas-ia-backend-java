package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.repository.spec.TransactionSpec;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountRequestDTO;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class TransactionsServiceTest {

    @Mock
    private TransactionsRepository transactionsRepository;

    @Mock
    private com.example.financas.category.repository.CategoryRepository categoryRepository;

    @InjectMocks
    private TransactionsService transactionsService;

    private static final UUID FOOD_ID = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        com.example.financas.category.domain.entity.Category food = new com.example.financas.category.domain.entity.Category();
        food.setId(FOOD_ID);
        food.setName("Food");
        org.mockito.Mockito.lenient().when(categoryRepository.findVisibleByLowerNames(any(), any())).thenReturn(List.of(food));
    }

    @Test
    void findAllTransactions_withValidFilter_shouldReturnTransactions() {
        // Arrange
        User user = new User();
        user.setId(UUID.randomUUID());

        TransactionsFilterDTO filter = new TransactionsFilterDTO(null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
        Transactions transaction = new Transactions();
        transaction.setId(UUID.randomUUID());

        TransactionsResponseDTO responseDTO = new TransactionsResponseDTO(transaction);
        Page<TransactionsResponseDTO> expectedPage = new PageImpl<>(List.of(responseDTO));

        when(transactionsRepository.findAll(any(Specification.class), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(transaction)));

        // Act
        Page<TransactionsResponseDTO> result = transactionsService.findAllTransactions(PageRequest.of(0, 10), filter, user);

        // Assert
        assertEquals(expectedPage.getContent().size(), result.getContent().size());
        assertEquals(expectedPage.getContent().get(0).id(), result.getContent().get(0).id());
    }

    private Transactions transactionOf(UUID id) {
        Transactions t = new Transactions();
        t.setId(id);
        t.setAmount(new BigDecimal("-10.00"));
        return t;
    }

    @Test
    void findTransactionById_owner_returnsDto() {
        User user = new User();
        user.setId(UUID.randomUUID());
        UUID transactionId = UUID.randomUUID();
        when(transactionsRepository.findByUserIdAndTransactionId(user.getId(), transactionId))
                .thenReturn(Optional.of(transactionOf(transactionId)));

        TransactionsResponseDTO result = transactionsService.findTransactionById(transactionId, user);

        assertEquals(transactionId, result.id());
        verify(transactionsRepository).findByUserIdAndTransactionId(user.getId(), transactionId);
    }

    @Test
    void findTransactionById_otherUser_throwsNotFound() {
        User other = new User();
        other.setId(UUID.randomUUID());
        UUID transactionId = UUID.randomUUID();
        when(transactionsRepository.findByUserIdAndTransactionId(other.getId(), transactionId))
                .thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> transactionsService.findTransactionById(transactionId, other));
        verify(transactionsRepository).findByUserIdAndTransactionId(other.getId(), transactionId);
    }

    @Test
    void findTransactionById_admin_throwsNotFound() {
        User admin = new User();
        admin.setId(UUID.randomUUID());
        admin.setRole(RoleUser.ADMIN);
        UUID transactionId = UUID.randomUUID();
        when(transactionsRepository.findByUserIdAndTransactionId(admin.getId(), transactionId))
                .thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> transactionsService.findTransactionById(transactionId, admin));
    }

    private TransactionalCategoryAmountRequestDTO request(OffsetDateTime start, OffsetDateTime end) {
        return new TransactionalCategoryAmountRequestDTO(List.of("Food"), null, start, end);
    }

    @Test
    void calculateAvgAndSUM_threeMonths_dividesWithScaleTwo() {
        User user = new User();
        user.setId(UUID.randomUUID());
        OffsetDateTime start = OffsetDateTime.parse("2026-01-01T12:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2026-03-31T12:00:00Z");
        when(transactionsRepository.calculateAVGAndSUM(java.util.Set.of(FOOD_ID), start, end, user.getId()))
                .thenReturn(List.of(new TransactionalCategoryAmountDTO("Food", new BigDecimal("100.00"))));

        List<TransactionalCategoryAmountDTO> result = transactionsService.calculateAvgAndSUM(request(start, end), user);

        assertEquals(1, result.size());
        assertEquals(new BigDecimal("33.33"), result.get(0).AVG());
        assertEquals(new BigDecimal("100.00"), result.get(0).SUM());
    }

    @Test
    void calculateAvgAndSUM_categoryIdOfOtherUser_throwsNotFound() {
        User user = new User();
        user.setId(UUID.randomUUID());
        UUID foreign = UUID.randomUUID();
        com.example.financas.category.domain.entity.Category c = new com.example.financas.category.domain.entity.Category();
        c.setId(foreign);
        c.setOwnerId(UUID.randomUUID());
        when(categoryRepository.findAllById(java.util.Set.of(foreign))).thenReturn(List.of(c));
        TransactionalCategoryAmountRequestDTO dto = new TransactionalCategoryAmountRequestDTO(null, List.of(foreign),
                OffsetDateTime.parse("2026-03-01T00:00:00Z"), OffsetDateTime.parse("2026-03-20T00:00:00Z"));

        assertThrows(NotFoundException.class, () -> transactionsService.calculateAvgAndSUM(dto, user));
        verify(transactionsRepository, never()).calculateAVGAndSUM(any(), any(), any(), any());
    }

    @Test
    void calculateAvgAndSUM_noCategory_throwsBadRequest() {
        User user = new User();
        user.setId(UUID.randomUUID());
        TransactionalCategoryAmountRequestDTO dto = new TransactionalCategoryAmountRequestDTO(null, null,
                OffsetDateTime.parse("2026-03-01T00:00:00Z"), OffsetDateTime.parse("2026-03-20T00:00:00Z"));

        assertThrows(BadRequestException.class, () -> transactionsService.calculateAvgAndSUM(dto, user));
    }

    @Test
    void calculateAvgAndSUM_sameMonth_divisorIsOne() {
        User user = new User();
        user.setId(UUID.randomUUID());
        OffsetDateTime start = OffsetDateTime.parse("2026-03-01T12:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2026-03-20T12:00:00Z");
        when(transactionsRepository.calculateAVGAndSUM(any(), any(), any(), any()))
                .thenReturn(List.of(new TransactionalCategoryAmountDTO("Food", new BigDecimal("100.00"))));

        List<TransactionalCategoryAmountDTO> result = transactionsService.calculateAvgAndSUM(request(start, end), user);

        assertEquals(new BigDecimal("100.00"), result.get(0).AVG());
    }

    @Test
    void calculateAvgAndSUM_startAfterEnd_throwsBadRequest() {
        User user = new User();
        user.setId(UUID.randomUUID());
        OffsetDateTime start = OffsetDateTime.parse("2026-04-01T00:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2026-03-01T12:00:00Z");

        assertThrows(BadRequestException.class, () -> transactionsService.calculateAvgAndSUM(request(start, end), user));
        verify(transactionsRepository, never()).calculateAVGAndSUM(any(), any(), any(), any());
    }

    @Test
    void calculateAvgAndSUM_noResults_returnsEmptyList() {
        User user = new User();
        user.setId(UUID.randomUUID());
        when(transactionsRepository.calculateAVGAndSUM(any(), any(), any(), any())).thenReturn(List.of());

        List<TransactionalCategoryAmountDTO> result = transactionsService.calculateAvgAndSUM(
                request(OffsetDateTime.parse("2026-03-01T00:00:00Z"), OffsetDateTime.parse("2026-03-20T00:00:00Z")), user);

        assertTrue(result.isEmpty());
    }

    @Test
    void calculateAvgAndSUM_admin_usesOnlyOwnId() {
        User admin = new User();
        admin.setId(UUID.randomUUID());
        admin.setRole(RoleUser.ADMIN);
        OffsetDateTime start = OffsetDateTime.parse("2026-03-01T12:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2026-03-20T12:00:00Z");
        when(transactionsRepository.calculateAVGAndSUM(any(), any(), any(), any())).thenReturn(List.of());

        transactionsService.calculateAvgAndSUM(request(start, end), admin);

        verify(transactionsRepository).calculateAVGAndSUM(java.util.Set.of(FOOD_ID), start, end, admin.getId());
    }

    @Test
    void calculateAvgAndSUM_endDateInSaoPauloPreviousMonth_countsOneMonth() {
        User user = new User();
        user.setId(UUID.randomUUID());
        // 2026-03-01T01:00Z = 28/02 22:00 em Sao Paulo (fevereiro)
        OffsetDateTime start = OffsetDateTime.parse("2026-02-01T12:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2026-03-01T01:00:00Z");
        when(transactionsRepository.calculateAVGAndSUM(any(), any(), any(), any()))
                .thenReturn(List.of(new TransactionalCategoryAmountDTO("Food", new BigDecimal("100.00"))));

        List<TransactionalCategoryAmountDTO> result = transactionsService.calculateAvgAndSUM(request(start, end), user);

        assertEquals(new BigDecimal("100.00"), result.get(0).AVG());
    }

    @Test
    void findTransactionsLast3Months_nearMonthBoundaryInSaoPaulo_usesSaoPauloMonth() {
        // 2026-03-01T02:00Z ainda e 28/02 em Sao Paulo: mes atual = 02/2026, inicio = 01/11/2025 00:00 SP
        java.time.Clock clock = java.time.Clock.fixed(java.time.Instant.parse("2026-03-01T02:00:00Z"), java.time.ZoneOffset.UTC);
        TransactionsService service = new TransactionsService(transactionsRepository, categoryRepository, clock);
        User user = new User();
        user.setId(UUID.randomUUID());
        when(transactionsRepository.find3MonthsAgo(any(), any())).thenReturn(List.of());

        service.findTransactionsLast3Months(user);

        org.mockito.ArgumentCaptor<OffsetDateTime> captor = org.mockito.ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(transactionsRepository).find3MonthsAgo(org.mockito.ArgumentMatchers.eq(user), captor.capture());
        assertEquals(java.time.LocalDate.of(2025, 11, 1).atStartOfDay(java.time.ZoneId.of("America/Sao_Paulo")).toInstant(),
                captor.getValue().toInstant());
    }

    @Test
    void findAllTransactions_minGreaterThanMax_throwsBadRequest() {
        User user = new User();
        user.setId(UUID.randomUUID());
        TransactionsFilterDTO filter = new TransactionsFilterDTO(null, null, null, null, null, null,
                new java.math.BigDecimal("50"), new java.math.BigDecimal("10"), null, null);

        org.junit.jupiter.api.Assertions.assertThrows(com.example.financas.shared.exception.dto.BadRequestException.class,
                () -> transactionsService.findAllTransactions(PageRequest.of(0, 10), filter, user));
    }
}
