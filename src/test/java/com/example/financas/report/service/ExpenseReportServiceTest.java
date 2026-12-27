package com.example.financas.report.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.dto.MonthlyExpenseDTO;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.report.domain.dto.ExpenseReportCategoryAmountDTO;
import com.example.financas.report.domain.dto.ExpenseReportCategoryDTO;
import com.example.financas.report.domain.dto.ExpenseReportResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportStatus;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpenseReportServiceTest {

    private static final UUID SHOPPING = UUID.fromString("a0000000-0000-7000-8000-000000000009");
    private static final UUID FOOD = UUID.fromString("a0000000-0000-7000-8000-000000000002");
    private static final UUID SALARY = UUID.fromString("a0000000-0000-7000-8000-00000000000f");
    private static final UUID OTHER_INCOME = UUID.fromString("a0000000-0000-7000-8000-000000000010");

    @Mock
    private TransactionsRepository transactionsRepository;
    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private BudgetRepository budgetRepository;

    private ExpenseReportService service;
    private User user;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);
        service = new ExpenseReportService(transactionsRepository, categoryRepository, budgetRepository, clock);
        user = new User();
        user.setId(UUID.randomUUID());
    }

    private static Category category(UUID id, String name, boolean active) {
        Category c = new Category();
        c.setId(id);
        c.setName(name);
        c.setActive(active);
        return c;
    }

    private static MonthlyExpenseDTO expense(UUID categoryId, String total) {
        return new MonthlyExpenseDTO("11/2026", categoryId, new BigDecimal(total));
    }

    private static ExpenseReportCategoryAmountDTO income(UUID categoryId, String total) {
        return new ExpenseReportCategoryAmountDTO(categoryId, new BigDecimal(total));
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(new BigDecimal(expected), actual);
    }

    private void stubExpenses(MonthlyExpenseDTO... rows) {
        when(transactionsRepository.sumMonthlyExpensesByCategory(eq(user.getId()), any(), any()))
                .thenReturn(List.of(rows));
    }

    private void stubIncome(String total, ExpenseReportCategoryAmountDTO... rows) {
        when(transactionsRepository.sumIncomeByUserAndPeriod(eq(user.getId()), any(), any()))
                .thenReturn(new BigDecimal(total));
        when(transactionsRepository.sumIncomeByCategory(eq(user.getId()), any(), any())).thenReturn(List.of(rows));
    }

    private void stubBudget(String monthBudget) {
        Budget budget = new Budget();
        budget.setMonthBudget(monthBudget == null ? null : new BigDecimal(monthBudget));
        when(budgetRepository.findBudgetByUserAndMonthYear(user.getId(), "11/2026")).thenReturn(Optional.of(budget));
    }

    @Test
    void monthlyReport_twoCategories_returnsTotalsBudgetAndCategoriesSortedByTotal() {
        stubExpenses(expense(FOOD, "25.00"), expense(SHOPPING, "75.00"));
        stubIncome("200.00", income(SALARY, "200.00"));
        stubBudget("500");
        when(categoryRepository.findAllById(any())).thenReturn(List.of(category(FOOD, "Alimentação", true),
                category(SHOPPING, "Compras", true), category(SALARY, "Salário", true)));
        when(transactionsRepository.existsByUserAndPeriod(eq(user.getId()), any(), any())).thenReturn(true);

        ExpenseReportResponseDTO report = service.monthlyReport("2026-11", user);

        assertEquals("2026-11", report.month());
        assertEquals(ExpenseReportStatus.CLOSED, report.status());
        assertTrue(report.hasData());
        assertMoney("100.00", report.totalExpenses());
        assertMoney("200.00", report.totalIncome());
        assertMoney("100.00", report.balance());
        assertMoney("500.00", report.monthBudget());
        assertMoney("0.00", report.refundAdjustment());
        assertEquals(List.of("Compras", "Alimentação"),
                report.expenseCategories().stream().map(ExpenseReportCategoryDTO::categoryName).toList());
        assertMoney("75.00", report.expenseCategories().get(0).percentage());
        assertMoney("25.00", report.expenseCategories().get(1).percentage());
    }

    @Test
    void monthlyReport_incomeInTwoCategories_listsThemAndSumMatchesTotalIncome() {
        stubExpenses();
        stubIncome("300.00", income(OTHER_INCOME, "100.00"), income(SALARY, "200.00"));
        when(categoryRepository.findAllById(any())).thenReturn(List.of(category(SALARY, "Salário", true),
                category(OTHER_INCOME, "Outras receitas", true)));

        ExpenseReportResponseDTO report = service.monthlyReport("2026-11", user);

        assertEquals(List.of("Salário", "Outras receitas"),
                report.incomeCategories().stream().map(ExpenseReportCategoryDTO::categoryName).toList());
        assertMoney("66.67", report.incomeCategories().get(0).percentage());
        assertMoney("33.33", report.incomeCategories().get(1).percentage());
        assertMoney("300.00", report.totalIncome());
        assertEquals(0, report.totalIncome().compareTo(report.incomeCategories().stream()
                .map(ExpenseReportCategoryDTO::total).reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    @Test
    void monthlyReport_refundInAnotherCategory_reportsRefundAdjustment() {
        stubExpenses(expense(SHOPPING, "100.00"), expense(Category.OTHERS_ID, "-30.00"));
        stubIncome("0");
        when(categoryRepository.findAllById(any())).thenReturn(List.of(category(SHOPPING, "Compras", true),
                category(Category.OTHERS_ID, "Outros", true)));

        ExpenseReportResponseDTO report = service.monthlyReport("2026-11", user);

        assertMoney("70.00", report.totalExpenses());
        assertMoney("-30.00", report.refundAdjustment());
        assertEquals(1, report.expenseCategories().size());
        assertMoney("100.00", report.expenseCategories().get(0).total());
        assertMoney("-70.00", report.balance());
    }

    @Test
    void monthlyReport_refundsGreaterThanPurchases_totalIsZero() {
        stubExpenses(expense(SHOPPING, "10.00"), expense(Category.OTHERS_ID, "-50.00"));
        stubIncome("0");
        when(categoryRepository.findAllById(any())).thenReturn(List.of(category(SHOPPING, "Compras", true)));

        ExpenseReportResponseDTO report = service.monthlyReport("2026-11", user);

        assertMoney("0.00", report.totalExpenses());
        assertMoney("-10.00", report.refundAdjustment());
        assertMoney("100.00", report.expenseCategories().get(0).percentage());
    }

    @Test
    void monthlyReport_transfersAndInvestments_returnsSubtotalsKeptInTotal() {
        stubExpenses(expense(ExpenseReportService.TRANSFERS_CATEGORY_ID, "40.00"),
                expense(ExpenseReportService.INVESTMENTS_CATEGORY_ID, "60.00"));
        stubIncome("0");
        when(categoryRepository.findAllById(any())).thenReturn(List.of());

        ExpenseReportResponseDTO report = service.monthlyReport("2026-11", user);

        assertMoney("40.00", report.transfersTotal());
        assertMoney("60.00", report.investmentsTotal());
        assertMoney("100.00", report.totalExpenses());
    }

    @Test
    void monthlyReport_inactiveCategory_showsCurrentName() {
        stubExpenses(expense(FOOD, "10.00"));
        stubIncome("0");
        when(categoryRepository.findAllById(any())).thenReturn(List.of(category(FOOD, "Antiga", false)));

        assertEquals("Antiga", service.monthlyReport("2026-11", user).expenseCategories().get(0).categoryName());
    }

    @Test
    void monthlyReport_budgetWithoutTarget_returnsNullBudget() {
        stubExpenses();
        stubIncome("0");
        stubBudget(null);

        assertNull(service.monthlyReport("2026-11", user).monthBudget());
    }

    @Test
    void monthlyReport_monthWithoutTransactions_returnsZerosAndHasDataFalse() {
        stubExpenses();
        stubIncome("0");

        ExpenseReportResponseDTO report = service.monthlyReport("2026-11", user);

        assertFalse(report.hasData());
        assertMoney("0.00", report.totalExpenses());
        assertMoney("0.00", report.totalIncome());
        assertMoney("0.00", report.balance());
        assertMoney("0.00", report.transfersTotal());
        assertMoney("0.00", report.investmentsTotal());
        assertNull(report.monthBudget());
        assertTrue(report.expenseCategories().isEmpty());
        assertTrue(report.incomeCategories().isEmpty());
        verifyNoInteractions(categoryRepository);
    }

    @Test
    void monthlyReport_withoutMonth_returnsCurrentMonthAsPartial() {
        stubExpenses();
        stubIncome("0");

        ExpenseReportResponseDTO report = service.monthlyReport(null, user);

        assertEquals("2026-12", report.month());
        assertEquals(ExpenseReportStatus.PARTIAL, report.status());
    }

    @Test
    void monthlyReport_admin_queriesOnlyOwnIdInSaoPauloRange() {
        user.setRole(RoleUser.ADMIN);
        stubExpenses();
        stubIncome("0");

        service.monthlyReport("2026-11", user);

        OffsetDateTime start = OffsetDateTime.parse("2026-11-01T00:00:00-03:00");
        OffsetDateTime end = OffsetDateTime.parse("2026-12-01T00:00:00-03:00");
        verify(transactionsRepository).sumMonthlyExpensesByCategory(user.getId(), start, end);
        verify(transactionsRepository).sumIncomeByCategory(user.getId(), start, end);
        verify(transactionsRepository).sumIncomeByUserAndPeriod(user.getId(), start, end);
        verify(transactionsRepository).existsByUserAndPeriod(user.getId(), start, end);
    }

    @Test
    void monthlyReport_invalidOrFutureMonth_throwsBadRequestWithoutQueries() {
        assertThrows(BadRequestException.class, () -> service.monthlyReport("2026-13", user));
        assertThrows(BadRequestException.class, () -> service.monthlyReport("2027-01", user));
        verifyNoInteractions(transactionsRepository, categoryRepository, budgetRepository);
    }
}
