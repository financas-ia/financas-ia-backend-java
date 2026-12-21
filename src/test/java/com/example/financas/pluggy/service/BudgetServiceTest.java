package com.example.financas.pluggy.service;

import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.pluggy.domain.dto.BudgetFilterDTO;
import com.example.financas.pluggy.domain.dto.BudgetResponseDTO;
import com.example.financas.pluggy.domain.dto.CreateBudgetDTO;
import com.example.financas.pluggy.domain.dto.DefineBudgetDTO;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.service.forecast.ForecastService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import com.example.financas.pluggy.domain.dto.UserExpenseDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.PlatformTransactionManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ExtendWith(MockitoExtension.class)
public class BudgetServiceTest {

    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    @Mock
    private UserRepository userRepository;

    @Mock
    private TransactionsRepository transactionsRepository;

    @Mock
    private BudgetRepository budgetRepository;

    @Mock
    private ForecastService forecastService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Captor
    private ArgumentCaptor<List<Budget>> budgetCaptor;

    private final io.micrometer.core.instrument.simple.SimpleMeterRegistry meters =
            new io.micrometer.core.instrument.simple.SimpleMeterRegistry();

    private BudgetService budgetService;

    @BeforeEach
    void setUp() {
        budgetService = serviceAt("2026-03-15T12:00:00Z");
    }

