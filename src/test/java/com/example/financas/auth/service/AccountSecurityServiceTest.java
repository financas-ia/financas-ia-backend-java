package com.example.financas.auth.service;

import com.example.financas.auth.domain.dto.ChangeEmailRequestDTO;
import com.example.financas.auth.domain.dto.ChangePasswordDTO;
import com.example.financas.auth.domain.entity.EmailChangeRequest;
import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.security.AuthAttemptService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountSecurityServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @Mock private UserRepository userRepository;
    @Mock private EmailChangeRequestRepository emailChangeRequestRepository;
    @Mock private TwoFactorCodeService twoFactorCodeService;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private AuthAttemptService authAttemptService;
    @Mock private MailService mailService;
    @Mock private PlatformTransactionManager txManager;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private AccountSecurityService service;
    private User user;

    @BeforeEach
    void setUp() {
        lenient().when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new AccountSecurityService(userRepository, emailChangeRequestRepository, twoFactorCodeService,
                refreshTokenService, authAttemptService, mailService, encoder, Clock.fixed(NOW, ZoneOffset.UTC), txManager);
        user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("a@x.com");
        user.setPassword(encoder.encode("Senha1234"));
        lenient().when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
    }

    @Test
    void requestEnableTwoFactor_wrongPassword_throws400AndRecordsFailure() {
        assertThrows(BadRequestException.class, () -> service.requestEnableTwoFactor(user, "errada1"));

        verify(authAttemptService).recordAccountPasswordFailure("a@x.com");
        verify(twoFactorCodeService, never()).SaveTwoFactorCode(any(), anyString());
        verify(twoFactorCodeService, never()).sendTwoFactorCode(anyString(), anyString());
    }

    @Test
    void requestEnableTwoFactor_codeRequestLimitExceeded_propagates429AndSendsNothing() {
        doThrow(new TooManyRequestsException("x", 5)).when(authAttemptService).checkAndRecordCodeRequest(user.getId());

        assertThrows(TooManyRequestsException.class, () -> service.requestEnableTwoFactor(user, "Senha1234"));
        verify(twoFactorCodeService, never()).sendTwoFactorCode(anyString(), anyString());
    }

    @Test
    void requestEmailChange_codeRequestLimitExceeded_propagates429BeforeCheckingEmail() {
        doThrow(new TooManyRequestsException("x", 5)).when(authAttemptService).checkAndRecordCodeRequest(user.getId());

        assertThrows(TooManyRequestsException.class,
                () -> service.requestEmailChange(user, new ChangeEmailRequestDTO("Senha1234", "novo@x.com")));
        verify(mailService, never()).sendEmailChangeCode(anyString(), anyString());
        verify(emailChangeRequestRepository, never()).save(any());
    }

    @Test
    void requestEnableTwoFactor_blocked_propagates429() {
        doThrow(new TooManyRequestsException("x", 5)).when(authAttemptService).assertAccountPasswordAllowed("a@x.com");

        assertThrows(TooManyRequestsException.class, () -> service.requestEnableTwoFactor(user, "Senha1234"));
        verify(twoFactorCodeService, never()).sendTwoFactorCode(anyString(), anyString());
    }

    @Test
    void requestEnableTwoFactor_ok_savesAndSendsCode() {
        when(twoFactorCodeService.genareteTwoFactorCode()).thenReturn("123456");

        service.requestEnableTwoFactor(user, "Senha1234");

        verify(twoFactorCodeService).SaveTwoFactorCode(user, "123456");
        verify(twoFactorCodeService).sendTwoFactorCode("a@x.com", "123456");
        assertFalse(user.isTwoFactorEnabled());
    }

    @Test
    void requestEnableTwoFactor_alreadyEnabled_throws409() {
        user.setTwoFactorEnabled(true);

        assertThrows(ConflictException.class, () -> service.requestEnableTwoFactor(user, "Senha1234"));
        verify(twoFactorCodeService, never()).sendTwoFactorCode(anyString(), anyString());
    }

    @Test
    void requestEnableTwoFactor_mailFails_invalidatesCodeAndRethrows() {
        when(twoFactorCodeService.genareteTwoFactorCode()).thenReturn("123456");
        doThrow(new IllegalStateException("smtp")).when(twoFactorCodeService).sendTwoFactorCode("a@x.com", "123456");

        assertThrows(IllegalStateException.class, () -> service.requestEnableTwoFactor(user, "Senha1234"));
        verify(twoFactorCodeService).invalidateCodes(user);
    }

    @Test
    void confirmEnableTwoFactor_validCode_enablesTwoFactor() {
        service.confirmEnableTwoFactor(user, "123456");

        assertTrue(user.isTwoFactorEnabled());
        verify(twoFactorCodeService).validTwoFactorCode(user, "123456");
        verify(userRepository).save(user);
        verify(authAttemptService).resetTwoFactorFailures("a@x.com");
    }

    @Test
    void confirmEnableTwoFactor_invalidCode_throws400AndKeepsDisabled() {
        doThrow(new BadCredentialsException("x")).when(twoFactorCodeService).validTwoFactorCode(user, "000000");
        when(authAttemptService.recordTwoFactorFailure("a@x.com")).thenReturn(5);
        when(authAttemptService.shouldInvalidateCode(5)).thenReturn(true);

        assertThrows(BadRequestException.class, () -> service.confirmEnableTwoFactor(user, "000000"));

        assertFalse(user.isTwoFactorEnabled());
        verify(userRepository, never()).save(any());
        verify(twoFactorCodeService).invalidateCodes(user);
    }

    @Test
    void disableTwoFactor_ok_disablesAndInvalidatesCodes() {
        user.setTwoFactorEnabled(true);

        service.disableTwoFactor(user, "Senha1234");

        assertFalse(user.isTwoFactorEnabled());
        verify(twoFactorCodeService).invalidateCodes(user);
    }

    @Test
    void disableTwoFactor_wrongPassword_throws400AndKeepsEnabled() {
        user.setTwoFactorEnabled(true);

        assertThrows(BadRequestException.class, () -> service.disableTwoFactor(user, "errada1"));
        assertTrue(user.isTwoFactorEnabled());
    }

    @Test
    void disableTwoFactor_notEnabled_throws409() {
        assertThrows(ConflictException.class, () -> service.disableTwoFactor(user, "Senha1234"));
    }

    @Test
    void changePassword_ok_encodesAndRevokesOthersKeepingCurrentSession() {
        service.changePassword(user, new ChangePasswordDTO("Senha1234", "Nova12345", "refresh"));

        assertTrue(encoder.matches("Nova12345", user.getPassword()));
        verify(userRepository).save(user);
        verify(refreshTokenService).revokeOthers(user, "refresh");
    }

    @Test
    void changePassword_wrongCurrentPassword_throws400AndChangesNothing() {
        String before = user.getPassword();

        assertThrows(BadRequestException.class,
                () -> service.changePassword(user, new ChangePasswordDTO("errada1", "Nova12345", null)));

        assertEquals(before, user.getPassword());
        verify(userRepository, never()).save(any());
        verify(refreshTokenService, never()).revokeOthers(any(), any());
    }

    @Test
    void changePassword_sameAsCurrent_throws400() {
        assertThrows(BadRequestException.class,
                () -> service.changePassword(user, new ChangePasswordDTO("Senha1234", "Senha1234", null)));
        verify(userRepository, never()).save(any());
    }

    @Test
    void requestEmailChange_ok_savesNormalizedPendingRequestAndMailsNewAddress() {
        when(twoFactorCodeService.genareteTwoFactorCode()).thenReturn("654321");
        when(twoFactorCodeService.genExpirationTime()).thenReturn(NOW.plusSeconds(600));

        service.requestEmailChange(user, new ChangeEmailRequestDTO("Senha1234", "  Novo@X.com "));

        var captor = org.mockito.ArgumentCaptor.forClass(EmailChangeRequest.class);
        verify(emailChangeRequestRepository).save(captor.capture());
        assertEquals("novo@x.com", captor.getValue().getNewEmail());
        assertTrue(encoder.matches("654321", captor.getValue().getCodeHash()));
        verify(mailService).sendEmailChangeCode("novo@x.com", "654321");
        assertEquals("a@x.com", user.getEmail());
    }

    @Test
    void requestEmailChange_wrongPassword_throws400AndSendsNothing() {
        assertThrows(BadRequestException.class,
                () -> service.requestEmailChange(user, new ChangeEmailRequestDTO("errada1", "novo@x.com")));
        verify(mailService, never()).sendEmailChangeCode(anyString(), anyString());
        verify(emailChangeRequestRepository, never()).save(any());
    }

    @Test
    void requestEmailChange_sameEmail_throws400() {
        assertThrows(BadRequestException.class,
                () -> service.requestEmailChange(user, new ChangeEmailRequestDTO("Senha1234", "A@X.com")));
        verify(mailService, never()).sendEmailChangeCode(anyString(), anyString());
    }

    private EmailChangeRequest pending(String plainCode, Instant expires) {
        EmailChangeRequest r = new EmailChangeRequest();
        r.setId(UUID.randomUUID());
        r.setUser(user);
        r.setNewEmail("novo@x.com");
        r.setCodeHash(encoder.encode(plainCode));
        r.setValid(true);
        r.setExpiresAt(expires);
        return r;
    }

    @Test
    void confirmEmailChange_validCode_changesEmailAndRevokesAllSessions() {
        EmailChangeRequest r = pending("654321", NOW.plusSeconds(60));
        when(emailChangeRequestRepository.findByUserAndValidTrue(user)).thenReturn(List.of(r));
        when(emailChangeRequestRepository.consume(eq(r.getId()), any())).thenReturn(1);

        service.confirmEmailChange(user, "654321");

        assertEquals("novo@x.com", user.getEmail());
        verify(refreshTokenService).revokeAll(user);
        verify(authAttemptService).resetTwoFactorFailures("a@x.com");
    }

    @Test
    void confirmEmailChange_wrongCode_throws400AndKeepsEmail() {
        EmailChangeRequest r = pending("654321", NOW.plusSeconds(60));
        when(emailChangeRequestRepository.findByUserAndValidTrue(user)).thenReturn(List.of(r));

        assertThrows(BadRequestException.class, () -> service.confirmEmailChange(user, "000000"));

        assertEquals("a@x.com", user.getEmail());
        verify(authAttemptService).recordTwoFactorFailure("a@x.com");
        verify(authAttemptService, never()).resetTwoFactorFailures(anyString());
        verify(refreshTokenService, never()).revokeAll(any());
    }

    @Test
    void confirmEmailChange_expiredCode_throws400() {
        EmailChangeRequest r = pending("654321", NOW.minusSeconds(1));
        when(emailChangeRequestRepository.findByUserAndValidTrue(user)).thenReturn(List.of(r));

        assertThrows(BadRequestException.class, () -> service.confirmEmailChange(user, "654321"));
        assertEquals("a@x.com", user.getEmail());
    }

    @Test
    void confirmEmailChange_alreadyConsumedByConcurrentRequest_throws400() {
        EmailChangeRequest r = pending("654321", NOW.plusSeconds(60));
        when(emailChangeRequestRepository.findByUserAndValidTrue(user)).thenReturn(List.of(r));
        when(emailChangeRequestRepository.consume(eq(r.getId()), any())).thenReturn(0);

        assertThrows(BadRequestException.class, () -> service.confirmEmailChange(user, "654321"));
        assertEquals("a@x.com", user.getEmail());
        verify(refreshTokenService, never()).revokeAll(any());
    }
}
