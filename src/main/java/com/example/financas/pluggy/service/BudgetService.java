package com.example.financas.pluggy.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.pluggy.domain.dto.*;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.repository.spec.BudgetSpec;
import com.example.financas.pluggy.service.forecast.ForecastService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import com.example.financas.shared.metrics.JobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BudgetService {

    private static final Logger log = LoggerFactory.getLogger(BudgetService.class);
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR_FORMAT = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final BigDecimal MESES_MEDIA = BigDecimal.valueOf(3);

    private final UserRepository userRepository;
    private final BudgetRepository budgetRepository;
    private final TransactionsRepository transactionsRepository;
    private final ForecastService forecastService;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final int tamanhoLote;
    private final JobMetrics jobMetrics;

    public BudgetService(
            UserRepository userRepository,
            BudgetRepository budgetRepository,
            TransactionsRepository transactionsRepository,
            ForecastService forecastService,
            Clock clock,
            PlatformTransactionManager transactionManager,
            MeterRegistry meterRegistry,
            @Value("${financas.budget.batch-size:500}") int tamanhoLote){
        this.userRepository = userRepository;
        this.budgetRepository = budgetRepository;
        this.transactionsRepository = transactionsRepository;
        this.forecastService = forecastService;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.tamanhoLote = tamanhoLote;
        this.jobMetrics = new JobMetrics(meterRegistry);
    }

    /**
     * Job mensal: cada lote de usuarios roda em uma transacao propria. Este job percorre todos os usuarios e, por
     * usuario, pede o forecast do mes ao {@link ForecastService} (sem HTTP; grava/atualiza o forecast) e usa o total
     * como monthForecast. Por isso nao ha ForecastJob separado nem dependencia de horario entre jobs. Falha no
     * forecast de um usuario e registrada e o monthForecast dele fica 0.00; o lote segue.
     */
    @Scheduled(cron = "0 0 0 1 * ?", zone = "America/Sao_Paulo")
    public void createBudget() {
        YearMonth current = this.currentYearMonth();
        OffsetDateTime start = current.minusMonths(3).atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();
        OffsetDateTime end = current.atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();
        String monthYear = current.format(MONTH_YEAR_FORMAT);

        // Job sem usuario logado: contexto de sistema (ADR-010). O bloco abre antes; cada lote abre a propria transacao.
        jobMetrics.run("job.budget", "monthly", () -> SystemContext.run("job:budget-monthly", () -> {
            log.info("Job mensal de budgets iniciado: {}", monthYear);
            int total = 0;
            UUID lastId = null;
            List<User> users;

            do {
                users = this.userRepository.find(lastId, Pageable.ofSize(this.tamanhoLote));
                if (!users.isEmpty()) {
                    List<User> batch = users;
                    this.transactionTemplate.executeWithoutResult(status -> this.saveBudgets(batch, start, end, monthYear, current));
                    lastId = users.get(users.size() - 1).getId();
                    total += users.size();
                }
            } while (!users.isEmpty());
            log.info("Job mensal de budgets concluido: {} usuarios", total);
        }));
    }

    void saveBudgets(List<User> users, OffsetDateTime start, OffsetDateTime end, String monthYear, YearMonth month) {
        Map<UUID, CreateBudgetDTO> mediaByUser = new HashMap<>();
        for (CreateBudgetDTO dto : this.transactionsRepository.calculateMedia(start, end, users)) {
            mediaByUser.put(dto.user().getId(), dto);
        }

        List<UUID> userIds = users.stream().map(User::getId).toList();
        Map<UUID, Budget> existing = new HashMap<>();
        for (Budget b : this.budgetRepository.findByUserIdsAndMonthYear(userIds, monthYear)) {
            existing.put(b.getUser().getId(), b);
        }

        List<Budget> toSave = new ArrayList<>();
        for (User user : users) {
            CreateBudgetDTO media = mediaByUser.get(user.getId());
            Budget budget = existing.get(user.getId());
            if (budget == null) {
                budget = this.newZeroBudget(user, monthYear);
            }
            budget.setMonthForecast(this.forecastTotal(user, month));
            budget.setExpectedReturns(average(media == null ? null : media.expectedReturn()));
            toSave.add(budget);
        }

        this.budgetRepository.saveAll(toSave);
    }

    private BigDecimal forecastTotal(User user, YearMonth month) {
        try {
            return this.forecastService.generateTotalForUser(user.getId(), month)
                    .map(v -> v.setScale(2, RoundingMode.HALF_UP))
                    .orElse(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        } catch (RuntimeException e) {
            log.warn("Falha ao gerar forecast do usuario {}: {}", user.getId(), e.getClass().getSimpleName());
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
    }

    private BigDecimal average(BigDecimal total) {
        if (total == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return total.divide(MESES_MEDIA, 2, RoundingMode.HALF_UP);
    }

    private Budget newZeroBudget(User user, String monthYear) {
        Budget budget = new Budget();
        budget.setUser(user);
        budget.setMonthYear(monthYear);
        budget.setMonthForecast(BigDecimal.ZERO);
        budget.setMonthExpenses(BigDecimal.ZERO);
        budget.setExpectedReturns(BigDecimal.ZERO);
        return budget;
    }

    @Transactional
    public void createBudgetByUser(User user) {
        String nowMonthYear = this.generateYearMonth();

        if (this.budgetRepository.findBudgetByUserAndMonthYear(user.getId(), nowMonthYear).isPresent()) {
            return;
        }
        this.budgetRepository.save(this.newZeroBudget(user, nowMonthYear));
    }

    /**
     * Job diario: recalcula (sem acumular) as despesas do mes de "ontem", no intervalo
     * [1o dia do mes, hoje 00:00), em America/Sao_Paulo. Cada lote roda em transacao propria.
     */
    @Scheduled(cron = "0 0 1 * * ?", zone = "America/Sao_Paulo")
    public void updateBudget() {
        LocalDate today = LocalDate.now(this.clock.withZone(SAO_PAULO));
        LocalDate yesterday = today.minusDays(1);

        OffsetDateTime startDate = YearMonth.from(yesterday).atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();
        OffsetDateTime endDate = today.atStartOfDay(SAO_PAULO).toOffsetDateTime();
        String targetMonthYear = YearMonth.from(yesterday).format(MONTH_YEAR_FORMAT);

        jobMetrics.run("job.budget", "daily", () -> SystemContext.run("job:budget-daily", () -> {
            log.info("Job diario de budgets iniciado: {}", targetMonthYear);
            int total = 0;
            UUID lastId = null;
            List<UUID> users;

            do {
                users = this.userRepository.findAllIds(lastId, Pageable.ofSize(this.tamanhoLote));
                if (!users.isEmpty()) {
                    List<UUID> batch = users;
                    this.transactionTemplate.executeWithoutResult(
                            status -> this.updateExpenses(batch, targetMonthYear, startDate, endDate));
                    lastId = users.get(users.size() - 1);
                    total += users.size();
                }
            } while (!users.isEmpty());
            log.info("Job diario de budgets concluido: {} usuarios", total);
        }));
    }

    void updateExpenses(List<UUID> userIds, String monthYear, OffsetDateTime start, OffsetDateTime end) {
        Map<UUID, BigDecimal> expenses = new HashMap<>();
        for (UserExpenseDTO dto : this.transactionsRepository.sumExpensesByUser(userIds, start, end)) {
            expenses.put(dto.userId(), dto.total());
        }

        List<Budget> budgets = this.budgetRepository.findByUserIdsAndMonthYear(userIds, monthYear);
        for (Budget budget : budgets) {
            BigDecimal total = expenses.getOrDefault(budget.getUser().getId(), BigDecimal.ZERO);
            budget.setMonthExpenses(total.setScale(2, RoundingMode.HALF_UP));
        }
        this.budgetRepository.saveAll(budgets);
    }

    public BudgetResponseDTO defineBudget(DefineBudgetDTO data, User user) {
        UUID userId = user.getId();

        try {
            return this.transactionTemplate.execute(status -> this.defineBudgetInTransaction(userId, data));
        } catch (DataIntegrityViolationException e) {
            // corrida com o job ou o cadastro: reconsulta uma unica vez
            return this.transactionTemplate.execute(status -> this.defineBudgetInTransaction(userId, data));
        }
    }

    private BudgetResponseDTO defineBudgetInTransaction(UUID userId, DefineBudgetDTO data) {
        String monthYear = this.generateYearMonth();

        Budget budget = this.budgetRepository.findBudgetByUserAndMonthYear(userId, monthYear)
                .orElseGet(() -> {
                    User owner = this.userRepository.findById(userId)
                            .orElseThrow(() -> new NotFoundException("Not Found user"));
                    return this.newZeroBudget(owner, monthYear);
                });

        budget.setMonthBudget(data.budget());
        Budget saved = this.budgetRepository.saveAndFlush(budget);
        return new BudgetResponseDTO(saved);
    }

    public String generateYearMonth() {
        return this.currentYearMonth().format(MONTH_YEAR_FORMAT);
    }

    private YearMonth currentYearMonth() {
        return YearMonth.now(this.clock.withZone(SAO_PAULO));
    }

    @Transactional(readOnly = true)
    public Page<BudgetResponseDTO> findBudgets(BudgetFilterDTO data, User currentUser, Pageable pageable) {
        UUID userId = currentUser.getId();

        Specification<Budget> spec = Specification
                .where(BudgetSpec.hasUserId(userId))
                .and(BudgetSpec.hasMinMonthBudget(data.minMonthBudget()))
                .and(BudgetSpec.hasMaxMonthBudget(data.maxMonthBudget()))
                .and(BudgetSpec.hasMinMonthExpenses(data.minMonthExpenses()))
                .and(BudgetSpec.hasMaxMonthExpenses(data.maxMonthExpenses()))
                .and(BudgetSpec.hasMinMonthForecast(data.minMonthForecast()))
                .and(BudgetSpec.hasMaxMonthForecast(data.maxMonthForecast()))
                .and(BudgetSpec.hasMounthYear(data.monthYear()));

        return this.budgetRepository.findAll(spec, pageable).map(BudgetResponseDTO ::new);
    }

    @Transactional(readOnly = true)
    public BudgetResponseDTO findById(UUID id, User currentUser) {
        Budget budget = this.budgetRepository.findById(id)
                .filter(b -> b.getUser() != null && currentUser.getId().equals(b.getUser().getId()))
                .orElseThrow(() -> new NotFoundException("Not Found budget"));

        return new BudgetResponseDTO(budget);
    }

    @Transactional(readOnly = true)
    public List<Budget> find3LastMonthBudgets(User user) {
        LocalDateTime yearMonth = this.currentYearMonth().minusMonths(3)
                .atDay(1)
                .atStartOfDay();

        return this.budgetRepository.findBudgetByRangeAndUser(user, yearMonth);
    }
}
