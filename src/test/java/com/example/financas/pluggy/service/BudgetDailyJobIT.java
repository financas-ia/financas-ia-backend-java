package com.example.financas.pluggy.service;

import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Job diario de budget em PostgreSQL real: intervalo [1o dia do mes de ontem, hoje 00:00) em America/Sao_Paulo,
 * timestamptz, numeric(38,2), RLS ligado (job em SystemContext) e idempotencia. Usa um {@code Clock} fixo.
 */
class BudgetDailyJobIT extends PluggyPostgresBase {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private BudgetRepository budgetRepository;
    @Autowired
    private TransactionsRepository transactionsRepository;

    private Person a;
    private Person b;

    /** Hoje (SP) = 2026-03-20 12:00; o job recalcula 03/2026 no intervalo [03-01 00:00 SP, 03-20 00:00 SP). */
    private BudgetService service() {
        Clock fixed = Clock.fixed(Instant.parse("2026-03-20T15:00:00Z"), ZoneOffset.UTC);
        return new BudgetService(userRepository, budgetRepository, transactionsRepository, null, fixed, txManager, new io.micrometer.core.instrument.simple.SimpleMeterRegistry(), 500);
    }

    @BeforeEach
    void seed() {
        a = seedPerson();
        b = seedPerson();
        seedBudget(a.userId(), "03/2026", "999.00");
        seedBudget(b.userId(), "03/2026", "999.00");
    }

    @AfterEach
    void clean() {
        cleanSeed();
    }

    private BigDecimal expenses(UUID userId, String monthYear) {
        return owner().queryForObject(
                "SELECT month_expenses FROM budget WHERE users_id = ? AND month_year = ?", BigDecimal.class, userId, monthYear);
    }

    @Test
    void updateBudget_transacoesNasBordasDoMes_entramNoMesCorretoEmSaoPaulo() {
        seedTransaction(a.account1(), "-1.00", "Food", "2026-02-28T23:59:00-03:00");   // fevereiro em SP (em UTC ja e marco): fora
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T00:00:00-03:00");  // primeiro instante do mes: dentro
        seedTransaction(a.account2(), "-20.50", "Food", "2026-03-19T23:59:00-03:00");  // ultimo minuto de ontem: dentro
        seedTransaction(a.account1(), "-100.00", "Food", "2026-03-20T00:00:00-03:00"); // hoje 00:00 (fim exclusivo): fora
        seedTransaction(a.account1(), "500.00", "Salary", "2026-03-10T12:00:00-03:00"); // receita: fora
        seedTransaction(b.account1(), "-7.25", "Food", "2026-03-15T12:00:00-03:00");

        service().updateBudget();

        assertThat(expenses(a.userId(), "03/2026")).isEqualByComparingTo("30.50");
        assertThat(expenses(b.userId(), "03/2026")).isEqualByComparingTo("7.25");
    }

    @Test
    void updateBudget_rodandoDuasVezes_naoMudaMonthExpenses() {
        seedTransaction(a.account1(), "-10.00", "Food", "2026-03-01T00:00:00-03:00");
        seedTransaction(a.account2(), "-20.50", "Food", "2026-03-19T23:59:00-03:00");

        service().updateBudget();
        BigDecimal first = expenses(a.userId(), "03/2026");
        service().updateBudget();
        BigDecimal second = expenses(a.userId(), "03/2026");

        assertThat(first).isEqualByComparingTo("30.50");
        assertThat(second).isEqualByComparingTo(first);
        assertThat(second.scale()).isEqualTo(2);
    }

    @Test
    void updateBudget_usuarioSemDespesasNoMes_zeraMonthExpenses() {
        seedTransaction(a.account1(), "-5.00", "Food", "2026-02-10T12:00:00-03:00"); // outro mes

        service().updateBudget();

        assertThat(expenses(a.userId(), "03/2026")).isEqualByComparingTo("0.00");
    }
}
