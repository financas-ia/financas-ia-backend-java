package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.repository.spec.BudgetSpec;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@ActiveProfiles("test")
class BudgetRepositoryTest {

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private UserRepository userRepository;

    private User userA;
    private User userB;

    @BeforeEach
    void setUp() {
        userA = saveUser("a@test.com", "11111111111");
        userB = saveUser("b@test.com", "22222222222");
    }

    private User saveUser(String email, String cpf) {
        User user = new User();
        user.setCpf(cpf);
        user.setEmail(email);
        user.setName("User " + email);
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        return userRepository.saveAndFlush(user);
    }

    private Budget newBudget(User user, String monthYear) {
        Budget budget = new Budget();
        budget.setUser(user);
        budget.setMonthYear(monthYear);
        budget.setMonthForecast(BigDecimal.ZERO);
        budget.setMonthExpenses(BigDecimal.ZERO);
        budget.setExpectedReturns(BigDecimal.ZERO);
        return budget;
    }

    @Test
    void findBudgetByUserAndMonthYear_noBudgets_returnsEmpty() {
        Optional<Budget> result = budgetRepository.findBudgetByUserAndMonthYear(userA.getId(), "03/2026");

        assertTrue(result.isEmpty());
    }

    @Test
    void findBudgetByUserAndMonthYear_existingBudget_returnsIt() {
        budgetRepository.saveAndFlush(newBudget(userA, "03/2026"));

        assertTrue(budgetRepository.findBudgetByUserAndMonthYear(userA.getId(), "03/2026").isPresent());
        assertTrue(budgetRepository.findBudgetByUserAndMonthYear(userA.getId(), "04/2026").isEmpty());
        assertTrue(budgetRepository.findBudgetByUserAndMonthYear(userB.getId(), "03/2026").isEmpty());
    }

    @Test
    void findByUserIdsAndMonthYear_manyUsers_returnsOnlyMatchingMonth() {
        budgetRepository.saveAndFlush(newBudget(userA, "03/2026"));
        budgetRepository.saveAndFlush(newBudget(userB, "03/2026"));
        budgetRepository.saveAndFlush(newBudget(userA, "02/2026"));

        List<Budget> result = budgetRepository.findByUserIdsAndMonthYear(
                List.of(userA.getId(), userB.getId()), "03/2026");

        assertEquals(2, result.size());
    }

    @Test
    void save_duplicateUserAndMonth_throwsDataIntegrityViolation() {
        budgetRepository.saveAndFlush(newBudget(userA, "03/2026"));

        assertThrows(DataIntegrityViolationException.class,
                () -> budgetRepository.saveAndFlush(newBudget(userA, "03/2026")));
    }

    @Test
    void save_sameMonthDifferentUsers_isAllowed() {
        budgetRepository.saveAndFlush(newBudget(userA, "03/2026"));

        assertDoesNotThrow(() -> budgetRepository.saveAndFlush(newBudget(userB, "03/2026")));
    }

    @Test
    void findAll_adminWithUserSpec_returnsOnlyOwnBudgets() {
        userA.setRole(RoleUser.ADMIN);
        userRepository.saveAndFlush(userA);
        budgetRepository.saveAndFlush(newBudget(userA, "03/2026"));
        budgetRepository.saveAndFlush(newBudget(userB, "03/2026"));

        Specification<Budget> spec = Specification.where(BudgetSpec.hasUserId(userA.getId()));
        var result = budgetRepository.findAll(spec, PageRequest.of(0, 10));

        assertEquals(1, result.getTotalElements());
        assertEquals(userA.getId(), result.getContent().get(0).getUser().getId());
    }
}
