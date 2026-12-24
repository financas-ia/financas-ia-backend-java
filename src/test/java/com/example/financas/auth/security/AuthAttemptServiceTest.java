package com.example.financas.auth.security;

import com.example.financas.shared.exception.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@org.mockito.junit.jupiter.MockitoSettings(strictness = org.mockito.quality.Strictness.LENIENT)
class AuthAttemptServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");
    private static final String EMAIL = "Maria@Exemplo.com";
    private static final String IP = "203.0.113.7";

    @Mock
    private AuthAttemptRepository repository;
    @Mock
    private PlatformTransactionManager transactionManager;

    private AuthRateLimitProperties props;
    private AuthAttemptService service;

    @BeforeEach
    void setUp() {
        props = new AuthRateLimitProperties(5, 20, Duration.ofMinutes(15), 3, 10, Duration.ofHours(1),
                5, 10, Duration.ofHours(1), Duration.ofHours(1), 10, Duration.ofHours(1),
                20, Duration.ofHours(24), 30, Duration.ofHours(1));
        service = new AuthAttemptService(repository, props, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    @Test
    void checkAndRecordSignup_atTheLimit_passes() {
        when(repository.findByScopeAndKeyHash(AuthAttemptScope.SIGNUP_IP, AuthAttemptService.hash(IP)))
                .thenReturn(java.util.Optional.of(attempt(AuthAttemptScope.SIGNUP_IP, 10, NOW, null)));

        service.checkAndRecordSignup(IP);
    }

    @Test
    void checkAndRecordSignup_aboveTheLimit_throws429() {
        when(repository.findByScopeAndKeyHash(AuthAttemptScope.SIGNUP_IP, AuthAttemptService.hash(IP)))
                .thenReturn(java.util.Optional.of(attempt(AuthAttemptScope.SIGNUP_IP, 11, NOW,
                        NOW.plus(Duration.ofHours(1)))));

        assertThatThrownBy(() -> service.checkAndRecordSignup(IP))
                .isInstanceOf(com.example.financas.shared.exception.TooManyRequestsException.class);
    }

    private AuthAttempt attempt(AuthAttemptScope scope, int failures, Instant windowStart, Instant blockedUntil) {
        AuthAttempt a = new AuthAttempt();
        a.setScope(scope);
        a.setFailures(failures);
        a.setWindowStartedAt(windowStart);
        a.setBlockedUntil(blockedUntil);
        return a;
    }

    @Test
    void recordLoginFailure_registersEmailIpAndIpWithHashedKeys() {
        service.recordLoginFailure(EMAIL, IP);

        String emailIpKey = AuthAttemptService.hash("maria@exemplo.com|" + IP);
        String ipKey = AuthAttemptService.hash(IP);
        Instant cutoff = NOW.minus(Duration.ofMinutes(15));
        verify(repository).registerFailure(any(UUID.class), eq("LOGIN_EMAIL_IP"), eq(emailIpKey), eq(NOW), eq(cutoff));
        verify(repository).registerFailure(any(UUID.class), eq("LOGIN_IP"), eq(ipKey), eq(NOW), eq(cutoff));
        assertThat(emailIpKey).hasSize(64).doesNotContain("maria").doesNotContain(IP);
    }

    @Test
    void recordLoginFailure_fifthFailureForEmailIp_setsBlockedUntilToWindowEnd() {
        Instant start = NOW.minusSeconds(60);
        AuthAttempt fifth = attempt(AuthAttemptScope.LOGIN_EMAIL_IP, 5, start, null);
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.LOGIN_EMAIL_IP), anyString()))
                .thenReturn(Optional.of(fifth));

        service.recordLoginFailure(EMAIL, IP);

        assertThat(fifth.getBlockedUntil()).isEqualTo(start.plus(Duration.ofMinutes(15)));
        verify(repository).save(fifth);
    }

    @Test
    void recordLoginFailure_belowLimit_doesNotBlock() {
        AuthAttempt fourth = attempt(AuthAttemptScope.LOGIN_EMAIL_IP, 4, NOW, null);
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.LOGIN_EMAIL_IP), anyString()))
                .thenReturn(Optional.of(fourth));

        service.recordLoginFailure(EMAIL, IP);

        assertThat(fourth.getBlockedUntil()).isNull();
        verify(repository, never()).save(any());
    }

    @Test
    void recordLoginFailure_twentiethFailureForIp_blocksIp() {
        AuthAttempt twentieth = attempt(AuthAttemptScope.LOGIN_IP, 20, NOW.minusSeconds(10), null);
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.LOGIN_IP), anyString()))
                .thenReturn(Optional.of(twentieth));

        service.recordLoginFailure(EMAIL, IP);

        assertThat(twentieth.getBlockedUntil()).isEqualTo(NOW.minusSeconds(10).plus(Duration.ofMinutes(15)));
    }

    @Test
    void assertLoginAllowed_emailIpBlocked_throwsWithRetryAfter() {
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.LOGIN_EMAIL_IP), anyString()))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.LOGIN_EMAIL_IP, 5, NOW, NOW.plusSeconds(300))));

        assertThatThrownBy(() -> service.assertLoginAllowed(EMAIL, IP))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(300));
    }

    @Test
    void assertLoginAllowed_ipBlockedWithLongerWait_usesTheLongestRetryAfter() {
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.LOGIN_EMAIL_IP), anyString()))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.LOGIN_EMAIL_IP, 5, NOW, NOW.plusSeconds(60))));
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.LOGIN_IP), anyString()))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.LOGIN_IP, 20, NOW, NOW.plusSeconds(600))));

        assertThatThrownBy(() -> service.assertLoginAllowed(EMAIL, IP))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(600));
    }

    @Test
    void assertLoginAllowed_windowAlreadyOver_allows() {
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.LOGIN_EMAIL_IP), anyString()))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.LOGIN_EMAIL_IP, 5,
                        NOW.minus(Duration.ofMinutes(20)), NOW.minus(Duration.ofMinutes(5)))));

        assertThatCode(() -> service.assertLoginAllowed(EMAIL, IP)).doesNotThrowAnyException();
    }

    @Test
    void assertLoginAllowed_noRecords_allows() {
        assertThatCode(() -> service.assertLoginAllowed(EMAIL, IP)).doesNotThrowAnyException();
    }

    @Test
    void resetLoginFailures_deletesOnlyTheEmailIpCounter() {
        service.resetLoginFailures(EMAIL, IP);

        verify(repository).deleteByScopeAndKey(AuthAttemptScope.LOGIN_EMAIL_IP,
                AuthAttemptService.hash("maria@exemplo.com|" + IP));
        verify(repository, never()).deleteByScopeAndKey(eq(AuthAttemptScope.LOGIN_IP), anyString());
    }

    @Test
    void checkAndRecordRecovery_underLimit_registersEmailAndIp() {
        service.checkAndRecordRecovery(EMAIL, IP);

        Instant cutoff = NOW.minus(Duration.ofHours(1));
        verify(repository).registerFailure(any(UUID.class), eq("RECOVERY_EMAIL"),
                eq(AuthAttemptService.hash("maria@exemplo.com")), eq(NOW), eq(cutoff));
        verify(repository).registerFailure(any(UUID.class), eq("RECOVERY_IP"),
                eq(AuthAttemptService.hash(IP)), eq(NOW), eq(cutoff));
    }

    @Test
    void checkAndRecordRecovery_thirdRequestForEmail_blocksTheNextOne() {
        AuthAttempt third = attempt(AuthAttemptScope.RECOVERY_EMAIL, 3, NOW, null);
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.RECOVERY_EMAIL), anyString()))
                .thenReturn(Optional.empty(), Optional.of(third));

        service.checkAndRecordRecovery(EMAIL, IP);

        assertThat(third.getBlockedUntil()).isEqualTo(NOW.plus(Duration.ofHours(1)));
    }

    @Test
    void checkAndRecordRecovery_blockedEmail_throwsAndDoesNotRegister() {
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.RECOVERY_EMAIL), anyString()))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.RECOVERY_EMAIL, 3, NOW, NOW.plusSeconds(1800))));

        assertThatThrownBy(() -> service.checkAndRecordRecovery(EMAIL, IP))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(1800));
        verify(repository, never()).registerFailure(any(), anyString(), anyString(), any(), any());
    }

    @Test
    void checkAndRecordRecovery_blockedIp_throws() {
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.RECOVERY_IP), anyString()))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.RECOVERY_IP, 10, NOW, NOW.plusSeconds(10))));

        assertThatThrownBy(() -> service.checkAndRecordRecovery(EMAIL, IP))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void recordTwoFactorFailure_usesEmailOnlyKeyWithOneHourWindow() {
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.TWO_FACTOR), anyString()))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.TWO_FACTOR, 2, NOW, null)));

        int failures = service.recordTwoFactorFailure(" Maria@Exemplo.com ");

        assertThat(failures).isEqualTo(2);
        verify(repository).registerFailure(any(UUID.class), eq("TWO_FACTOR"),
                eq(AuthAttemptService.hash("2fa:maria@exemplo.com")), eq(NOW), eq(NOW.minus(Duration.ofHours(1))));
    }

    @Test
    void recordTwoFactorFailure_tenthError_blocksUntilEndOfWindow() {
        Instant start = NOW.minusSeconds(120);
        AuthAttempt tenth = attempt(AuthAttemptScope.TWO_FACTOR, 10, start, null);
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.TWO_FACTOR), anyString()))
                .thenReturn(Optional.of(tenth));

        assertThat(service.recordTwoFactorFailure(EMAIL)).isEqualTo(10);

        assertThat(tenth.getBlockedUntil()).isEqualTo(start.plus(Duration.ofHours(1)));
    }

    @Test
    void recordTwoFactorFailure_fifthError_doesNotBlockYet() {
        AuthAttempt fifth = attempt(AuthAttemptScope.TWO_FACTOR, 5, NOW, null);
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.TWO_FACTOR), anyString()))
                .thenReturn(Optional.of(fifth));

        service.recordTwoFactorFailure(EMAIL);

        assertThat(fifth.getBlockedUntil()).isNull();
    }

    @Test
    void shouldInvalidateCode_everyFifthAccumulatedError() {
        assertThat(service.shouldInvalidateCode(0)).isFalse();
        assertThat(service.shouldInvalidateCode(4)).isFalse();
        assertThat(service.shouldInvalidateCode(5)).isTrue();
        assertThat(service.shouldInvalidateCode(7)).isFalse();
        assertThat(service.shouldInvalidateCode(10)).isTrue();
    }

    @Test
    void assertTwoFactorAllowed_blocked_throwsWithRetryAfter() {
        when(repository.findByScopeAndKeyHash(eq(AuthAttemptScope.TWO_FACTOR),
                eq(AuthAttemptService.hash("2fa:maria@exemplo.com"))))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.TWO_FACTOR, 10, NOW, NOW.plusSeconds(900))));

        assertThatThrownBy(() -> service.assertTwoFactorAllowed(EMAIL))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(900));
    }

    @Test
    void assertTwoFactorAllowed_notBlocked_allows() {
        assertThatCode(() -> service.assertTwoFactorAllowed(EMAIL)).doesNotThrowAnyException();
    }

    @Test
    void checkAndRecordCodeRequest_registersRequestKeyedByUserId() {
        UUID userId = UUID.randomUUID();
        String key = AuthAttemptService.hash("code-request:" + userId);
        Instant cutoff = NOW.minus(Duration.ofHours(1));

        service.checkAndRecordCodeRequest(userId);

        verify(repository).registerFailure(any(UUID.class), eq("ACCOUNT_CODE_REQUEST"), eq(key), eq(NOW), eq(cutoff));
    }

    @Test
    void checkAndRecordCodeRequest_blocked_throws429WithRetryAfterAndDoesNotRecord() {
        UUID userId = UUID.randomUUID();
        String key = AuthAttemptService.hash("code-request:" + userId);
        when(repository.findByScopeAndKeyHash(AuthAttemptScope.ACCOUNT_CODE_REQUEST, key))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.ACCOUNT_CODE_REQUEST, 5, NOW, NOW.plusSeconds(1200))));

        assertThatThrownBy(() -> service.checkAndRecordCodeRequest(userId))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(1200));
        verify(repository, org.mockito.Mockito.never()).registerFailure(any(), any(), any(), any(), any());
    }

    @Test
    void resetTwoFactorFailures_deletesTwoFactorCounterOfNormalizedEmail() {
        service.resetTwoFactorFailures(EMAIL);

        verify(repository).deleteByScopeAndKey(AuthAttemptScope.TWO_FACTOR, AuthAttemptService.hash("2fa:maria@exemplo.com"));
    }

    @Test
    void deleteExpired_usesWindowPlusGracePerScopeGroup() {
        when(repository.deleteExpired(anyCollection(), any())).thenReturn(1);

        int removed = service.deleteExpired();

        assertThat(removed).isEqualTo(6);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<AuthAttemptScope>> scopes = ArgumentCaptor.forClass(Collection.class);
        ArgumentCaptor<Instant> cutoffs = ArgumentCaptor.forClass(Instant.class);
        verify(repository, org.mockito.Mockito.times(6)).deleteExpired(scopes.capture(), cutoffs.capture());
        assertThat(cutoffs.getAllValues()).containsExactly(
                NOW.minus(Duration.ofMinutes(75)), NOW.minus(Duration.ofHours(2)), NOW.minus(Duration.ofHours(2)),
                NOW.minus(Duration.ofHours(2)), NOW.minus(Duration.ofHours(25)), NOW.minus(Duration.ofHours(2)));
    }

    private void counter(AuthAttemptScope scope, Integer failures) {
        // 1a leitura (checagem de bloqueio) sem registro; a 2a e o contador ja incrementado.
        when(repository.findByScopeAndKeyHash(eq(scope), anyString()))
                .thenReturn(Optional.empty(), Optional.of(attempt(scope, failures, NOW, NOW.plusSeconds(3600))));
    }

    @Test
    void checkAndRecordRecovery_counterAboveEmailLimit_throws429EvenIfNotBlockedBefore() {
        counter(AuthAttemptScope.RECOVERY_EMAIL, 4);

        assertThatThrownBy(() -> service.checkAndRecordRecovery(EMAIL, IP))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(3600));
    }

    @Test
    void checkAndRecordRecovery_counterAboveIpLimit_throws429() {
        counter(AuthAttemptScope.RECOVERY_IP, 11);

        assertThatThrownBy(() -> service.checkAndRecordRecovery(EMAIL, IP)).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void checkAndRecordVerificationResend_counterAboveLimit_throws429() {
        counter(AuthAttemptScope.VERIFICATION_EMAIL, 4);

        assertThatThrownBy(() -> service.checkAndRecordVerificationResend(EMAIL, IP))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void checkAndRecordPasswordResetIp_above30_throws429() {
        when(repository.findByScopeAndKeyHash(AuthAttemptScope.PASSWORD_RESET_IP, AuthAttemptService.hash(IP)))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.PASSWORD_RESET_IP, 30, NOW, null)),
                        Optional.of(attempt(AuthAttemptScope.PASSWORD_RESET_IP, 31, NOW, NOW.plusSeconds(3600))));

        assertThatCode(() -> service.checkAndRecordPasswordResetIp(IP)).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.checkAndRecordPasswordResetIp(IP)).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void tryReservePasswordResetAttempt_allowsUpToTwentyPerNormalizedEmail() {
        String key = AuthAttemptService.hash("maria@exemplo.com");
        when(repository.findByScopeAndKeyHash(AuthAttemptScope.PASSWORD_RESET_EMAIL, key))
                .thenReturn(Optional.of(attempt(AuthAttemptScope.PASSWORD_RESET_EMAIL, 20, NOW, null)),
                        Optional.of(attempt(AuthAttemptScope.PASSWORD_RESET_EMAIL, 21, NOW, NOW.plusSeconds(60))));

        assertThat(service.tryReservePasswordResetAttempt(EMAIL)).isTrue();
        assertThat(service.tryReservePasswordResetAttempt(EMAIL)).isFalse();
        verify(repository, org.mockito.Mockito.times(2)).registerFailure(any(UUID.class), eq("PASSWORD_RESET_EMAIL"),
                eq(key), eq(NOW), eq(NOW.minus(Duration.ofHours(24))));
    }

    @Test
    void releasePasswordResetAttempt_decrementsTheEmailCounter() {
        service.releasePasswordResetAttempt(EMAIL);

        verify(repository).releaseOne(AuthAttemptScope.PASSWORD_RESET_EMAIL,
                AuthAttemptService.hash("maria@exemplo.com"), NOW);
    }
}
