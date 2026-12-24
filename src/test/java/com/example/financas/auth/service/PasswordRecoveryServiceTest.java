package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.auth.repository.PasswordRecoveryRepository;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PasswordRecoveryServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    @Mock
    private PasswordRecoveryRepository repository;
    @Mock
    private MailService mailService;

    private final BCryptPasswordEncoder encoder = spy(new BCryptPasswordEncoder(4));

    private PasswordRecoveryService service;

    @BeforeEach
    void setUp() {
        service = new PasswordRecoveryService(repository, mailService, Clock.fixed(NOW, ZoneOffset.UTC), encoder, Runnable::run);
    }

    @Test
    void newRecoveryCode_returnsSixDigitsAndTheirBcryptHash() {
        PasswordRecoveryService.RecoveryCode code = service.newRecoveryCode();

        assertTrue(code.code().matches("\\d{6}"));
        assertNotEquals(code.code(), code.hash());
        assertTrue(encoder.matches(code.code(), code.hash()));
    }

    @Test
    void saveRecoveryCode_savesHashAndExpiresInTenMinutes() {
        User user = mock(User.class);

        service.saveRecoveryCode(user, "hash");

        ArgumentCaptor<PasswordRecovery> captor = ArgumentCaptor.forClass(PasswordRecovery.class);
        verify(repository).save(captor.capture());
        PasswordRecovery saved = captor.getValue();
        assertEquals("hash", saved.getToken());
        assertEquals(NOW.plusSeconds(600), saved.getExpirationDate());
        assertEquals(0, saved.getAttempts());
        assertTrue(saved.isValid());
    }

    @Test
    void invalidAllTokens_marksValidTokensAsInvalidAndPersists() {
        User user = mock(User.class);
        PasswordRecovery a = new PasswordRecovery();
        a.setValid(true);
        PasswordRecovery b = new PasswordRecovery();
        b.setValid(true);
        when(repository.findByUserAndValidTrue(user)).thenReturn(List.of(a, b));

        service.invalidAllTokens(user);

        assertFalse(a.isValid());
        assertFalse(b.isValid());
        verify(repository).saveAll(List.of(a, b));
    }

    private PasswordRecovery activeRecovery(User user, Instant expiration) {
        PasswordRecovery pr = new PasswordRecovery();
        pr.setId(UUID.randomUUID());
        pr.setExpirationDate(expiration);
        when(repository.findFirstByUserAndValidTrueOrderByCreatedAtDesc(user)).thenReturn(Optional.of(pr));
        return pr;
    }

    @Test
    void registerAttempt_activeCode_consumesAttemptAndReturnsRecovery() {
        User user = mock(User.class);
        PasswordRecovery pr = activeRecovery(user, NOW.plusSeconds(60));
        when(repository.registerAttempt(pr.getId(), 5, NOW)).thenReturn(1);

        assertSame(pr, service.registerAttempt(user).orElseThrow());
    }

    @Test
    void registerAttempt_exhaustedCode_returnsEmpty() {
        User user = mock(User.class);
        PasswordRecovery pr = activeRecovery(user, NOW.plusSeconds(60));
        when(repository.registerAttempt(pr.getId(), 5, NOW)).thenReturn(0);

        assertTrue(service.registerAttempt(user).isEmpty());
    }

    @Test
    void registerAttempt_expiredCode_returnsEmptyWithoutConsumingAttempt() {
        User user = mock(User.class);
        activeRecovery(user, NOW);

        assertTrue(service.registerAttempt(user).isEmpty());
        verify(repository, never()).registerAttempt(any(), anyInt(), any());
    }

    @Test
    void registerAttempt_noCode_returnsEmpty() {
        User user = mock(User.class);
        when(repository.findFirstByUserAndValidTrueOrderByCreatedAtDesc(user)).thenReturn(Optional.empty());

        assertTrue(service.registerAttempt(user).isEmpty());
    }

    @Test
    void matches_comparesCodeAgainstHash() {
        PasswordRecovery pr = new PasswordRecovery();
        pr.setToken(encoder.encode("012345"));

        assertTrue(service.matches("012345", pr));
        assertFalse(service.matches("543210", pr));
    }

    @Test
    void matches_withoutRecovery_runsDummyComparisonAndReturnsFalse() {
        clearInvocations(encoder);

        assertFalse(service.matches("012345", null));

        verify(encoder).matches(eq("012345"), anyString());
    }

    @Test
    void completeRecovery_returnsTrueOnlyWhenCodeWasStillValid() {
        UUID id = UUID.randomUUID();
        when(repository.consume(id, NOW)).thenReturn(1, 0);

        assertTrue(service.completeRecovery(id));
        assertFalse(service.completeRecovery(id));
    }

    @Test
    void sendRecoveryEmail_sendsToUserEmailWithCode() {
        User user = mock(User.class);
        when(user.getEmail()).thenReturn("u@x.com");

        service.sendRecoveryEmail(user, "tok");

        verify(mailService).sendResetPasswordEmail("u@x.com", "tok");
    }

    @Test
    void sendRecoveryEmail_mailFails_doesNotPropagate() {
        User user = mock(User.class);
        when(user.getEmail()).thenReturn("u@x.com");
        doThrow(new RuntimeException("smtp down")).when(mailService).sendResetPasswordEmail("u@x.com", "tok");

        assertDoesNotThrow(() -> service.sendRecoveryEmail(user, "tok"));
    }
}
