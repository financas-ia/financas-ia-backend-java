package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.domain.entity.Forecast;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@DataJpaTest
@ActiveProfiles("test")
class ForecastRepositoryTest {

    @Autowired
    private ForecastRepository forecastRepository;

    @Autowired
    private BudgetRepository budgetRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void save_validForecast_fillsCreatedAtAndDoesNotViolateNotNull() {
        User user = new User();
        user.setCpf("11111111111");
        user.setEmail("forecast@test.com");
        user.setName("Forecast User");
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        user = userRepository.saveAndFlush(user);

        Budget budget = new Budget();
        budget.setUser(user);
        budget.setMonthYear("03/2026");
        budget.setMonthForecast(BigDecimal.ZERO);
        budget.setMonthExpenses(BigDecimal.ZERO);
        budget.setExpectedReturns(BigDecimal.ZERO);
        budget = budgetRepository.saveAndFlush(budget);

        Forecast forecast = new Forecast();
        forecast.setType("MONTHLY");
        forecast.setMonthBudget(BigDecimal.TEN);
        forecast.setMediaAverage(BigDecimal.ONE);
        forecast.setMonthYear("03/2026");
        forecast.setBudget(budget);

        Forecast saved = forecastRepository.saveAndFlush(forecast);

        assertNotNull(saved.getId());
        assertNotNull(saved.getCreatedAt());
    }
}
