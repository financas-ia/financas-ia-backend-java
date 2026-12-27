package com.example.financas.report.repository;

import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.report.job.ExpenseReportJob;
import com.example.financas.report.service.ExpenseReportClosingService;
import com.example.financas.report.service.ExpenseReportUserDataEraser;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Fechamentos em PostgreSQL real: RLS, unicidade, purga, geracao simultanea e job em contexto de sistema. */
class ExpenseReportClosingIT extends PluggyPostgresBase {

    @Autowired
    private ExpenseReportClosingService service;
    @Autowired
    private ExpenseReportUserDataEraser eraser;
    @Autowired
    private UserRepository userRepository;
    /** Pool da aplicacao (financas_app), sujeito ao RLS. */
    @Autowired
    private JdbcTemplate jdbc;

    private Person a;
    private Person b;

    @BeforeEach
    void seed() {
        a = seedPerson();
        b = seedPerson();
    }

    @AfterEach
    void clean() {
        for (UUID user : List.of(a.userId(), b.userId())) {
            owner().update("DELETE FROM expense_report_category WHERE user_id = ?", user);
            owner().update("DELETE FROM expense_report WHERE user_id = ?", user);
        }
        cleanSeed();
    }

    private void seedMarch(Person person) {
        seedTransaction(person.account1(), "-100.00", "Food", "2026-03-02T12:00:00Z");
    }

    private ExpenseReportClosingService.ClosingResult generate(Person person) {
        User user = new User();
        user.setId(person.userId());
        return UserContext.runAs(person.userId(), () -> service.generate("2026-03", user));
    }

    private long count(String table, UUID user) {
        return owner().queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Long.class, user);
    }

    private int updateAs(UUID viewer, String sql, Object... args) {
        return UserContext.runAs(viewer, () -> inTx(() -> jdbc.update(sql, args)));
    }

    @Test
    void rls_userA_cannotReadChangeOrDeleteClosingOfUserB() {
        seedMarch(b);
        generate(b);

        Long visible = UserContext.runAs(a.userId(), () -> inTx(() -> jdbc.queryForObject(
                "SELECT (SELECT count(*) FROM expense_report) + (SELECT count(*) FROM expense_report_category)",
                Long.class)));

        assertThat(visible).isZero();
        assertThat(updateAs(a.userId(), "UPDATE expense_report SET total_expenses = 0 WHERE user_id = ?",
                b.userId())).isZero();
        assertThat(updateAs(a.userId(), "DELETE FROM expense_report_category WHERE user_id = ?", b.userId())).isZero();
        assertThat(updateAs(a.userId(), "DELETE FROM expense_report WHERE user_id = ?", b.userId())).isZero();
        assertThat(count("expense_report", b.userId())).isEqualTo(1);
    }

    @Test
    void rls_userA_cannotInsertForUserBNorIntoTheirClosing() {
        seedMarch(b);
        generate(b);
        UUID reportB = owner().queryForObject("SELECT id FROM expense_report WHERE user_id = ?", UUID.class, b.userId());

        assertThatThrownBy(() -> updateAs(a.userId(),
                "INSERT INTO expense_report (id, user_id, reference_month, total_expenses, total_income, "
                        + "transfers_total, investments_total, rule_version, generated_at, created_at, updated_at) "
                        + "VALUES (?, ?, '2026-02-01', 0, 0, 0, 0, 1, now(), now(), now())",
                UUID.randomUUID(), b.userId()))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
        assertThatThrownBy(() -> updateAs(a.userId(),
                "INSERT INTO expense_report_category (id, report_id, user_id, category_id, category_name, kind, total) "
                        + "VALUES (?, ?, ?, ?, 'x', 'EXPENSE', 1)",
                UUID.randomUUID(), reportB, a.userId(), UUID.randomUUID()))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void database_secondClosingOfSameUserAndMonth_isRefused() {
        seedMarch(a);
        generate(a);

        assertThatThrownBy(() -> owner().update(
                "INSERT INTO expense_report (id, user_id, reference_month, total_expenses, total_income, "
                        + "transfers_total, investments_total, rule_version, generated_at, created_at, updated_at) "
                        + "VALUES (?, ?, '2026-03-01', 0, 0, 0, 0, 1, now(), now(), now())",
                UUID.randomUUID(), a.userId()))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("uk_expense_report_user_month");
    }

    @Test
    void erase_asSystemTwice_removesOnlyThatUser() {
        seedMarch(a);
        seedMarch(b);
        generate(a);
        generate(b);

        for (int i = 0; i < 2; i++) {
            asSystem(() -> {
                eraser.erase(a.userId());
                return null;
            });
        }

        assertThat(count("expense_report", a.userId())).isZero();
        assertThat(count("expense_report_category", a.userId())).isZero();
        assertThat(count("expense_report", b.userId())).isEqualTo(1);
    }

    @Test
    void generate_simultaneousRequests_keepOneClosingWithoutError() throws Exception {
        seedMarch(a);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // duas rodadas: a primeira disputa a criacao, a segunda a substituicao
            for (int round = 0; round < 2; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<ExpenseReportClosingService.ClosingResult>> results = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return generate(a);
                    }));
                }
                start.countDown();
                for (Future<ExpenseReportClosingService.ClosingResult> result : results) {
                    assertThat(result.get(60, TimeUnit.SECONDS).closing().totalExpenses())
                            .isEqualByComparingTo("100.00");
                }
                assertThat(count("expense_report", a.userId())).isEqualTo(1);
                assertThat(count("expense_report_category", a.userId())).isEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void job_createsForEachOwnerAndSkipsDeletionRequestedAndEmptyUsers() {
        seedMarch(a);
        seedMarch(b);
        owner().update("UPDATE users SET deleted_at = now(), purge_after = now() + interval '30 days' WHERE id = ?",
                b.userId());
        Clock clock = Clock.fixed(Instant.parse("2026-04-10T12:00:00Z"), ZoneOffset.UTC);
        ExpenseReportJob job = new ExpenseReportJob(userRepository, service, clock, new SimpleMeterRegistry(), 60, 500);

        job.closeAndReview();

        assertThat(count("expense_report", a.userId())).isEqualTo(1);
        assertThat(count("expense_report", b.userId())).isZero();
        assertThat(owner().queryForObject("SELECT total_expenses FROM expense_report WHERE user_id = ?",
                BigDecimal.class, a.userId())).isEqualByComparingTo("100.00");

        seedTransaction(a.account1(), "-50.00", "Food", "2026-03-20T12:00:00Z");
        job.closeAndReview();

        assertThat(owner().queryForObject("SELECT total_expenses FROM expense_report WHERE user_id = ?",
                BigDecimal.class, a.userId())).isEqualByComparingTo("150.00");
        assertThat(owner().queryForObject("SELECT revised_at IS NOT NULL FROM expense_report WHERE user_id = ?",
                Boolean.class, a.userId())).isTrue();
    }
}
