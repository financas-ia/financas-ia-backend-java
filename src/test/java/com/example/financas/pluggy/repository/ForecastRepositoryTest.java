package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Forecast;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** A unicidade (indices parciais) e o RLS so existem no Postgres: cobertos em RlsIsolationIT. */
@DataJpaTest
@ActiveProfiles("test")
class ForecastRepositoryTest {

    @Autowired
    private ForecastRepository forecastRepository;

    @Autowired
    private UserRepository userRepository;

    private User user;
    private User other;

    @BeforeEach
    void setUp() {
        user = newUser("11111111111", "forecast@test.com");
        other = newUser("22222222222", "forecast2@test.com");
    }

    private User newUser(String cpf, String email) {
        User u = new User();
        u.setCpf(cpf);
        u.setEmail(email);
        u.setName("Forecast User");
        u.setPassword("secret");
        u.setDateOfBirth(LocalDate.of(1990, 1, 1));
        u.setPhoneNumber("11999999999");
        return userRepository.saveAndFlush(u);
    }

    private Forecast forecast(User owner, String monthYear, String amount) {
        Forecast f = new Forecast();
        f.setUser(owner);
        f.setMonthYear(monthYear);
        f.setPredictedAmount(new BigDecimal(amount));
        f.setMethod("WMA_SEASONAL");
        f.setHistoryMonths(6);
        return forecastRepository.saveAndFlush(f);
    }

    @Test
    void save_validForecast_fillsAuditFields() {
        Forecast saved = forecast(user, "03/2026", "10.00");

        assertNotNull(saved.getId());
        assertNotNull(saved.getCreatedAt());
        assertNotNull(saved.getUpdatedAt());
    }

    @Test
    void findByUserIdAndMonthYear_otherUserAndMonth_returnsOnlyMatching() {
        forecast(user, "03/2026", "10.00");
        forecast(user, "04/2026", "20.00");
        forecast(other, "03/2026", "30.00");

        var result = forecastRepository.findByUserIdAndMonthYear(user.getId(), "03/2026");

        assertEquals(1, result.size());
        assertEquals(new BigDecimal("10.00"), result.get(0).getPredictedAmount());
    }

    @Test
    void findByUserIdAndMonthYearAndCategoryIsNull_existing_returnsTotal() {
        forecast(user, "03/2026", "10.00");

        assertTrue(forecastRepository.findByUserIdAndMonthYearAndCategoryIsNull(user.getId(), "03/2026").isPresent());
        assertTrue(forecastRepository.findByUserIdAndMonthYearAndCategoryIsNull(user.getId(), "04/2026").isEmpty());
    }

    @Test
    void deleteByUserId_twoUsers_removesOnlyTheirs() {
        forecast(user, "03/2026", "10.00");
        forecast(other, "03/2026", "30.00");

        int removed = forecastRepository.deleteByUserId(user.getId());

        assertEquals(1, removed);
        assertEquals(1, forecastRepository.count());
        assertTrue(forecastRepository.findByUserIdAndMonthYear(other.getId(), "03/2026").size() == 1);
    }
}
