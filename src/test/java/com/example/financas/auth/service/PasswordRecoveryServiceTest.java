package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.auth.repository.PasswordRecoveryRepository;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PasswordRecoveryServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    @Mock
    private PasswordRecoveryRepository repository;
    @Mock
    private MailService mailService;

    private PasswordRecoveryService service;

    @BeforeEach
    void setUp() {
        service = new PasswordRecoveryService(repository, mailService, Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run);
    }

    @Test
    void generateRecoveryToken_savesOnlyHashAndExpiresInTenMinutes() {
        User user = mock(User.class);

        String token = service.generateRecoveryToken(user);

        ArgumentCaptor<PasswordRecovery> captor = ArgumentCaptor.forClass(PasswordRecovery.class);
        verify(repository).save(captor.capture());
        PasswordRecovery saved = captor.getValue();
        assertEquals(DigestUtils.sha256Hex(token), saved.getToken());
        assertNotEquals(token, saved.getToken());
        assertEquals(NOW.plusSeconds(600), saved.getExpirationDate());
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

    @Test
    void validateAndGetToken_validToken_returnsRecovery() {
        PasswordRecovery pr = new PasswordRecovery();
        pr.setValid(true);
        pr.setExpirationDate(NOW.plusSeconds(60));
        when(repository.findByTokenAndValidTrue(DigestUtils.sha256Hex("tok"))).thenReturn(Optional.of(pr));

        assertSame(pr, service.validateAndGetToken("tok"));
    }

    @Test
    void validateAndGetToken_unknownOrUsedToken_throwsNotFound() {
        when(repository.findByTokenAndValidTrue(any())).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.validateAndGetToken("tok"));
    }

    @Test
    void validateAndGetToken_expiredToken_throwsForbidden() {
        PasswordRecovery pr = new PasswordRecovery();
        pr.setValid(true);
        pr.setExpirationDate(NOW.minusSeconds(1));
        when(repository.findByTokenAndValidTrue(any())).thenReturn(Optional.of(pr));

        assertThrows(ForbiddenException.class, () -> service.validateAndGetToken("tok"));
    }

    @Test
    void completeRecovery_invalidatesAndSetsUsedAtFromClock() {
        PasswordRecovery pr = new PasswordRecovery();
        pr.setValid(true);

        service.completeRecovery(pr);

        assertFalse(pr.isValid());
        assertEquals(NOW, pr.getUsedAt());
        verify(repository).save(pr);
    }

    @Test
    void sendRecoveryEmail_sendsToUserEmailWithToken() {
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
