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
import com.example.financas.shared.money.MoneyUtil;
import com.example.financas.user.domain.entity.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Resumo mensal de gastos e ganhos, calculado na hora e somente para o usuario autenticado. */
@Service
public class ExpenseReportService {

    /** Categorias padrao (seed da V11) que o resumo mostra tambem como subtotais de despesa. */
    static final UUID TRANSFERS_CATEGORY_ID = UUID.fromString("a0000000-0000-7000-8000-00000000000d");
    static final UUID INVESTMENTS_CATEGORY_ID = UUID.fromString("a0000000-0000-7000-8000-00000000000e");

    private static final DateTimeFormatter BUDGET_MONTH_FORMAT = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final String FALLBACK_CATEGORY_NAME = "Outros";

    private final TransactionsRepository transactionsRepository;
    private final CategoryRepository categoryRepository;
    private final BudgetRepository budgetRepository;
    private final Clock clock;

    public ExpenseReportService(TransactionsRepository transactionsRepository,
                                CategoryRepository categoryRepository,
                                BudgetRepository budgetRepository,
                                Clock clock) {
        this.transactionsRepository = transactionsRepository;
        this.categoryRepository = categoryRepository;
        this.budgetRepository = budgetRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ExpenseReportResponseDTO monthlyReport(String month, User user) {
        return report(ReportPeriod.parse(month, clock), user.getId());
    }

    /** Calculo do mes para um dono ja definido; usado tambem pelo fechamento salvo. */
    @Transactional(readOnly = true)
    public ExpenseReportResponseDTO report(ReportPeriod period, UUID userId) {
        Map<UUID, BigDecimal> expenses = this.transactionsRepository
                .sumMonthlyExpensesByCategory(userId, period.start(), period.end()).stream()
                .collect(Collectors.toMap(MonthlyExpenseDTO::categoryId, MonthlyExpenseDTO::total, BigDecimal::add));
        Map<UUID, BigDecimal> incomes = this.transactionsRepository
                .sumIncomeByCategory(userId, period.start(), period.end()).stream()
                .collect(Collectors.toMap(ExpenseReportCategoryAmountDTO::categoryId,
                        ExpenseReportCategoryAmountDTO::total, BigDecimal::add));

        // O limite de zero vale depois de somar: o estorno pode cair em categoria diferente da compra.
        BigDecimal totalExpenses = MoneyUtil.nonNegative(sum(expenses));
        // Da mesma consulta das categorias, para o total salvo no fechamento nunca divergir da soma delas.
        BigDecimal totalIncome = MoneyUtil.scale(sum(incomes));

        Map<UUID, String> names = categoryNames(expenses.keySet(), incomes.keySet());
        List<ExpenseReportCategoryDTO> expenseCategories = categories(expenses, names);
        BigDecimal listedExpenses = expenseCategories.stream()
                .map(ExpenseReportCategoryDTO::total)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal monthBudget = this.budgetRepository
                .findBudgetByUserAndMonthYear(userId, period.month().format(BUDGET_MONTH_FORMAT))
                .map(Budget::getMonthBudget)
                .map(MoneyUtil::scale)
                .orElse(null);

        return new ExpenseReportResponseDTO(
                period.month().toString(),
                period.current() ? ExpenseReportStatus.PARTIAL : ExpenseReportStatus.CLOSED,
                this.transactionsRepository.existsByUserAndPeriod(userId, period.start(), period.end()),
                totalExpenses,
                totalIncome,
                MoneyUtil.scale(totalIncome.subtract(totalExpenses)),
                monthBudget,
                MoneyUtil.scale(totalExpenses.subtract(listedExpenses)),
                MoneyUtil.nonNegative(expenses.get(TRANSFERS_CATEGORY_ID)),
                MoneyUtil.nonNegative(expenses.get(INVESTMENTS_CATEGORY_ID)),
                expenseCategories,
                categories(incomes, names));
    }

    private static BigDecimal sum(Map<UUID, BigDecimal> amounts) {
        return amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Nome atual de cada categoria, inclusive das inativas. */
    private Map<UUID, String> categoryNames(Set<UUID> expenseIds, Set<UUID> incomeIds) {
        Set<UUID> ids = new HashSet<>(expenseIds);
        ids.addAll(incomeIds);
        Map<UUID, String> names = new HashMap<>();
        if (!ids.isEmpty()) {
            this.categoryRepository.findAllById(ids).forEach((Category c) -> names.put(c.getId(), c.getName()));
        }
        return names;
    }

    /** So categorias com valor liquido positivo, da maior para a menor; o percentual e sobre a soma das listadas. */
    static List<ExpenseReportCategoryDTO> categories(Map<UUID, BigDecimal> amounts, Map<UUID, String> names) {
        BigDecimal listed = amounts.values().stream()
                .filter(v -> v.signum() > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return amounts.entrySet().stream()
                .filter(e -> e.getValue().signum() > 0)
                .map(e -> new ExpenseReportCategoryDTO(
                        e.getKey(),
                        names.getOrDefault(e.getKey(), FALLBACK_CATEGORY_NAME),
                        MoneyUtil.scale(e.getValue()),
                        MoneyUtil.divide(e.getValue().multiply(ONE_HUNDRED), listed)))
                .sorted(Comparator.comparing(ExpenseReportCategoryDTO::total).reversed()
                        .thenComparing(ExpenseReportCategoryDTO::categoryName))
                .toList();
    }
}
