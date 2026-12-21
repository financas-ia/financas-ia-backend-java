package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.dto.BudgetResponseDTO;
import com.example.financas.pluggy.domain.dto.DefineBudgetDTO;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.AfterEach;
import org.springframework.dao.DataIntegrityViolationException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Teste com banco real (H2): comprova rollback por lote e o retry do defineBudget
 * com a constraint uk_budget_user_month. Sem transacao de teste, para que os commits sejam reais.
 */
@DataJpaTest
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({BudgetService.class, BudgetServiceTransactionTest.FixedClockConfig.class})
@TestPropertySource(properties = "financas.budget.batch-size=2")
class BudgetServiceTransactionTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-03-15T12:00:00Z"), ZoneOffset.UTC);
        }

        @Bean
        io.micrometer.core.instrument.MeterRegistry meterRegistry() {
            return new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        }
    }

    @MockitoBean
    private com.example.financas.pluggy.service.forecast.ForecastService forecastService;

    @MockitoSpyBean
    private BudgetRepository budgetRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BudgetService budgetService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    // O spy de repositorio Spring Data (proxy de interface) nao permite callRealMethod;
    // por isso as gravacoes dos stubs passam pelo EntityManager real, na transacao do service.
    private void persistAndFlush(Budget budget) {
        try {
            entityManager.persist(budget);
            entityManager.flush();
        } catch (PersistenceException e) {
            // traducao equivalente a do repositorio Spring Data para violacao de constraint
            if (e instanceof org.hibernate.exception.ConstraintViolationException
                    || e.getCause() instanceof org.hibernate.exception.ConstraintViolationException) {
                throw new DataIntegrityViolationException(e.getMessage(), e);
            }
            throw e;
        }
    }

    @AfterEach
    void cleanUp() {
        Mockito.reset(budgetRepository);
        budgetRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User saveUser(int n) {
        User user = new User();
        user.setCpf(String.format("%011d", n));
        user.setEmail("u" + n + "@test.com");
        user.setName("User " + n);
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        return userRepository.saveAndFlush(user);
    }

    @Test
    void createBudget_secondBatchFails_keepsFirstBatchAndRollsBackFailedOne() {
        List<User> users = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            users.add(saveUser(i));
        }
        List<java.util.UUID> expectedKept = userRepository.findAll().stream()
                .map(User::getId).sorted().limit(2).toList();

        AtomicInteger calls = new AtomicInteger();
        doAnswer(inv -> {
            List<Budget> batch = inv.getArgument(0);
            batch.forEach(this::persistAndFlush); // grava de fato no banco, inclusive no lote que vai falhar
            if (calls.incrementAndGet() == 2) {
                throw new IllegalStateException("falha no lote 2");
            }
            return batch;
        }).when(budgetRepository).saveAll(anyList());

        assertThrows(IllegalStateException.class, () -> budgetService.createBudget());

        List<java.util.UUID> saved = budgetRepository.findAll().stream()
                .map(b -> b.getUser().getId()).sorted().toList();
        assertEquals(expectedKept, saved);
        assertEquals(2, calls.get());
    }

    @Test
    void defineBudget_budgetInsertedBetweenFindAndSave_retryUpdatesExistingWithoutConflict() {
        User user = saveUser(1);

        AtomicInteger calls = new AtomicInteger();
        doAnswer(inv -> {
            if (calls.incrementAndGet() == 1) {
                // outra transacao confirma o budget do mes antes do save desta
                new TransactionTemplate(transactionManager,
                        new org.springframework.transaction.support.DefaultTransactionDefinition(
                                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW))
                        .executeWithoutResult(s -> {
                            Budget other = new Budget();
                            other.setUser(user);
                            other.setMonthYear("03/2026");
                            other.setMonthForecast(BigDecimal.ZERO);
                            other.setMonthExpenses(BigDecimal.ZERO);
                            other.setExpectedReturns(BigDecimal.ZERO);
                            persistAndFlush(other);
                        });
            }
            Budget budget = inv.getArgument(0);
            persistAndFlush(budget);
            return budget;
        }).when(budgetRepository).saveAndFlush(any(Budget.class));

        BudgetResponseDTO result = budgetService.defineBudget(
                new DefineBudgetDTO(new BigDecimal("500.00")), user);

        assertEquals(0, new BigDecimal("500.00").compareTo(result.monthBudget()));
        List<Budget> all = budgetRepository.findAll();
        assertEquals(1, all.size());
        assertEquals(0, new BigDecimal("500.00").compareTo(all.get(0).getMonthBudget()));
    }
}