    private BudgetService serviceAt(String instant) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        return new BudgetService(userRepository, budgetRepository, transactionsRepository,
                forecastService, clock, transactionManager, meters, 500);
    }

    private User userWithId(UUID id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    private Budget budgetOfUser(User user, String monthYear) {
        Budget budget = new Budget();
        budget.setUser(user);
        budget.setMonthYear(monthYear);
        budget.setMonthForecast(BigDecimal.ZERO);
        budget.setMonthExpenses(BigDecimal.ZERO);
        budget.setExpectedReturns(BigDecimal.ZERO);
        return budget;
    }

    @Test
    void createBudget_usersWithForecast_usesForecastTotalAsMonthForecast() {
        User user1 = userWithId(UUID.randomUUID());
        User user2 = userWithId(UUID.randomUUID());
        List<User> firstList = List.of(user1, user2);

        when(userRepository.find(eq(null), any(Pageable.class))).thenReturn(firstList);
        when(userRepository.find(eq(user2.getId()), any(Pageable.class))).thenReturn(List.of());
        when(transactionsRepository.calculateMedia(any(OffsetDateTime.class), any(OffsetDateTime.class), eq(firstList)))
                .thenReturn(List.of(
                        new CreateBudgetDTO(user1, new BigDecimal("180.00"), new BigDecimal("1500.00")),
                        new CreateBudgetDTO(user2, new BigDecimal("300.00"), new BigDecimal("1500.00"))));
        when(budgetRepository.findByUserIdsAndMonthYear(anyList(), eq("03/2026"))).thenReturn(List.of());
        when(forecastService.generateTotalForUser(user1.getId(), YearMonth.of(2026, 3)))
                .thenReturn(Optional.of(new BigDecimal("60.5")));
        when(forecastService.generateTotalForUser(user2.getId(), YearMonth.of(2026, 3)))
                .thenThrow(new IllegalStateException("boom"));

        budgetService.createBudget();

        verify(budgetRepository).saveAll(budgetCaptor.capture());
        List<Budget> saved = budgetCaptor.getValue();
        assertEquals(2, saved.size());
        assertEquals(user1, saved.get(0).getUser());
        assertEquals(new BigDecimal("60.50"), saved.get(0).getMonthForecast());
        assertEquals(new BigDecimal("500.00"), saved.get(0).getExpectedReturns());
        assertEquals(BigDecimal.ZERO, saved.get(0).getMonthExpenses());
        assertEquals("03/2026", saved.get(0).getMonthYear());
        // falha isolada: o outro usuario segue com 0.00
        assertEquals(new BigDecimal("0.00"), saved.get(1).getMonthForecast());
    }

    @Test
    void createBudget_calculatesPeriodOfThreeClosedMonthsInSaoPaulo() {
        List<User> users = List.of(userWithId(UUID.randomUUID()));
        when(userRepository.find(eq(null), any(Pageable.class))).thenReturn(users);
        when(userRepository.find(eq(users.get(0).getId()), any(Pageable.class))).thenReturn(List.of());
        when(transactionsRepository.calculateMedia(any(), any(), anyList())).thenReturn(List.of());

        budgetService.createBudget();

        ArgumentCaptor<OffsetDateTime> start = ArgumentCaptor.forClass(OffsetDateTime.class);
        ArgumentCaptor<OffsetDateTime> end = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(transactionsRepository).calculateMedia(start.capture(), end.capture(), anyList());
        assertEquals(LocalDate.of(2025, 12, 1).atStartOfDay(SP).toInstant(), start.getValue().toInstant());
        assertEquals(LocalDate.of(2026, 3, 1).atStartOfDay(SP).toInstant(), end.getValue().toInstant());
    }

    @Test
    void createBudget_noUsers_doesNotSave() {
        when(userRepository.find(eq(null), any(Pageable.class))).thenReturn(List.of());

        budgetService.createBudget();

        verify(userRepository).find(any(), any(Pageable.class));
        verify(budgetRepository, times(0)).saveAll(any());
    }

    @Test
    void createBudget_usersWithoutTransactions_createsZeroedBudgets() {
        User user1 = userWithId(UUID.randomUUID());
        User user2 = userWithId(UUID.randomUUID());
        when(userRepository.find(eq(null), any(Pageable.class))).thenReturn(List.of(user1, user2));
        when(userRepository.find(eq(user2.getId()), any(Pageable.class))).thenReturn(List.of());
        when(transactionsRepository.calculateMedia(any(), any(), anyList())).thenReturn(List.of());
        when(budgetRepository.findByUserIdsAndMonthYear(anyList(), eq("03/2026"))).thenReturn(List.of());

        budgetService.createBudget();

        verify(budgetRepository, times(1)).saveAll(budgetCaptor.capture());
        List<Budget> saved = budgetCaptor.getValue();
        assertEquals(2, saved.size());
        for (Budget b : saved) {
            assertEquals(new BigDecimal("0.00"), b.getMonthForecast());
            assertEquals(new BigDecimal("0.00"), b.getExpectedReturns());
            assertEquals(BigDecimal.ZERO, b.getMonthExpenses());
        }
        assertEquals(user1, saved.get(0).getUser());
        assertEquals(user2, saved.get(1).getUser());
    }

    @Test
    void createBudget_existingBudget_updatesInsteadOfDuplicating() {
        User user = userWithId(UUID.randomUUID());
        Budget existing = budgetOfUser(user, "03/2026");
        existing.setMonthExpenses(new BigDecimal("42.00"));
        when(userRepository.find(eq(null), any(Pageable.class))).thenReturn(List.of(user));
        when(userRepository.find(eq(user.getId()), any(Pageable.class))).thenReturn(List.of());
        when(transactionsRepository.calculateMedia(any(), any(), anyList()))
                .thenReturn(List.of(new CreateBudgetDTO(user, new BigDecimal("90.00"), new BigDecimal("30.00"))));
        when(budgetRepository.findByUserIdsAndMonthYear(anyList(), eq("03/2026"))).thenReturn(List.of(existing));
        when(forecastService.generateTotalForUser(user.getId(), YearMonth.of(2026, 3)))
                .thenReturn(Optional.of(new BigDecimal("30.00")));

        budgetService.createBudget();

        verify(budgetRepository).saveAll(budgetCaptor.capture());
        List<Budget> saved = budgetCaptor.getValue();
        assertEquals(1, saved.size());
        assertSame(existing, saved.get(0));
        assertEquals(new BigDecimal("30.00"), existing.getMonthForecast());
        assertEquals(new BigDecimal("10.00"), existing.getExpectedReturns());
        assertEquals(new BigDecimal("42.00"), existing.getMonthExpenses());
    }

    @Test
    void generateYearMonth_instantAfterMidnightUtcBeforeSaoPaulo_returnsPreviousMonth() {
        BudgetService service = serviceAt("2026-01-01T02:00:00Z");

        assertEquals("12/2025", service.generateYearMonth());
    }

    @Test
    void createBudgetByUser_withoutBudget_createsZeroedBudget() {
        User user = userWithId(UUID.randomUUID());
        when(budgetRepository.findBudgetByUserAndMonthYear(user.getId(), "03/2026")).thenReturn(Optional.empty());

        budgetService.createBudgetByUser(user);

        ArgumentCaptor<Budget> captor = ArgumentCaptor.forClass(Budget.class);
        verify(budgetRepository).save(captor.capture());
        assertEquals("03/2026", captor.getValue().getMonthYear());
        assertEquals(BigDecimal.ZERO, captor.getValue().getMonthForecast());
    }

    @Test
    void createBudgetByUser_withExistingBudget_doesNotDuplicate() {
        User user = userWithId(UUID.randomUUID());
        when(budgetRepository.findBudgetByUserAndMonthYear(user.getId(), "03/2026"))
                .thenReturn(Optional.of(budgetOfUser(user, "03/2026")));

        budgetService.createBudgetByUser(user);

        verify(budgetRepository, times(0)).save(any());
    }

    @Test
    void updateBudget_runsTwice_recalculatesWithoutAccumulating() {
        User user = userWithId(UUID.randomUUID());
        Budget budget = budgetOfUser(user, "03/2026");
        List<UUID> ids = List.of(user.getId());
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenReturn(ids);
        when(userRepository.findAllIds(eq(user.getId()), any(Pageable.class))).thenReturn(List.of());
        when(transactionsRepository.sumExpensesByUser(eq(ids), any(), any()))
                .thenReturn(List.of(new UserExpenseDTO(user.getId(), new BigDecimal("150.5"))));
        when(budgetRepository.findByUserIdsAndMonthYear(eq(ids), eq("03/2026"))).thenReturn(List.of(budget));

        budgetService.updateBudget();
        assertEquals(new BigDecimal("150.50"), budget.getMonthExpenses());

        budgetService.updateBudget();
        assertEquals(new BigDecimal("150.50"), budget.getMonthExpenses());
    }

    @Test
    void updateBudget_runsInSystemContextWithDailyReason() {
        java.util.concurrent.atomic.AtomicReference<com.example.financas.config.db.DbContext.Resolved> seen =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenAnswer(inv -> {
            seen.set(com.example.financas.config.db.DbContext.resolve().orElse(null));
            return List.of();
        });

        budgetService.updateBudget();

        assertNotNull(seen.get());
        assertTrue(seen.get().system());
        assertEquals("job:budget-daily", seen.get().reason());
    }

    @Test
    void createBudget_runsInSystemContextWithMonthlyReason() {
        java.util.concurrent.atomic.AtomicReference<com.example.financas.config.db.DbContext.Resolved> seen =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(userRepository.find(eq(null), any(Pageable.class))).thenAnswer(inv -> {
            seen.set(com.example.financas.config.db.DbContext.resolve().orElse(null));
            return List.of();
        });

        budgetService.createBudget();

        assertNotNull(seen.get());
        assertTrue(seen.get().system());
        assertEquals("job:budget-monthly", seen.get().reason());
    }

    @Test
    void createBudget_success_recordsTimerAndSuccessCounter() {
        when(userRepository.find(eq(null), any(Pageable.class))).thenReturn(List.of());

        budgetService.createBudget();

        assertEquals(1, meters.get("job.budget").tag("job", "monthly").timer().count());
        assertEquals(1.0, meters.get("job.budget.runs").tag("job", "monthly").tag("outcome", "success").counter().count());
        assertNull(org.slf4j.MDC.get("correlationId"));
    }

    @Test
    void createBudget_jobThrows_recordsFailureAndRethrows() {
        when(userRepository.find(eq(null), any(Pageable.class))).thenThrow(new IllegalStateException("db"));

        assertThrows(IllegalStateException.class, () -> budgetService.createBudget());

        assertEquals(1.0, meters.get("job.budget.runs").tag("job", "monthly").tag("outcome", "failure").counter().count());
        assertEquals(1, meters.get("job.budget").tag("job", "monthly").timer().count());
    }

    @Test
    void updateBudget_success_recordsDailyMetrics() {
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenReturn(List.of());

        budgetService.updateBudget();

        assertEquals(1, meters.get("job.budget").tag("job", "daily").timer().count());
        assertEquals(1.0, meters.get("job.budget.runs").tag("job", "daily").tag("outcome", "success").counter().count());
        meters.getMeters().forEach(m -> m.getId().getTags().forEach(t ->
                assertTrue(java.util.Set.of("job", "outcome").contains(t.getKey()), t.getKey())));
    }

    @Test
    void updateBudget_userWithoutExpenses_setsZero() {
        User user = userWithId(UUID.randomUUID());
        Budget budget = budgetOfUser(user, "03/2026");
        budget.setMonthExpenses(new BigDecimal("99.00"));
        List<UUID> ids = List.of(user.getId());
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenReturn(ids);
        when(userRepository.findAllIds(eq(user.getId()), any(Pageable.class))).thenReturn(List.of());
        when(transactionsRepository.sumExpensesByUser(eq(ids), any(), any())).thenReturn(List.of());
        when(budgetRepository.findByUserIdsAndMonthYear(eq(ids), eq("03/2026"))).thenReturn(List.of(budget));

        budgetService.updateBudget();

        assertEquals(new BigDecimal("0.00"), budget.getMonthExpenses());
    }

    @Test
    void updateBudget_firstDayOfMonth_closesPreviousMonthUntilTodayMidnight() {
        // 2026-04-01 04:00Z = 01:00 em Sao Paulo
        BudgetService service = serviceAt("2026-04-01T04:00:00Z");
        List<UUID> ids = List.of(UUID.randomUUID());
        when(userRepository.findAllIds(eq(null), any(Pageable.class))).thenReturn(ids);
        when(userRepository.findAllIds(eq(ids.get(0)), any(Pageable.class))).thenReturn(List.of());
        when(transactionsRepository.sumExpensesByUser(eq(ids), any(), any())).thenReturn(List.of());
        when(budgetRepository.findByUserIdsAndMonthYear(eq(ids), eq("03/2026"))).thenReturn(List.of());

        service.updateBudget();

        ArgumentCaptor<OffsetDateTime> start = ArgumentCaptor.forClass(OffsetDateTime.class);
        ArgumentCaptor<OffsetDateTime> end = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(transactionsRepository).sumExpensesByUser(eq(ids), start.capture(), end.capture());
        assertEquals(LocalDate.of(2026, 3, 1).atStartOfDay(SP).toInstant(), start.getValue().toInstant());
        assertEquals(LocalDate.of(2026, 4, 1).atStartOfDay(SP).toInstant(), end.getValue().toInstant());
    }

    @Test
    void defineBudget_existingBudget_setsMonthBudget() {
        UUID userId = UUID.randomUUID();
        User user = userWithId(userId);
        DefineBudgetDTO defineBudget = new DefineBudgetDTO(new BigDecimal("500.00"));
        Budget budget = budgetOfUser(user, "03/2026");
        when(budgetRepository.findBudgetByUserAndMonthYear(userId, "03/2026")).thenReturn(Optional.of(budget));
        when(budgetRepository.saveAndFlush(budget)).thenReturn(budget);

        BudgetResponseDTO result = budgetService.defineBudget(defineBudget, user);

        assertEquals(new BigDecimal("500.00"), result.monthBudget());
    }

    @Test
    void defineBudget_withoutBudget_createsOnDemand() {
        UUID userId = UUID.randomUUID();
        User user = userWithId(userId);
        DefineBudgetDTO defineBudget = new DefineBudgetDTO(new BigDecimal("500.00"));
        when(budgetRepository.findBudgetByUserAndMonthYear(userId, "03/2026")).thenReturn(Optional.empty());
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(budgetRepository.saveAndFlush(any(Budget.class))).thenAnswer(i -> i.getArgument(0));

        BudgetResponseDTO result = budgetService.defineBudget(defineBudget, user);

        assertEquals(new BigDecimal("500.00"), result.monthBudget());
        assertEquals("03/2026", result.monthYear());
        assertEquals(BigDecimal.ZERO, result.monthExpenses());
    }

    @Test
    void defineBudget_raceOnCreate_retriesOnceAndUpdatesExisting() {
        UUID userId = UUID.randomUUID();
        User user = userWithId(userId);
        DefineBudgetDTO defineBudget = new DefineBudgetDTO(new BigDecimal("500.00"));
        Budget created = budgetOfUser(user, "03/2026");
        when(budgetRepository.findBudgetByUserAndMonthYear(userId, "03/2026"))
                .thenReturn(Optional.empty(), Optional.of(created));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(budgetRepository.saveAndFlush(any(Budget.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"))
                .thenAnswer(i -> i.getArgument(0));

        BudgetResponseDTO result = budgetService.defineBudget(defineBudget, user);

        assertEquals(new BigDecimal("500.00"), result.monthBudget());
        verify(budgetRepository, times(2)).saveAndFlush(any(Budget.class));
    }

    @Test
    void defineBudget_raceKeepsFailing_propagatesException() {
        UUID userId = UUID.randomUUID();
        User user = userWithId(userId);
        DefineBudgetDTO defineBudget = new DefineBudgetDTO(new BigDecimal("500.00"));
        when(budgetRepository.findBudgetByUserAndMonthYear(userId, "03/2026")).thenReturn(Optional.empty());
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(budgetRepository.saveAndFlush(any(Budget.class))).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThrows(DataIntegrityViolationException.class, () -> budgetService.defineBudget(defineBudget, user));
        verify(budgetRepository, times(2)).saveAndFlush(any(Budget.class));
    }

    @Test
    void defineBudget_userMissing_throwsNotFound() {
        UUID userId = UUID.randomUUID();
        User user = userWithId(userId);
        DefineBudgetDTO defineBudget = new DefineBudgetDTO(new BigDecimal("500.00"));
        when(budgetRepository.findBudgetByUserAndMonthYear(userId, "03/2026")).thenReturn(Optional.empty());
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> budgetService.defineBudget(defineBudget, user));
    }

    @Test
    void shouldFindBudgetsSuccessfully() {
        UUID userId = UUID.randomUUID();
        User currentUser = new User();
        currentUser.setId(userId);

        BudgetFilterDTO filterDTO = new BudgetFilterDTO(
                new BigDecimal("100.00"),
                new BigDecimal("1000.00"),
                null, null, null, null,
                "08/2026"
        );

        Pageable pageable = PageRequest.of(0, 10);
        Budget budgetMock = new Budget();
        budgetMock.setId(UUID.randomUUID());
        budgetMock.setUser(currentUser);
        budgetMock.setMonthYear("08/2026");

        Page<Budget> pageMock = new PageImpl<>(List.of(budgetMock), pageable, 1);

        when(budgetRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(pageMock);

        Page<BudgetResponseDTO> responsePage = budgetService.findBudgets(filterDTO, currentUser, pageable);

        assertNotNull(responsePage);
        assertEquals(1, responsePage.getTotalElements());

        BudgetResponseDTO dto = responsePage.getContent().get(0);
        assertEquals(budgetMock.getId(), dto.id());
        assertEquals(budgetMock.getMonthBudget(), dto.monthBudget());
        assertEquals("08/2026", dto.monthYear());

        verify(budgetRepository, times(1)).findAll(any(Specification.class), eq(pageable));
    }

    @Test
    void shouldNotFindBudgets() {
        UUID userId = UUID.randomUUID();
        User currentUser = new User();
        currentUser.setId(userId);

        BudgetFilterDTO filterDTO = new BudgetFilterDTO(
                new BigDecimal("100.00"),
                new BigDecimal("1000.00"),
                null, null, null, null,
                "08/2026"
        );

        Pageable pageable = PageRequest.of(0, 10);

        Page<Budget> pageMock = new PageImpl<>(List.of(), pageable, 0);

        when(budgetRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(pageMock);

        Page<BudgetResponseDTO> responsePage = budgetService.findBudgets(filterDTO, currentUser, pageable);

        assertNotNull(responsePage);
        assertTrue(responsePage.isEmpty());
        assertEquals(0, responsePage.getTotalElements());
    }

    private Budget budgetOf(UUID id, User owner) {
        Budget budget = new Budget();
        budget.setId(id);
        budget.setUser(owner);
        budget.setMonthYear("03/2026");
        return budget;
    }

    @Test
    void findById_owner_returnsBudget() {
        User owner = new User();
        owner.setId(UUID.randomUUID());
        UUID budgetId = UUID.randomUUID();
        when(budgetRepository.findById(budgetId)).thenReturn(java.util.Optional.of(budgetOf(budgetId, owner)));

        BudgetResponseDTO result = budgetService.findById(budgetId, owner);

        assertEquals(budgetId, result.id());
    }

    @Test
    void findById_otherUser_throwsNotFound() {
        User owner = new User();
        owner.setId(UUID.randomUUID());
        User other = new User();
        other.setId(UUID.randomUUID());
        UUID budgetId = UUID.randomUUID();
        when(budgetRepository.findById(budgetId)).thenReturn(java.util.Optional.of(budgetOf(budgetId, owner)));

        assertThrows(NotFoundException.class, () -> budgetService.findById(budgetId, other));
    }

    @Test
    void findById_admin_throwsNotFound() {
        User owner = new User();
        owner.setId(UUID.randomUUID());
        User admin = new User();
        admin.setId(UUID.randomUUID());
        admin.setRole(com.example.financas.user.domain.enums.RoleUser.ADMIN);
        UUID budgetId = UUID.randomUUID();
        when(budgetRepository.findById(budgetId)).thenReturn(java.util.Optional.of(budgetOf(budgetId, owner)));

        assertThrows(NotFoundException.class, () -> budgetService.findById(budgetId, admin));
    }

    @Test
    void findById_missing_throwsNotFound() {
        User user = new User();
        user.setId(UUID.randomUUID());
        UUID budgetId = UUID.randomUUID();
        when(budgetRepository.findById(budgetId)).thenReturn(java.util.Optional.empty());

        assertThrows(NotFoundException.class, () -> budgetService.findById(budgetId, user));
    }
}
