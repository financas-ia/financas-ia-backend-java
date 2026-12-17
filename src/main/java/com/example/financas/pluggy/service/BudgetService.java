package com.example.financas.pluggy.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.exceptions.NotFoundException;
import com.example.financas.pluggy.domain.dto.*;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.repository.spec.BudgetSpec;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Service
public class BudgetService {

    private final UserRepository userRepository;
    private final BudgetRepository budgetRepository;
    private final TransactionsRepository transactionsRepository;
    private final AuthService authService;
    private static final int TAMANHO_LOTE = 500;

    public BudgetService(
            UserRepository userRepository,
            BudgetRepository budgetRepository,
            TransactionsRepository transactionsRepository,
            AuthService authService){
        this.userRepository = userRepository;
        this.budgetRepository = budgetRepository;
        this.transactionsRepository = transactionsRepository;
        this.authService = authService;
    }

    @Transactional
    @Scheduled(cron = "0 0 0 1 * ?", zone = "America/Sao_Paulo")
    public void createBudget() {
        UUID lastId = null;
        OffsetDateTime nowDate = OffsetDateTime.now().minusMonths(3);
        List<User> users;

        do {
            users = this.userRepository.find(lastId, Pageable.ofSize(TAMANHO_LOTE));
            if (!users.isEmpty()) {
                this.saveBudgets(users, nowDate);
                lastId = users.get(users.size() - 1).getId();
            }
        } while (!users.isEmpty());
    }

    @Transactional
    public void saveBudgets(List<User> users, OffsetDateTime date) {
        List<CreateBudgetDTO> budgets = this.transactionsRepository.calculateMedia(date, users);
        String nowMonthYear = this.generateYearMonth();

        List<Budget> newBudgets = budgets.stream()
                .map(t -> {
                    Budget budget = new Budget();
                    budget.setUser(t.user());
                    budget.setMonthForecast(t.amountMedia().divide(BigDecimal.valueOf(3), 2, RoundingMode.HALF_UP));
                    budget.setMonthYear(nowMonthYear);
                    budget.setMonthExpenses(BigDecimal.ZERO);
                    budget.setExpectedReturns(t.expectedReturn().divide(BigDecimal.valueOf(3), 2, RoundingMode.HALF_UP));

                    return budget;
                }).toList();

        this.budgetRepository.saveAll(newBudgets);
    }

    @Transactional
    public void createBudgetByUser(User user) {
        String nowMonthYear = this.generateYearMonth();

        Budget newBudget = new Budget();

        newBudget.setUser(user);
        newBudget.setMonthYear(nowMonthYear);
        newBudget.setMonthForecast(BigDecimal.ZERO);
        newBudget.setMonthExpenses(BigDecimal.ZERO);
        newBudget.setExpectedReturns(BigDecimal.ZERO);
        this.budgetRepository.save(newBudget);
    }

    @Transactional
    @Scheduled(cron = "0 0 1 * * ?", zone = "America/Sao_Paulo")
    public void updateBudget() {
        ZoneId zone = ZoneId.of("America/Sao_Paulo");

        OffsetDateTime today = OffsetDateTime.now(zone);
        OffsetDateTime tomorrow = today.minusDays(1);

        OffsetDateTime startDate = tomorrow.toLocalDate().atStartOfDay().atZone(zone).toOffsetDateTime();
        OffsetDateTime endDate = today.toLocalDate().atStartOfDay().atZone(zone).toOffsetDateTime();

        String targetMonthYear = String.format("%02d/%d", tomorrow.getMonthValue(), tomorrow.getYear());

        UUID lastId = null;
        List<UUID> users;

        do {
            users = this.userRepository.findAllIds(lastId, Pageable.ofSize(TAMANHO_LOTE));
            if (!users.isEmpty()) {
                this.budgetRepository.updateDayliExpensesForUsers(users, targetMonthYear, startDate, endDate);
                lastId = users.get(users.size() - 1);
            }
        } while (!users.isEmpty());
    }

    @Transactional
    public BudgetResponseDTO defineBudget(DefineBudgetDTO data, User user) {
        UUID userId = this.authService.validateUserAndDefineUserId(data.id(), user);

        String nowMonthYear = this.generateYearMonth();

        Budget budget = this.budgetRepository.findBudgetByUserAndMonthYear(userId, nowMonthYear);

        if (budget == null) {
            throw new NotFoundException("Not Found budget");
        }

        budget.setMonthBudget(data.budget());
        Budget newBudget = this.budgetRepository.save(budget);
        return new BudgetResponseDTO(newBudget);
    }

    public String generateYearMonth() {
        YearMonth monthYear = YearMonth.now();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM/yyyy");
        return monthYear.format(formatter);
    }

    @Transactional(readOnly = true)
    public Page<BudgetResponseDTO> findBudgets(BudgetFilterDTO data, User currentUser, Pageable pageable) {
        UUID userId = this.authService.validateUserAndDefineUserId(data.userId(), currentUser);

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
        LocalDateTime yearMonth = YearMonth.now().minusMonths(3)
                .atDay(1)
                .atStartOfDay();

        return this.budgetRepository.findBudgetByRangeAndUser(user, yearMonth);
    }
}
