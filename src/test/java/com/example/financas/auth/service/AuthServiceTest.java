package com.example.financas.auth.service;

import com.example.financas.auth.domain.dto.LoginDTO;
import com.example.financas.auth.domain.dto.LoginResponseDTO;
import com.example.financas.auth.domain.dto.TwoFactorDTO;
import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private AccessTokenJwt accessTokenJwt;

    @Mock
    private PreAuthTokenJwt preAuthTokenJwt;

    @Mock
    private TwoFactorCodeService twoFactorCodeService;

    @Mock
    private BCryptPasswordEncoder bCryptPasswordEncoder;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private PasswordRecoveryService passwordRecoveryService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    @org.mockito.Spy
    private java.time.Clock clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-20T12:00:00Z"), java.time.ZoneOffset.UTC);

    @Mock
    private com.example.financas.auth.service.EmailVerificationService emailVerificationService;

    @InjectMocks
    private AuthService authService;

    private User pendingDeletion(java.time.Instant purgeAfter) {
        User u = new User();
        u.setId(java.util.UUID.randomUUID());
        u.setEmail("p@x.com");
        u.setDeletedAt(java.time.Instant.parse("2026-12-10T12:00:00Z"));
        u.setPurgeAfter(purgeAfter);
        return u;
    }

    @Test
    void login_accountInGracePeriod_reactivatesAndStartsSession() {
        User principal = pendingDeletion(java.time.Instant.parse("2027-01-09T12:00:00Z"));
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null));
        when(userRepository.findById(principal.getId())).thenReturn(java.util.Optional.of(principal));
        when(userRepository.saveAndFlush(principal)).thenReturn(principal);
        when(refreshTokenService.startSession(principal, "UA")).thenReturn("refresh");
        when(accessTokenJwt.generateToken("p@x.com", principal.getId(), principal.getRole())).thenReturn("access");

        LoginResponseDTO response = (LoginResponseDTO) authService.login(new LoginDTO("p@x.com", "pw"), "UA");

        assertNull(principal.getDeletedAt());
        assertNull(principal.getPurgeAfter());
        assertEquals("access", response.accessToken());
    }

    @Test
    void login_unverifiedEmail_throwsForbiddenWithoutSessionOrReactivation() {
        User principal = pendingDeletion(java.time.Instant.parse("2027-01-09T12:00:00Z"));
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null));
        org.mockito.Mockito.doThrow(new com.example.financas.shared.exception.ForbiddenException("Email not verified"))
                .when(emailVerificationService).requireVerified(principal);

        assertThrows(com.example.financas.shared.exception.ForbiddenException.class,
                () -> authService.login(new LoginDTO("p@x.com", "pw"), "UA"));

        verify(refreshTokenService, never()).startSession(any(), any());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void login_gracePeriodExpired_throwsBadCredentialsWithoutStartingSession() {
        User principal = pendingDeletion(java.time.Instant.parse("2026-12-20T12:00:00Z"));
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null));
        when(userRepository.findById(principal.getId())).thenReturn(java.util.Optional.of(principal));

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class,
                () -> authService.login(new LoginDTO("p@x.com", "pw"), "UA"));

        verify(refreshTokenService, never()).startSession(any(), any());
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void login_anonymizedAccount_throwsBadCredentials() {
        User principal = pendingDeletion(java.time.Instant.parse("2027-01-09T12:00:00Z"));
        principal.setAnonymizedAt(java.time.Instant.parse("2026-12-15T12:00:00Z"));
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null));
        when(userRepository.findById(principal.getId())).thenReturn(java.util.Optional.of(principal));

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class,
                () -> authService.login(new LoginDTO("p@x.com", "pw"), "UA"));
    }

    @Test
    void login_reactivationConflictsWithNewAccount_throwsBadCredentials() {
        User principal = pendingDeletion(java.time.Instant.parse("2027-01-09T12:00:00Z"));
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(principal, null));
        when(userRepository.findById(principal.getId())).thenReturn(java.util.Optional.of(principal));
        when(userRepository.saveAndFlush(principal)).thenThrow(new org.springframework.dao.DataIntegrityViolationException("uk"));

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class,
                () -> authService.login(new LoginDTO("p@x.com", "pw"), "UA"));
    }

    @Test
    void login_TwoFactorDisabled_ShouldReturnLoginResponseDTO() {
        // Given
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        User user = mock(User.class);
        when(user.isTwoFactorEnabled()).thenReturn(false);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(user, null));
        when(refreshTokenService.startSession(user, "UA")).thenReturn("refreshToken");
        when(accessTokenJwt.generateToken(user.getEmail(), user.getId(), user.getRole())).thenReturn("accessToken");

        // When
        LoginResponseDTO response = (LoginResponseDTO) authService.login(loginDTO, "UA");

        // Then
        verify(refreshTokenService).startSession(user, "UA");
        verify(refreshTokenService, never()).revokeAll(any());
        verify(userRepository).updateLastLoginAt(user.getId(), clock.instant());
        assertEquals("accessToken", response.accessToken());
        assertEquals("refreshToken", response.refreshToken());
    }

    @Test
    void login_TwoFactorDisabled_ShouldWriteRefreshTokenInSystemContext() {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        User user = mock(User.class);
        when(user.isTwoFactorEnabled()).thenReturn(false);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(user, null));
        java.util.concurrent.atomic.AtomicReference<com.example.financas.config.db.DbContext.Resolved> seen =
                new java.util.concurrent.atomic.AtomicReference<>();
        doAnswer(inv -> {
            seen.set(com.example.financas.config.db.DbContext.resolve().orElse(null));
            return "refreshToken";
        }).when(refreshTokenService).startSession(user, null);

        authService.login(loginDTO, null);

        assertNotNull(seen.get());
        assertTrue(seen.get().system());
        assertEquals("auth:login", seen.get().reason());
    }

    @Test
    void login_TwoFactorEnabled_ShouldReturnTwoFactorDTO() {
        // Given
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");

        User user = mock(User.class);
        when(user.getEmail()).thenReturn("test@example.com");
        when(user.isTwoFactorEnabled()).thenReturn(true);

        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(user, null));

        when(twoFactorCodeService.generateTwoFactorCode()).thenReturn("123456");

        when(preAuthTokenJwt.generatePreAuthToken(user.getEmail(), user.getId())).thenReturn("preAuthToken");

        // When
        TwoFactorDTO response = (TwoFactorDTO) authService.login(loginDTO, null);

        // Then
        verify(twoFactorCodeService).generateTwoFactorCode();
        verify(twoFactorCodeService).saveTwoFactorCode(eq(user), anyString());
        verify(twoFactorCodeService).sendTwoFactorCode(eq(user.getEmail()), anyString());

        assertEquals("preAuthToken", response.code());
        verify(userRepository, never()).updateLastLoginAt(any(), any());
    }

    @Test
    void verifyTwoFactorCode_ValidCode_ShouldReturnLoginResponseDTO() {
        // Given
        User user = mock(User.class);
        when(refreshTokenService.startSession(user, "UA")).thenReturn("refreshToken");
        when(accessTokenJwt.generateToken(user.getEmail(), user.getId(), user.getRole())).thenReturn("accessToken");

        // When
        LoginResponseDTO response = authService.verifyTwoFactorCode("validCode", user, "UA");

        // Then
        verify(refreshTokenService).startSession(user, "UA");
        verify(userRepository).updateLastLoginAt(user.getId(), clock.instant());
        assertEquals("accessToken", response.accessToken());
        assertEquals("refreshToken", response.refreshToken());
    }

    @Test
    void verifyTwoFactorCode_InvalidCode_ShouldThrowBadCredentialsAndNotIssueTokens() {
        // Given
        User user = mock(User.class);
        org.mockito.Mockito.doThrow(new org.springframework.security.authentication.BadCredentialsException("Invalid two-factor code"))
                .when(twoFactorCodeService).validTwoFactorCode(user, "invalidCode");

        // When & Then
        assertThrows(org.springframework.security.authentication.BadCredentialsException.class,
                () -> authService.verifyTwoFactorCode("invalidCode", user, "UA"));
        verifyNoInteractions(refreshTokenService, accessTokenJwt);
    }

    @Test
    void refreshToken_ValidToken_ShouldReturnLoginResponseDTO() {
        User user = mock(User.class);
        when(user.getEmail()).thenReturn("test@example.com");
        when(refreshTokenService.rotate("validToken", "UA"))
                .thenReturn(new RefreshTokenService.Rotation(user, "newRefreshToken"));
        when(accessTokenJwt.generateToken("test@example.com", user.getId(), user.getRole())).thenReturn("newAccessToken");

        LoginResponseDTO response = authService.refreshToken("validToken", "UA");

        assertEquals("newAccessToken", response.accessToken());
        assertEquals("newRefreshToken", response.refreshToken());
        verify(userRepository).updateLastLoginAt(user.getId(), clock.instant());
    }

    private User userWithRole(RoleUser role) {
        User u = new User();
        u.setId(java.util.UUID.randomUUID());
        u.setEmail("r@x.com");
        u.setRole(role);
        return u;
    }

    @ParameterizedTest
    @EnumSource(RoleUser.class)
    void login_twoFactorDisabled_issuesAccessTokenWithUserRole(RoleUser role) {
        User user = userWithRole(role);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(user, null));

        authService.login(new LoginDTO("r@x.com", "pw"), "UA");

        verify(accessTokenJwt).generateToken("r@x.com", user.getId(), role);
    }

    @Test
    void verifyTwoFactorCode_admin_issuesAccessTokenWithAdminRole() {
        User user = userWithRole(RoleUser.ADMIN);

        authService.verifyTwoFactorCode("123456", user, "UA");

        verify(accessTokenJwt).generateToken("r@x.com", user.getId(), RoleUser.ADMIN);
    }

    @Test
    void refreshToken_roleChangedInDatabase_issuesAccessTokenWithCurrentRole() {
        User user = userWithRole(RoleUser.ADMIN);
        when(refreshTokenService.rotate("t", null)).thenReturn(new RefreshTokenService.Rotation(user, "r"));

        authService.refreshToken("t", null);

        verify(accessTokenJwt).generateToken("r@x.com", user.getId(), RoleUser.ADMIN);
    }

    @Test
    void refreshToken_reuseDetected_throwsBadRequestAfterRotation() {
        when(refreshTokenService.rotate("used", null)).thenReturn(null);

        assertThrows(BadRequestException.class, () -> authService.refreshToken("used", null));

        verifyNoInteractions(accessTokenJwt, userRepository);
    }

    @Test
    void refreshToken_invalidToken_propagatesBadRequest() {
        when(refreshTokenService.rotate("bad", null)).thenThrow(new BadRequestException("Invalid refresh token"));

        assertThrows(BadRequestException.class, () -> authService.refreshToken("bad", null));
    }

    @Test
    void refreshToken_runsInSystemContext() {
        java.util.concurrent.atomic.AtomicReference<com.example.financas.config.db.DbContext.Resolved> seen =
                new java.util.concurrent.atomic.AtomicReference<>();
        User user = mock(User.class);
        when(refreshTokenService.rotate("t", null)).thenAnswer(inv -> {
            seen.set(com.example.financas.config.db.DbContext.resolve().orElse(null));
            return new RefreshTokenService.Rotation(user, "r");
        });

        authService.refreshToken("t", null);

        assertTrue(seen.get().system());
        assertEquals("auth:refresh", seen.get().reason());
    }

    @Test
    void logout_delegatesToRevokeSession() {
        User user = mock(User.class);

        authService.logout("token", user);

        verify(refreshTokenService).revokeSession("token", user);
    }

    @Test
    void logout_foreignToken_propagatesBadRequest() {
        User user = mock(User.class);
        doThrow(new BadRequestException("Invalid refresh token")).when(refreshTokenService).revokeSession("foreign", user);

        assertThrows(BadRequestException.class, () -> authService.logout("foreign", user));
    }

    @Test
    void logoutAll_revokesAllUserSessions() {
        User user = mock(User.class);

        authService.logoutAll(user);

        verify(refreshTokenService).revokeAll(user);
    }

    @Test
    void forgotPassword_UserExists_ShouldSendRecoveryEmail() {
        // Given
        String email = "test@example.com";
        User user = mock(User.class);
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
        when(passwordRecoveryService.generateRecoveryToken(user)).thenReturn("recoveryToken");

        // When
        authService.forgotPassword(email);

        // Then
        verify(passwordRecoveryService).invalidAllTokens(user);
        verify(passwordRecoveryService).generateRecoveryToken(user);
        verify(passwordRecoveryService).sendRecoveryEmail(user, "recoveryToken");
    }

    @Test
    void forgotPassword_UserDoesNotExist_ShouldDoNothing() {
        // Given
        String email = "nonexistent@example.com";
        when(userRepository.findByEmail(email)).thenReturn(Optional.empty());

        // When
        authService.forgotPassword(email);

        // Then
        verify(passwordRecoveryService, never()).invalidAllTokens(any());
        verify(passwordRecoveryService, never()).generateRecoveryToken(any());
        verify(passwordRecoveryService, never()).sendRecoveryEmail(any(), any());
    }

    @Test
    void resetPassword_ValidToken_ShouldResetPassword() {
        // Given
        String token = "validToken";
        String newPassword = "newPassword123";
        PasswordRecovery passwordRecovery = mock(PasswordRecovery.class);
        User user = mock(User.class);

        when(passwordRecoveryService.validateAndGetToken(token)).thenReturn(passwordRecovery);
        when(passwordRecovery.getUser()).thenReturn(user);
        when(bCryptPasswordEncoder.encode(newPassword)).thenReturn("hashedPassword");

        // When
        authService.resetPassword(token, newPassword);

        // Then
        verify(user).setPassword("hashedPassword");
        verify(userRepository).save(user);
        verify(passwordRecoveryService).completeRecovery(passwordRecovery);
        verify(refreshTokenService).revokeAll(user);
        verify(passwordRecoveryService).invalidAllTokens(user);
    }

    @Test
    void resetPassword_invalidToken_revokesNothing() {
        when(passwordRecoveryService.validateAndGetToken("bad")).thenThrow(new NotFoundException("x"));

        assertThrows(NotFoundException.class, () -> authService.resetPassword("bad", "newPassword123"));

        verifyNoInteractions(refreshTokenService);
        verify(passwordRecoveryService, never()).invalidAllTokens(any());
    }

    @Test
    void login_twoFactorEmailFails_invalidatesCodeAndPropagates() {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        User user = mock(User.class);
        when(user.getEmail()).thenReturn("test@example.com");
        when(user.isTwoFactorEnabled()).thenReturn(true);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(user, null));
        when(twoFactorCodeService.generateTwoFactorCode()).thenReturn("123456");
        doThrow(new RuntimeException("smtp down")).when(twoFactorCodeService)
                .sendTwoFactorCode("test@example.com", "123456");

        assertThrows(RuntimeException.class, () -> authService.login(loginDTO, null));

        verify(twoFactorCodeService).invalidateCodes(user);
        verifyNoInteractions(preAuthTokenJwt);
    }

    @Test
    void resetPassword_InvalidToken_ShouldThrowException() {
        // Given
        String token = "invalidToken";
        String newPassword = "newPassword123";
        when(passwordRecoveryService.validateAndGetToken(token)).thenThrow(new RuntimeException("Invalid token"));

        // When & Then
        RuntimeException exception = assertThrows(RuntimeException.class, () -> authService.resetPassword(token, newPassword));
        assertEquals("Invalid token", exception.getMessage());
        verify(userRepository, never()).save(any());
        verify(passwordRecoveryService, never()).completeRecovery(any());
    }

    private User blocked() {
        User u = new User();
        u.setId(java.util.UUID.randomUUID());
        u.setEmail("b@x.com");
        u.setStatus(com.example.financas.user.domain.enums.UserStatus.BLOCKED);
        return u;
    }

    @Test
    void login_blockedUser_throwsBadCredentialsWithoutSessionOrCode() {
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(new UsernamePasswordAuthenticationToken(blocked(), null));

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class,
                () -> authService.login(new LoginDTO("b@x.com", "pw"), "UA"));

        verifyNoInteractions(refreshTokenService, twoFactorCodeService, accessTokenJwt, preAuthTokenJwt);
    }

    @Test
    void verifyTwoFactorCode_blockedUser_throwsBadCredentials() {
        User user = blocked();

        assertThrows(org.springframework.security.authentication.BadCredentialsException.class,
                () -> authService.verifyTwoFactorCode("123456", user, "UA"));

        verifyNoInteractions(refreshTokenService, twoFactorCodeService, accessTokenJwt);
    }

    @Test
    void forgotPassword_blockedUser_sendsNothing() {
        when(userRepository.findByEmail("b@x.com")).thenReturn(Optional.of(blocked()));

        authService.forgotPassword("b@x.com");

        verifyNoInteractions(passwordRecoveryService);
    }

    @Test
    void resetPassword_blockedUser_throwsNotFoundWithoutChangingPassword() {
        PasswordRecovery passwordRecovery = mock(PasswordRecovery.class);
        when(passwordRecovery.getUser()).thenReturn(blocked());
        when(passwordRecoveryService.validateAndGetToken("t")).thenReturn(passwordRecovery);

        assertThrows(NotFoundException.class, () -> authService.resetPassword("t", "newPassword123"));

        verify(userRepository, never()).save(any());
    }
}
