package com.example.financas.auth.security;

import com.example.financas.config.db.DbContextConfig;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.support.PostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Limitador de tentativas contra PostgreSQL real, com o pool conectando como {@code financas_app}:
 * a tabela so e acessivel em SystemContext (V4 + ADR-010).
 */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.clean-disabled=true",
        "spring.datasource.hikari.maximum-pool-size=1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(FlywayAutoConfiguration.class)
@Import({DbContextConfig.class, AuthAttemptService.class, AuthRateLimitProperties.class,
        AuthAttemptsIT.ClockTestConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuthAttemptsIT extends PostgresIT {

    static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-19T12:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }
    }

    @TestConfiguration
    static class ClockTestConfig {
        @Bean
        MutableClock mutableClock() {
            return new MutableClock();
        }

        @Bean
        Clock clock(MutableClock mutableClock) {
            return mutableClock;
        }
    }

    private static final String EMAIL = "Maria@Exemplo.com";
    private static final String IP = "203.0.113.7";

    @Autowired
    private AuthAttemptService service;
    @Autowired
    private MutableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager txManager;

    private <T> T asSystem(java.util.function.Supplier<T> action) {
        return SystemContext.run("test:auth-attempts", () -> new TransactionTemplate(txManager).execute(s -> action.get()));
    }

    private List<Map<String, Object>> rows() {
        return asSystem(() -> jdbc.queryForList("SELECT * FROM auth_attempts ORDER BY scope"));
    }

    @BeforeEach
    void clean() {
        asSystem(() -> jdbc.update("DELETE FROM auth_attempts"));
    }

    @Test
    void appRole_outsideSystemContext_cannotReadOrWrite() {
        assertThatThrownBy(() -> jdbc.queryForList("SELECT * FROM auth_attempts"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM auth_attempts"))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("permission denied");
    }

    @Test
    void recordLoginFailure_persistsHashedKeysAndNoPlainEmailOrIp() {
        service.recordLoginFailure(EMAIL, IP);

        List<Map<String, Object>> rows = rows();
        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(r -> {
            String key = (String) r.get("key_hash");
            assertThat(key).hasSize(64).matches("[0-9a-f]{64}");
            assertThat(key).doesNotContain("maria").doesNotContain(IP);
            assertThat(r.get("failures")).isEqualTo(1);
        });
        assertThat(rows).extracting(r -> r.get("scope")).containsExactlyInAnyOrder("LOGIN_EMAIL_IP", "LOGIN_IP");
    }

    @Test
    void login_fiveFailuresForSameEmailAndIp_blocksEvenBeforeCheckingPassword_thenReleasesAfterWindow() {
        for (int i = 0; i < 5; i++) {
            service.assertLoginAllowed(EMAIL, IP);
            service.recordLoginFailure(EMAIL, IP);
        }

        assertThatThrownBy(() -> service.assertLoginAllowed(EMAIL, IP))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(15 * 60));

        clock.advance(Duration.ofMinutes(10));
        assertThatThrownBy(() -> service.assertLoginAllowed(EMAIL, IP))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(5 * 60));

        clock.advance(Duration.ofMinutes(6));
        assertThatCode(() -> service.assertLoginAllowed(EMAIL, IP)).doesNotThrowAnyException();
    }

    @Test
    void login_failureAfterWindowExpired_reusesRowAndRestartsCounter() {
        for (int i = 0; i < 5; i++) {
            service.recordLoginFailure(EMAIL, IP);
        }
        clock.advance(Duration.ofMinutes(16));

        service.recordLoginFailure(EMAIL, IP);

        List<Map<String, Object>> emailIp = rows().stream().filter(r -> "LOGIN_EMAIL_IP".equals(r.get("scope"))).toList();
        assertThat(emailIp).hasSize(1);
        assertThat(emailIp.get(0).get("failures")).isEqualTo(1);
        assertThat(emailIp.get(0).get("blocked_until")).isNull();
        assertThatCode(() -> service.assertLoginAllowed(EMAIL, IP)).doesNotThrowAnyException();
    }

    @Test
    void login_twentyFailuresFromDifferentEmailsOnSameIp_blocksTheIp() {
        for (int i = 0; i < 20; i++) {
            service.recordLoginFailure("user" + i + "@x.com", IP);
        }

        assertThatThrownBy(() -> service.assertLoginAllowed("novo@x.com", IP))
                .isInstanceOf(TooManyRequestsException.class);
        assertThatCode(() -> service.assertLoginAllowed("novo@x.com", "198.51.100.9")).doesNotThrowAnyException();
    }

    @Test
    void login_successBeforeLimit_resetsOnlyEmailIpCounter() {
        service.recordLoginFailure(EMAIL, IP);
        service.recordLoginFailure(EMAIL, IP);

        service.resetLoginFailures(EMAIL, IP);

        List<Map<String, Object>> rows = rows();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("scope")).isEqualTo("LOGIN_IP");
        assertThat(rows.get(0).get("failures")).isEqualTo(2);
    }

    @Test
    void recovery_fourthRequestForSameEmailInAnHour_isBlocked() {
        for (int i = 0; i < 3; i++) {
            service.checkAndRecordRecovery(EMAIL, IP);
        }

        assertThatThrownBy(() -> service.checkAndRecordRecovery(EMAIL, IP))
                .isInstanceOf(TooManyRequestsException.class);
        // outro e-mail do mesmo IP ainda passa (limite por IP e 10)
        assertThatCode(() -> service.checkAndRecordRecovery("outra@x.com", IP)).doesNotThrowAnyException();
    }

    @Test
    void recovery_eleventhRequestFromSameIp_isBlocked() {
        for (int i = 0; i < 10; i++) {
            service.checkAndRecordRecovery("u" + i + "@x.com", IP);
        }

        assertThatThrownBy(() -> service.checkAndRecordRecovery("u99@x.com", IP))
                .isInstanceOf(TooManyRequestsException.class);
    }

    private int accepted(int calls, Runnable call) throws Exception {
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(calls)) {
            java.util.concurrent.Callable<Boolean> task = () -> {
                try {
                    call.run();
                    return true;
                } catch (TooManyRequestsException e) {
                    return false;
                }
            };
            int ok = 0;
            for (var result : pool.invokeAll(java.util.Collections.nCopies(calls, task))) {
                ok += result.get() ? 1 : 0;
            }
            return ok;
        }
    }

    @Test
    void recoveryAndResend_parallelRequests_doNotPassTheEmailLimit() throws Exception {
        assertThat(accepted(10, () -> service.checkAndRecordRecovery(EMAIL, IP))).isEqualTo(3);
        assertThat(accepted(10, () -> service.checkAndRecordVerificationResend(EMAIL, IP))).isEqualTo(3);
    }

    @Test
    void passwordReset_parallelReservations_stopAtTheCapAndReleaseGivesOneBack() throws Exception {
        assertThat(accepted(25, () -> {
            if (!service.tryReservePasswordResetAttempt(EMAIL)) {
                throw new TooManyRequestsException("cap", 1);
            }
        })).isEqualTo(20);

        for (int i = 0; i < 6; i++) {
            service.releasePasswordResetAttempt(EMAIL);
        }
        assertThat(service.tryReservePasswordResetAttempt(EMAIL)).isTrue();
    }

    @Test
    void twoFactor_errorsAccumulateAcrossLogins_invalidateEveryFifth_andBlockAtTenth() {
        for (int i = 1; i <= 4; i++) {
            assertThat(service.recordTwoFactorFailure(EMAIL)).isEqualTo(i);
            assertThat(service.shouldInvalidateCode(i)).isFalse();
        }
        int fifth = service.recordTwoFactorFailure(EMAIL);
        assertThat(service.shouldInvalidateCode(fifth)).isTrue();

        // novo login gera outro codigo, mas o contador acumulado do usuario nao zera
        assertThatCode(() -> service.assertTwoFactorAllowed(EMAIL)).doesNotThrowAnyException();
        assertThat(service.recordTwoFactorFailure(EMAIL.toUpperCase())).isEqualTo(6);
        for (int i = 7; i <= 10; i++) {
            service.recordTwoFactorFailure(EMAIL);
        }

        assertThatThrownBy(() -> service.assertTwoFactorAllowed(EMAIL))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(3600));
        assertThatCode(() -> service.assertTwoFactorAllowed("outro@x.com")).doesNotThrowAnyException();

        clock.advance(Duration.ofMinutes(61));
        assertThatCode(() -> service.assertTwoFactorAllowed(EMAIL)).doesNotThrowAnyException();
        assertThat(service.recordTwoFactorFailure(EMAIL)).isEqualTo(1);
    }

    @Test
    void deleteExpired_removesOnlyWindowsExpiredForMoreThanOneHour() {
        service.recordLoginFailure("velho@x.com", IP);
        clock.advance(Duration.ofMinutes(80)); // janela de 15 min vencida ha 65 min
        service.recordLoginFailure("novo@x.com", "198.51.100.9");

        int removed = SystemContext.run("job:auth-attempts-cleanup", (java.util.function.Supplier<Integer>) service::deleteExpired);

        assertThat(removed).isEqualTo(2);
        assertThat(rows()).hasSize(2).allSatisfy(r -> assertThat(r.get("failures")).isEqualTo(1));
    }
}
