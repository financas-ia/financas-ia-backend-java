package com.example.financas.pluggy.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.exceptions.NotFoundException;
import com.example.financas.pluggy.domain.dto.BudgetFilterDTO;
import com.example.financas.pluggy.domain.dto.BudgetResponseDTO;
import com.example.financas.pluggy.domain.dto.CreateBudgetDTO;
import com.example.financas.pluggy.domain.dto.DefineBudgetDTO;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import net.bytebuddy.asm.Advice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;


import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@ExtendWith(MockitoExtension.class)
public class BudgetServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private BudgetService budgetService;

    @Mock
    private TransactionsRepository transactionsRepository;

    @Mock
    private BudgetRepository budgetRepository;

    @Mock
    private AuthService authService;


    @Captor
    private ArgumentCaptor<List<Budget>> budgetCaptor;

    @Test
    void createSucessfullyBudgets() {
        YearMonth monthYear = YearMonth.now();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM/yyyy");
        String nowMonthYear = monthYear.format(formatter);
        UUID idUser1 = UUID.randomUUID();
        UUID idUser2 = UUID.randomUUID();

        User user1 = new User();
        user1.setId(idUser1);

        User user2 = new User();
        user2.setId(idUser2);

        List<User> firstList = List.of(user1, user2);

        when(userRepository.find(eq(null), any(Pageable.class)))
                .thenReturn(firstList);
        when(userRepository.find(eq(idUser2), any(Pageable.class)))
                .thenReturn(List.of());

        CreateBudgetDTO dtoUser1 = new CreateBudgetDTO(user1, new BigDecimal("300.00"), new BigDecimal("1500.00"));
        CreateBudgetDTO dtoUser2 = new CreateBudgetDTO(user2, new BigDecimal("300.00"), new BigDecimal("1500.00"));

        when(transactionsRepository.calculateMedia(any(OffsetDateTime.class), eq(firstList)))
                .thenReturn(List.of(dtoUser1, dtoUser2));


        budgetService.createBudget();

        verify(userRepository, times(2)).find(any(), any(Pageable.class));
        verify(budgetRepository).saveAll(budgetCaptor.capture());
        List<Budget> capturedBudgets = budgetCaptor.getValue();
        assertEquals(2, capturedBudgets.size());

        assertEquals(user1, capturedBudgets.get(0).getUser());
        assertEquals(new BigDecimal("100.00"), capturedBudgets.get(0).getMonthForecast());
        assertEquals(new BigDecimal("500.00"), capturedBudgets.get(0).getExpectedReturns());
        assertEquals(nowMonthYear, capturedBudgets.get(0).getMonthYear());

        assertEquals(user2, capturedBudgets.get(1).getUser());
        assertEquals(new BigDecimal("100.00"), capturedBudgets.get(1).getMonthForecast());
        assertEquals(new BigDecimal("500.00"), capturedBudgets.get(1).getExpectedReturns());
        assertEquals(nowMonthYear, capturedBudgets.get(1).getMonthYear());
    }

    @Test
    void noUsers() {
        when(userRepository.find(eq(null), any(Pageable.class)))
                .thenReturn(List.of());

        budgetService.createBudget();

        verify(userRepository).find(any(), any(Pageable.class));
        verify(budgetRepository, times(0)).saveAll(any());
    }

    @Test
    void usersWithoutTransactions() {
        UUID idUser1 = UUID.randomUUID();
        UUID idUser2 = UUID.randomUUID();

        User user1 = new User();
        user1.setId(idUser1);

        User user2 = new User();
        user2.setId(idUser2);

        when(userRepository.find(eq(null), any(Pageable.class)))
                .thenReturn(List.of(user1, user2));

        when(userRepository.find(eq(idUser2), any(Pageable.class)))
                .thenReturn(List.of());

        CreateBudgetDTO dtoUser1 = new CreateBudgetDTO(user1, BigDecimal.ZERO, BigDecimal.ZERO);
        CreateBudgetDTO dtoUser2 = new CreateBudgetDTO(user2, BigDecimal.ZERO, BigDecimal.ZERO);

        when(transactionsRepository.calculateMedia(any(OffsetDateTime.class), eq(List.of(user1, user2))))
                .thenReturn(List.of(dtoUser1, dtoUser2));

        budgetService.createBudget();

        verify(budgetRepository).saveAll(budgetCaptor.capture());
        List<Budget> capturedBudgets = budgetCaptor.getValue();
        verify(budgetRepository, times(1)).saveAll(any());
        assertEquals(2, capturedBudgets.size());
        assertEquals(user1, capturedBudgets.get(0).getUser());
        assertEquals(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), capturedBudgets.get(0).getMonthForecast());
        assertEquals(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), capturedBudgets.get(0).getExpectedReturns());
        assertEquals(user2, capturedBudgets.get(1).getUser());
        assertEquals(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), capturedBudgets.get(1).getMonthForecast());
        assertEquals(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), capturedBudgets.get(1).getExpectedReturns());

    }

    @Test
    void updateExpenses() {
        UUID idUser1 = UUID.randomUUID();
        UUID idUser2 = UUID.randomUUID();
        List<UUID> userIds = List.of(idUser1, idUser2);

        when(userRepository.findAllIds(eq(null), any(Pageable.class)))
                .thenReturn(userIds);
        when(userRepository.findAllIds(eq(idUser2), any(Pageable.class)))
                .thenReturn(List.of());

        ArgumentCaptor<List<UUID>> usersIdsCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> monthYearCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<OffsetDateTime> startDateCaptor = ArgumentCaptor.forClass(OffsetDateTime.class);
        ArgumentCaptor<OffsetDateTime> endDateCaptor = ArgumentCaptor.forClass(OffsetDateTime.class);

        budgetService.updateBudget();

        verify(userRepository, times(2)).findAllIds(any(), any(Pageable.class));

        verify(budgetRepository, times(1)).updateDayliExpensesForUsers(
                usersIdsCaptor.capture(),
                monthYearCaptor.capture(),
                startDateCaptor.capture(),
                endDateCaptor.capture()
        );

        assertEquals(userIds, usersIdsCaptor.getValue());

        OffsetDateTime startDate = startDateCaptor.getValue();
        OffsetDateTime endDate = endDateCaptor.getValue();

        assertEquals(0, startDate.getHour());
        assertEquals(0, startDate.getMinute());
        assertEquals(0, endDate.getHour());
        assertEquals(0, endDate.getMinute());

        assertEquals(startDate.plusDays(1).toLocalDate(), endDate.toLocalDate());
    }

    @Test
    void defineBudgetSuceffuly() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        DefineBudgetDTO defineBudget = new DefineBudgetDTO(userId, new BigDecimal("500.00"));

        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        when(budgetRepository.findBudgetByUserAndMonthYear(eq(userId), any(String.class)))
                .thenReturn(budget);

        when(authService.validateUserAndDefineUserId(eq(userId), eq(user)))
                .thenReturn(userId);

        when(budgetRepository.save(eq(budget)))
                .thenReturn(budget);

        ArgumentCaptor<Budget> budgetCaptor = ArgumentCaptor.forClass(Budget.class);

        budgetService.defineBudget(defineBudget, user);

        verify(budgetRepository).save(budgetCaptor.capture());
        Budget savedBudget = budgetCaptor.getValue();
        assertEquals(new BigDecimal("500.00"), savedBudget.getMonthBudget());
    }

    @Test
    void notFoundBudget() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        DefineBudgetDTO defineBudget = new DefineBudgetDTO(userId, new BigDecimal("500.00"));

        when(authService.validateUserAndDefineUserId(eq(userId), eq(user)))
                .thenReturn(userId);


        when(budgetRepository.findBudgetByUserAndMonthYear(eq(userId), any(String.class)))
                .thenReturn(null);

        NotFoundException exception = assertThrows(
                NotFoundException.class,
                () -> budgetService.defineBudget(defineBudget, user)
        );
    }

    @Test
    void shouldFindBudgetsSuccessfully() {
        UUID userId = UUID.randomUUID();
        User currentUser = new User();
        currentUser.setId(userId);

        BudgetFilterDTO filterDTO = new BudgetFilterDTO(
                userId,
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

        when(authService.validateUserAndDefineUserId(eq(filterDTO.userId()), eq(currentUser)))
                .thenReturn(userId);

        when(budgetRepository.findAll(any(Specification.class), eq(pageable)))
                .thenReturn(pageMock);

        Page<BudgetResponseDTO> responsePage = budgetService.findBudgets(filterDTO, currentUser, pageable);

        assertNotNull(responsePage);
        assertEquals(1, responsePage.getTotalElements());

        BudgetResponseDTO dto = responsePage.getContent().get(0);
        assertEquals(budgetMock.getId(), dto.id());
        assertEquals(budgetMock.getMonthBudget(), dto.monthBudget());
        assertEquals("08/2026", dto.monthYear());

        verify(authService, times(1)).validateUserAndDefineUserId(eq(filterDTO.userId()), eq(currentUser));
        verify(budgetRepository, times(1)).findAll(any(Specification.class), eq(pageable));
    }

    @Test
    void shouldNotFindBudgets() {
        UUID userId = UUID.randomUUID();
        User currentUser = new User();
        currentUser.setId(userId);

        BudgetFilterDTO filterDTO = new BudgetFilterDTO(
                userId,
                new BigDecimal("100.00"),
                new BigDecimal("1000.00"),
                null, null, null, null,
                "08/2026"
        );

        Pageable pageable = PageRequest.of(0, 10);

        Page<Budget> pageMock = new PageImpl<>(List.of(), pageable, 0);

        when(authService.validateUserAndDefineUserId(eq(filterDTO.userId()), eq(currentUser)))
                .thenReturn(userId);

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
