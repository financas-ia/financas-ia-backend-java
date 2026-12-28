package com.example.financas.report.service;

import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.report.domain.dto.ExpenseReportCategoryDTO;
import com.example.financas.report.domain.dto.ExpenseReportClosingResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportClosingSummaryDTO;
import com.example.financas.report.domain.dto.ExpenseReportResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportTotalsDTO;
import com.example.financas.report.domain.entity.ExpenseReport;
import com.example.financas.report.domain.entity.ExpenseReportCategory;
import com.example.financas.report.domain.entity.ExpenseReportCategoryKind;
import com.example.financas.report.repository.ExpenseReportCategoryRepository;
import com.example.financas.report.repository.ExpenseReportRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.money.MoneyUtil;
import com.example.financas.user.domain.entity.User;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fechamento mensal salvo (ADR-016): guarda os numeros calculados por {@link ExpenseReportService}, sempre de um
 * unico dono. As revisoes automaticas sao pedidas pelo job, um usuario por transacao.
 */
@Service
public class ExpenseReportClosingService {

    /** Versao da regra de calculo gravada em cada fechamento. */
    static final int RULE_VERSION = 1;

    private final ExpenseReportService expenseReportService;
    private final TransactionsRepository transactionsRepository;
    private final ExpenseReportRepository reportRepository;
    private final ExpenseReportCategoryRepository categoryRepository;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public ExpenseReportClosingService(ExpenseReportService expenseReportService,
                                       TransactionsRepository transactionsRepository,
                                       ExpenseReportRepository reportRepository,
                                       ExpenseReportCategoryRepository categoryRepository,
                                       Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.expenseReportService = expenseReportService;
        this.transactionsRepository = transactionsRepository;
        this.reportRepository = reportRepository;
        this.categoryRepository = categoryRepository;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** {@code created} falso quando um fechamento existente foi refeito. */
    public record ClosingResult(boolean created, ExpenseReportClosingResponseDTO closing) {
    }

    /** Quantos fechamentos o job criou e revisou para um usuario. */
    public record ReviewResult(int created, int revised) {
    }

    private record CategoryKey(ExpenseReportCategoryKind kind, UUID categoryId) {
    }

    private record Saved(ExpenseReport report, List<ExpenseReportCategory> categories) {
    }

    /** Gera ou refaz o fechamento de um mes encerrado. */
    public ClosingResult generate(String month, User user) {
        ReportPeriod period = ReportPeriod.parse(month, this.clock);
        if (period.current()) {
            throw new BadRequestException("Só é possível fechar um mês já encerrado");
        }
        UUID userId = user.getId();
        try {
            return this.transactionTemplate.execute(status -> generateInTransaction(period, userId));
        } catch (DataIntegrityViolationException e) {
            // outra geracao do mesmo mes gravou primeiro: repete uma unica vez, em transacao nova
            return this.transactionTemplate.execute(status -> generateInTransaction(period, userId));
        }
    }

    private ClosingResult generateInTransaction(ReportPeriod period, UUID userId) {
        LocalDate month = period.month().atDay(1);
        ExpenseReport existing = this.reportRepository.findForUpdate(userId, month).orElse(null);
        ExpenseReportResponseDTO current = this.expenseReportService.report(period, userId);
        if (!current.hasData()) {
            throw new ConflictException("Não há lançamentos no mês para fechar");
        }
        ExpenseReport report = existing == null ? newReport(userId, month) : existing;
        report.setGeneratedAt(this.clock.instant());
        report.setRevisedAt(null);
        Saved saved = save(report, existing != null, current, Map.of());
        return new ClosingResult(existing == null, toResponse(saved.report(), saved.categories(), false, null));
    }

    /** Historico do usuario, do mes mais recente para o mais antigo (a ordenacao do cliente e ignorada). */
    @Transactional(readOnly = true)
    public Page<ExpenseReportClosingSummaryDTO> list(User user, Pageable pageable) {
        return this.reportRepository
                .findByUserIdOrderByReferenceMonthDesc(user.getId(),
                        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(ExpenseReportClosingSummaryDTO::new);
    }

    /** Valores salvos, comparados com o calculo atual; nada e gravado. */
    @Transactional(readOnly = true)
    public ExpenseReportClosingResponseDTO find(String month, User user) {
        ReportPeriod period = ReportPeriod.parse(month, this.clock);
        UUID userId = user.getId();
        ExpenseReport report = this.reportRepository
                .findByUserIdAndReferenceMonth(userId, period.month().atDay(1))
                .orElseThrow(() -> new NotFoundException("Fechamento não encontrado"));
        List<ExpenseReportCategory> categories =
                this.categoryRepository.findByReportIdAndUserId(report.getId(), userId);
        ExpenseReportResponseDTO current = this.expenseReportService.report(period, userId);
        boolean outdated = differs(report, categories, current);
        ExpenseReportTotalsDTO totals = outdated
                ? new ExpenseReportTotalsDTO(current.totalExpenses(), current.totalIncome(), current.balance(),
                        current.monthBudget())
                : null;
        return toResponse(report, categories, outdated, totals);
    }

    /**
     * Trabalho do job para um usuario: atualiza os fechamentos de {@code reviewFrom} em diante que mudaram e, se
     * {@code monthToClose} nao for nulo, cria o fechamento desse mes caso haja lancamentos e ele ainda nao exista.
     */
    @Transactional
    public ReviewResult closeAndReview(UUID userId, YearMonth monthToClose, YearMonth reviewFrom) {
        int revised = 0;
        for (ExpenseReport report : this.reportRepository.findForReview(userId, reviewFrom.atDay(1))) {
            if (revise(report, userId)) {
                revised++;
            }
        }
        boolean created = monthToClose != null && closeIfMissing(userId, monthToClose);
        return new ReviewResult(created ? 1 : 0, revised);
    }

    private boolean revise(ExpenseReport report, UUID userId) {
        ReportPeriod period = ReportPeriod.parse(YearMonth.from(report.getReferenceMonth()).toString(), this.clock);
        List<ExpenseReportCategory> categories =
                this.categoryRepository.findByReportIdAndUserId(report.getId(), userId);
        ExpenseReportResponseDTO current = this.expenseReportService.report(period, userId);
        if (!differs(report, categories, current)) {
            return false;
        }
        // A categoria que ja estava no fechamento mantem o nome da epoca.
        Map<CategoryKey, String> names = new HashMap<>();
        categories.forEach(c -> names.put(new CategoryKey(c.getKind(), c.getCategoryId()), c.getCategoryName()));
        report.setRevisedAt(this.clock.instant());
        save(report, true, current, names);
        return true;
    }

    private boolean closeIfMissing(UUID userId, YearMonth month) {
        if (this.reportRepository.existsByUserIdAndReferenceMonth(userId, month.atDay(1))) {
            return false;
        }
        ReportPeriod period = ReportPeriod.parse(month.toString(), this.clock);
        if (!this.transactionsRepository.existsByUserAndPeriod(userId, period.start(), period.end())) {
            return false;
        }
        ExpenseReport report = newReport(userId, month.atDay(1));
        report.setGeneratedAt(this.clock.instant());
        save(report, false, this.expenseReportService.report(period, userId), Map.of());
        return true;
    }

    private static ExpenseReport newReport(UUID userId, LocalDate month) {
        ExpenseReport report = new ExpenseReport();
        report.setUserId(userId);
        report.setReferenceMonth(month);
        return report;
    }

    private Saved save(ExpenseReport report, boolean replace, ExpenseReportResponseDTO current,
                       Map<CategoryKey, String> keptNames) {
        report.setTotalExpenses(current.totalExpenses());
        report.setTotalIncome(current.totalIncome());
        report.setTransfersTotal(current.transfersTotal());
        report.setInvestmentsTotal(current.investmentsTotal());
        report.setMonthBudget(current.monthBudget());
        report.setRuleVersion(RULE_VERSION);
        ExpenseReport saved = this.reportRepository.saveAndFlush(report);
        if (replace) {
            this.categoryRepository.deleteByReportIdAndUserId(saved.getId(), saved.getUserId());
        }
        List<ExpenseReportCategory> categories = new ArrayList<>();
        current.expenseCategories().forEach(c ->
                categories.add(newCategory(saved, ExpenseReportCategoryKind.EXPENSE, c, keptNames)));
        current.incomeCategories().forEach(c ->
                categories.add(newCategory(saved, ExpenseReportCategoryKind.INCOME, c, keptNames)));
        this.categoryRepository.saveAll(categories);
        return new Saved(saved, categories);
    }

    private static ExpenseReportCategory newCategory(ExpenseReport report, ExpenseReportCategoryKind kind,
                                                     ExpenseReportCategoryDTO source,
                                                     Map<CategoryKey, String> keptNames) {
        ExpenseReportCategory category = new ExpenseReportCategory();
        category.setReportId(report.getId());
        category.setUserId(report.getUserId());
        category.setCategoryId(source.categoryId());
        category.setCategoryName(keptNames.getOrDefault(new CategoryKey(kind, source.categoryId()),
                source.categoryName()));
        category.setKind(kind);
        category.setTotal(source.total());
        return category;
    }

    /** Compara totais, orcamento e categorias (tipo, id e valor); o nome da categoria nao conta. */
    private static boolean differs(ExpenseReport report, List<ExpenseReportCategory> categories,
                                   ExpenseReportResponseDTO current) {
        if (!sameAmount(report.getTotalExpenses(), current.totalExpenses())
                || !sameAmount(report.getTotalIncome(), current.totalIncome())
                || !sameAmount(report.getMonthBudget(), current.monthBudget())
                || categories.size() != current.expenseCategories().size() + current.incomeCategories().size()) {
            return true;
        }
        Map<CategoryKey, BigDecimal> totals = new HashMap<>();
        current.expenseCategories().forEach(c ->
                totals.put(new CategoryKey(ExpenseReportCategoryKind.EXPENSE, c.categoryId()), c.total()));
        current.incomeCategories().forEach(c ->
                totals.put(new CategoryKey(ExpenseReportCategoryKind.INCOME, c.categoryId()), c.total()));
        return categories.stream().anyMatch(c ->
                !sameAmount(c.getTotal(), totals.get(new CategoryKey(c.getKind(), c.getCategoryId()))));
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        return a == null || b == null ? a == b : a.compareTo(b) == 0;
    }

    private static ExpenseReportClosingResponseDTO toResponse(ExpenseReport report,
                                                              List<ExpenseReportCategory> categories,
                                                              boolean outdated,
                                                              ExpenseReportTotalsDTO currentTotals) {
        List<ExpenseReportCategoryDTO> expenses = categoriesOf(categories, ExpenseReportCategoryKind.EXPENSE);
        BigDecimal listedExpenses = expenses.stream()
                .map(ExpenseReportCategoryDTO::total)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalExpenses = MoneyUtil.scale(report.getTotalExpenses());
        BigDecimal totalIncome = MoneyUtil.scale(report.getTotalIncome());
        return new ExpenseReportClosingResponseDTO(
                YearMonth.from(report.getReferenceMonth()).toString(),
                totalExpenses,
                totalIncome,
                MoneyUtil.scale(totalIncome.subtract(totalExpenses)),
                report.getMonthBudget() == null ? null : MoneyUtil.scale(report.getMonthBudget()),
                MoneyUtil.scale(totalExpenses.subtract(listedExpenses)),
                MoneyUtil.scale(report.getTransfersTotal()),
                MoneyUtil.scale(report.getInvestmentsTotal()),
                expenses,
                categoriesOf(categories, ExpenseReportCategoryKind.INCOME),
                report.getRuleVersion(),
                report.getGeneratedAt(),
                report.getRevisedAt(),
                outdated,
                currentTotals);
    }

    /** Mesma ordenacao e percentual do resumo, a partir dos valores salvos. */
    private static List<ExpenseReportCategoryDTO> categoriesOf(List<ExpenseReportCategory> categories,
                                                               ExpenseReportCategoryKind kind) {
        Map<UUID, BigDecimal> amounts = new HashMap<>();
        Map<UUID, String> names = new HashMap<>();
        categories.stream().filter(c -> c.getKind() == kind).forEach(c -> {
            amounts.put(c.getCategoryId(), c.getTotal());
            names.put(c.getCategoryId(), c.getCategoryName());
        });
        return ExpenseReportService.categories(amounts, names);
    }
}
