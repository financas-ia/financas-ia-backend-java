package com.example.financas.report.service;

import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.report.domain.dto.ExpenseReportCategoryDTO;
import com.example.financas.report.domain.dto.ExpenseReportClosingResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportClosingSummaryDTO;
import com.example.financas.report.domain.dto.ExpenseReportResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportStatus;
import com.example.financas.report.domain.entity.ExpenseReport;
import com.example.financas.report.domain.entity.ExpenseReportCategory;
import com.example.financas.report.domain.entity.ExpenseReportCategoryKind;
import com.example.financas.report.repository.ExpenseReportCategoryRepository;
import com.example.financas.report.repository.ExpenseReportRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExpenseReportClosingServiceTest {

    private static final UUID SHOPPING = UUID.fromString("a0000000-0000-7000-8000-000000000009");
    private static final UUID SALARY = UUID.fromString("a0000000-0000-7000-8000-00000000000f");
    private static final LocalDate NOVEMBER = LocalDate.of(2026, 11, 1);
    private static final Instant NOW = Instant.parse("2026-12-15T12:00:00Z");

    @Mock
    private ExpenseReportService expenseReportService;
    @Mock
    private TransactionsRepository transactionsRepository;
    @Mock
    private ExpenseReportRepository reportRepository;
    @Mock
    private ExpenseReportCategoryRepository categoryRepository;
    @Mock
    private PlatformTransactionManager transactionManager;

    private ExpenseReportClosingService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new ExpenseReportClosingService(expenseReportService, transactionsRepository, reportRepository,
                categoryRepository, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
        user = new User();
        user.setId(UUID.randomUUID());
    }

    private void transactions() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    }

    private void savesReports() {
        when(reportRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            ExpenseReport report = invocation.getArgument(0);
            if (report.getId() == null) {
                report.setId(UUID.randomUUID());
            }
            return report;
        });
    }

    private static ExpenseReportCategoryDTO category(UUID id, String name, String total) {
        return new ExpenseReportCategoryDTO(id, name, new BigDecimal(total), new BigDecimal("100.00"));
    }

    private static ExpenseReportResponseDTO current(boolean hasData, String expenses, String budget,
                                                    List<ExpenseReportCategoryDTO> expenseCategories) {
        BigDecimal total = new BigDecimal(expenses);
        BigDecimal income = new BigDecimal("500.00");
        return new ExpenseReportResponseDTO("2026-11", ExpenseReportStatus.CLOSED, hasData, total, income,
                income.subtract(total), budget == null ? null : new BigDecimal(budget), new BigDecimal("0.00"),
                new BigDecimal("0.00"), new BigDecimal("0.00"), expenseCategories,
                List.of(category(SALARY, "Salário", "500.00")));
    }

    private static ExpenseReportResponseDTO unchanged() {
        return current(true, "100.00", "300.00", List.of(category(SHOPPING, "Compras", "100.00")));
    }

    private ExpenseReport stored() {
        ExpenseReport report = new ExpenseReport();
        report.setId(UUID.randomUUID());
        report.setUserId(user.getId());
        report.setReferenceMonth(NOVEMBER);
        report.setTotalExpenses(new BigDecimal("100"));
        report.setTotalIncome(new BigDecimal("500.00"));
        report.setTransfersTotal(new BigDecimal("0.00"));
        report.setInvestmentsTotal(new BigDecimal("0.00"));
        report.setMonthBudget(new BigDecimal("300.0"));
        report.setRuleVersion(1);
        report.setGeneratedAt(Instant.parse("2026-12-05T08:00:00Z"));
        report.setRevisedAt(Instant.parse("2026-12-06T08:00:00Z"));
        return report;
    }

    private static ExpenseReportCategory storedCategory(ExpenseReportCategoryKind kind, UUID id, String name,
                                                        String total) {
        ExpenseReportCategory category = new ExpenseReportCategory();
        category.setCategoryId(id);
        category.setCategoryName(name);
        category.setKind(kind);
        category.setTotal(new BigDecimal(total));
        return category;
    }

    private void storedCategories(ExpenseReport report) {
        when(categoryRepository.findByReportIdAndUserId(report.getId(), user.getId())).thenReturn(List.of(
                storedCategory(ExpenseReportCategoryKind.EXPENSE, SHOPPING, "Compras", "100"),
                storedCategory(ExpenseReportCategoryKind.INCOME, SALARY, "Salário", "500.00")));
    }

    @SuppressWarnings("unchecked")
    private List<ExpenseReportCategory> savedCategories() {
        ArgumentCaptor<List<ExpenseReportCategory>> captor = ArgumentCaptor.forClass(List.class);
        verify(categoryRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    @Test
    void generate_pastMonthWithoutClosing_createsWithCategories() {
        transactions();
        savesReports();
        when(reportRepository.findForUpdate(user.getId(), NOVEMBER)).thenReturn(Optional.empty());
        when(expenseReportService.report(any(), eq(user.getId()))).thenReturn(unchanged());

        ExpenseReportClosingService.ClosingResult result = service.generate("2026-11", user);

        assertTrue(result.created());
        assertEquals("2026-11", result.closing().month());
        assertEquals(new BigDecimal("400.00"), result.closing().balance());
        assertEquals(new BigDecimal("0.00"), result.closing().refundAdjustment());
        assertEquals(NOW, result.closing().generatedAt());
        assertNull(result.closing().revisedAt());
        assertFalse(result.closing().outdated());
        assertEquals(2, savedCategories().size());
        verify(categoryRepository, never()).deleteByReportIdAndUserId(any(), any());
    }

    @Test
    void generate_existingClosing_replacesValuesAndClearsRevision() {
        transactions();
        savesReports();
        ExpenseReport report = stored();
        when(reportRepository.findForUpdate(user.getId(), NOVEMBER)).thenReturn(Optional.of(report));
        when(expenseReportService.report(any(), eq(user.getId())))
                .thenReturn(current(true, "80.00", null, List.of(category(SHOPPING, "Lojas", "80.00"))));

        ExpenseReportClosingService.ClosingResult result = service.generate("2026-11", user);

        assertFalse(result.created());
        assertEquals(new BigDecimal("80.00"), result.closing().totalExpenses());
        assertNull(result.closing().monthBudget());
        assertEquals(NOW, result.closing().generatedAt());
        assertNull(result.closing().revisedAt());
        assertEquals("Lojas", result.closing().expenseCategories().get(0).categoryName());
        verify(categoryRepository).deleteByReportIdAndUserId(report.getId(), user.getId());
    }

    @Test
    void generate_currentMonth_throwsBadRequest() {
        assertThrows(BadRequestException.class, () -> service.generate("2026-12", user));
        verifyNoInteractions(reportRepository, expenseReportService);
    }

    @Test
    void generate_invalidMonth_throwsBadRequest() {
        assertThrows(BadRequestException.class, () -> service.generate("2026-13", user));
        verifyNoInteractions(reportRepository, expenseReportService);
    }

    @Test
    void generate_monthWithoutTransactions_throwsConflict() {
        transactions();
        when(reportRepository.findForUpdate(user.getId(), NOVEMBER)).thenReturn(Optional.empty());
        when(expenseReportService.report(any(), eq(user.getId())))
                .thenReturn(current(false, "0.00", null, List.of()));

        assertThrows(ConflictException.class, () -> service.generate("2026-11", user));
        verify(reportRepository, never()).saveAndFlush(any());
    }

    @Test
    void generate_concurrentInsert_retriesInNewTransactionAndRedoes() {
        transactions();
        ExpenseReport other = stored();
        when(reportRepository.findForUpdate(user.getId(), NOVEMBER))
                .thenReturn(Optional.empty(), Optional.of(other));
        when(expenseReportService.report(any(), eq(user.getId()))).thenReturn(unchanged());
        when(reportRepository.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("uk_expense_report_user_month"))
                .thenReturn(other);

        ExpenseReportClosingService.ClosingResult result = service.generate("2026-11", user);

        assertFalse(result.created());
        verify(transactionManager, times(2)).getTransaction(any());
    }

    @Test
    void find_sameValuesInOtherScale_isNotOutdated() {
        ExpenseReport report = stored();
        when(reportRepository.findByUserIdAndReferenceMonth(user.getId(), NOVEMBER)).thenReturn(Optional.of(report));
        storedCategories(report);
        when(expenseReportService.report(any(), eq(user.getId()))).thenReturn(unchanged());

        ExpenseReportClosingResponseDTO result = service.find("2026-11", user);

        assertFalse(result.outdated());
        assertNull(result.currentTotals());
    }

    @Test
    void find_renamedCategory_keepsStoredNameAndIsNotOutdated() {
        ExpenseReport report = stored();
        when(reportRepository.findByUserIdAndReferenceMonth(user.getId(), NOVEMBER)).thenReturn(Optional.of(report));
        storedCategories(report);
        when(expenseReportService.report(any(), eq(user.getId())))
                .thenReturn(current(true, "100.00", "300.00", List.of(category(SHOPPING, "Lojas", "100.00"))));

        ExpenseReportClosingResponseDTO result = service.find("2026-11", user);

        assertFalse(result.outdated());
        assertEquals("Compras", result.expenseCategories().get(0).categoryName());
    }

    @Test
    void find_changedTotal_keepsStoredValuesAndReturnsCurrentTotals() {
        ExpenseReport report = stored();
        when(reportRepository.findByUserIdAndReferenceMonth(user.getId(), NOVEMBER)).thenReturn(Optional.of(report));
        storedCategories(report);
        when(expenseReportService.report(any(), eq(user.getId())))
                .thenReturn(current(true, "150.00", "300.00", List.of(category(SHOPPING, "Compras", "150.00"))));

        ExpenseReportClosingResponseDTO result = service.find("2026-11", user);

        assertTrue(result.outdated());
        assertEquals(new BigDecimal("100.00"), result.totalExpenses());
        assertEquals(new BigDecimal("150.00"), result.currentTotals().totalExpenses());
        verify(reportRepository, never()).saveAndFlush(any());
    }

    @Test
    void find_onlyCategoryChanged_isOutdated() {
        ExpenseReport report = stored();
        when(reportRepository.findByUserIdAndReferenceMonth(user.getId(), NOVEMBER)).thenReturn(Optional.of(report));
        storedCategories(report);
        when(expenseReportService.report(any(), eq(user.getId())))
                .thenReturn(current(true, "100.00", "300.00", List.of(category(UUID.randomUUID(), "Outra", "100.00"))));

        assertTrue(service.find("2026-11", user).outdated());
    }

    @Test
    void find_noClosingOfTheUser_throwsNotFoundEvenForAdmin() {
        user.setRole(RoleUser.ADMIN);
        when(reportRepository.findByUserIdAndReferenceMonth(user.getId(), NOVEMBER)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.find("2026-11", user));
        verifyNoInteractions(expenseReportService);
    }

    @Test
    void list_clientSort_isIgnoredAndOwnerIsUsed() {
        when(reportRepository.findByUserIdOrderByReferenceMonthDesc(user.getId(), PageRequest.of(1, 5)))
                .thenReturn(new PageImpl<>(List.of(stored()), PageRequest.of(1, 5), 6));

        var page = service.list(user, PageRequest.of(1, 5, Sort.by("totalIncome")));

        ExpenseReportClosingSummaryDTO first = page.getContent().get(0);
        assertEquals("2026-11", first.month());
        assertEquals(new BigDecimal("400.00"), first.balance());
        assertEquals(6, page.getTotalElements());
    }

    private void review(ExpenseReport report, ExpenseReportResponseDTO calculated) {
        when(reportRepository.findForReview(user.getId(), LocalDate.of(2026, 10, 1))).thenReturn(List.of(report));
        storedCategories(report);
        when(expenseReportService.report(any(), eq(user.getId()))).thenReturn(calculated);
    }

    @Test
    void closeAndReview_sameValues_writesNothing() {
        ExpenseReport report = stored();
        review(report, unchanged());

        var result = service.closeAndReview(user.getId(), null, YearMonth.of(2026, 10));

        assertEquals(new ExpenseReportClosingService.ReviewResult(0, 0), result);
        verify(reportRepository, never()).saveAndFlush(any());
        verify(categoryRepository, never()).saveAll(anyList());
        verify(categoryRepository, never()).deleteByReportIdAndUserId(any(), any());
    }

    @Test
    void closeAndReview_changedValues_updatesKeepingGenerationDateAndOldNames() {
        ExpenseReport report = stored();
        Instant generatedAt = report.getGeneratedAt();
        savesReports();
        review(report, current(true, "150.00", "300.00", List.of(category(SHOPPING, "Lojas", "150.00"))));

        var result = service.closeAndReview(user.getId(), null, YearMonth.of(2026, 10));

        assertEquals(1, result.revised());
        assertEquals(new BigDecimal("150.00"), report.getTotalExpenses());
        assertEquals(NOW, report.getRevisedAt());
        assertEquals(generatedAt, report.getGeneratedAt());
        assertEquals("Compras", savedCategories().get(0).getCategoryName());
    }

    @Test
    void closeAndReview_budgetChanged_revises() {
        ExpenseReport report = stored();
        savesReports();
        review(report, current(true, "100.00", null, List.of(category(SHOPPING, "Compras", "100.00"))));

        assertEquals(1, service.closeAndReview(user.getId(), null, YearMonth.of(2026, 10)).revised());
        assertNull(report.getMonthBudget());
    }

    @Test
    void closeAndReview_monthWithoutTransactionsNow_zeroesAndKeepsClosing() {
        ExpenseReport report = stored();
        savesReports();
        ExpenseReportResponseDTO empty = new ExpenseReportResponseDTO("2026-11", ExpenseReportStatus.CLOSED, false,
                new BigDecimal("0.00"), new BigDecimal("0.00"), new BigDecimal("0.00"), new BigDecimal("300.00"),
                new BigDecimal("0.00"), new BigDecimal("0.00"), new BigDecimal("0.00"), List.of(), List.of());
        review(report, empty);

        assertEquals(1, service.closeAndReview(user.getId(), null, YearMonth.of(2026, 10)).revised());
        assertEquals(new BigDecimal("0.00"), report.getTotalExpenses());
        assertEquals(new BigDecimal("0.00"), report.getTotalIncome());
        verify(reportRepository, never()).delete(any());
        assertTrue(savedCategories().isEmpty());
    }

    @Test
    void closeAndReview_missingMonthWithTransactions_creates() {
        savesReports();
        when(reportRepository.findForReview(any(), any())).thenReturn(List.of());
        when(reportRepository.existsByUserIdAndReferenceMonth(user.getId(), NOVEMBER)).thenReturn(false);
        when(transactionsRepository.existsByUserAndPeriod(eq(user.getId()), any(), any())).thenReturn(true);
        when(expenseReportService.report(any(), eq(user.getId()))).thenReturn(unchanged());

        var result = service.closeAndReview(user.getId(), YearMonth.of(2026, 11), YearMonth.of(2026, 10));

        assertEquals(1, result.created());
        assertEquals(2, savedCategories().size());
    }

    @Test
    void closeAndReview_noTransactions_createsNothing() {
        when(reportRepository.findForReview(any(), any())).thenReturn(List.of());
        when(reportRepository.existsByUserIdAndReferenceMonth(user.getId(), NOVEMBER)).thenReturn(false);
        when(transactionsRepository.existsByUserAndPeriod(eq(user.getId()), any(), any())).thenReturn(false);

        var result = service.closeAndReview(user.getId(), YearMonth.of(2026, 11), YearMonth.of(2026, 10));

        assertEquals(0, result.created());
        verifyNoInteractions(expenseReportService);
        verify(reportRepository, never()).saveAndFlush(any());
    }
}
