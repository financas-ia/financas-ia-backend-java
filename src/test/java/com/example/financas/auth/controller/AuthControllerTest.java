package com.example.financas.auth.controller;

import com.example.financas.auth.domain.dto.*;
import com.example.financas.auth.security.AuthAttemptService;
import com.example.financas.auth.service.AccountSecurityService;
import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.service.TwoFactorCodeService;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.springframework.security.authentication.BadCredentialsException;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

public class AuthControllerTest {

    @Mock
    private AuthService authService;

    @Mock
    private AuthAttemptService authAttemptService;

    @Mock
    private TwoFactorCodeService twoFactorCodeService;

    @Mock
    private AccountSecurityService accountSecurityService;

    @Mock
    private com.example.financas.auth.service.EmailVerificationService emailVerificationService;

    @org.mockito.Spy
    private com.example.financas.auth.security.ClientIpResolver clientIpResolver =
            new com.example.financas.auth.security.ClientIpResolver("");

    @InjectMocks
    private AuthController authController;

    private MockMvc mockMvc;

    private ObjectMapper objectMapper;

    @BeforeEach
    public void setup() {
        MockitoAnnotations.openMocks(this);
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
                .setControllerAdvice(new com.example.financas.shared.exception.RestExceptionHandle())
                .build();
        objectMapper = new ObjectMapper();
    }

    @Test
    void login_ShouldReturnLoginResponseDTO_WhenTwoFactorDisabled() throws Exception {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        LoginResponseDTO loginResponse = new LoginResponseDTO("accessToken", "refreshToken");
        Mockito.when(authService.login(any(LoginDTO.class), any())).thenReturn(loginResponse);

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginDTO)))
                .andExpect(status().isOk())
                .andExpect(content().json(objectMapper.writeValueAsString(loginResponse)));
    }

    @Test
    void login_ShouldReturnTwoFactorDTO_WhenTwoFactorEnabled() throws Exception {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        TwoFactorDTO twoFactorResponse = new TwoFactorDTO("preAuthToken");
        Mockito.when(authService.login(any(LoginDTO.class), any())).thenReturn(twoFactorResponse);

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginDTO)))
                .andExpect(status().isOk())
                .andExpect(content().json(objectMapper.writeValueAsString(twoFactorResponse)));
    }

    @Test
    void verifyTwoFactorCode_ShouldReturnLoginResponseDTO() throws Exception {
        TwoFactorDTO twoFactorDTO = new TwoFactorDTO("validCode");
        LoginResponseDTO loginResponse = new LoginResponseDTO("accessToken", "refreshToken");
        Mockito.when(authService.verifyTwoFactorCode(eq("validCode"), any(), any())).thenReturn(loginResponse);

        mockMvc.perform(post("/auth/verify-2fa")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(twoFactorDTO)))
                .andExpect(status().isOk())
                .andExpect(content().json(objectMapper.writeValueAsString(loginResponse)));
    }

    @Test
    void refreshToken_ShouldReturnLoginResponseDTO() throws Exception {
        RefreshTokenRequestDTO refreshTokenRequest = new RefreshTokenRequestDTO("validRefreshToken");
        LoginResponseDTO loginResponse = new LoginResponseDTO("newAccessToken", "newRefreshToken");
        Mockito.when(authService.refreshToken(eq("validRefreshToken"), any())).thenReturn(loginResponse);

        mockMvc.perform(post("/auth/refresh-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(refreshTokenRequest)))
                .andExpect(status().isOk())
                .andExpect(content().json(objectMapper.writeValueAsString(loginResponse)));
    }

    @Test
    void requestPasswordRecovery_ShouldReturnOk_WhenEmailExists() throws Exception {
        RecoveryPasswordDTO recoveryPasswordDTO = new RecoveryPasswordDTO("test@example.com");

        mockMvc.perform(post("/auth/request-password-recovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(recoveryPasswordDTO)))
                .andExpect(status().isOk())
                .andExpect(content().string("Password recovery email sent"));

        Mockito.verify(authService, Mockito.times(1)).forgotPassword(recoveryPasswordDTO.email());
    }

    @Test
    void requestPasswordRecovery_ShouldReturnOk_WhenEmailDoesNotExist() throws Exception {
        RecoveryPasswordDTO recoveryPasswordDTO = new RecoveryPasswordDTO("nonexistent@example.com");

        mockMvc.perform(post("/auth/request-password-recovery")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(recoveryPasswordDTO)))
                .andExpect(status().isOk())
                .andExpect(content().string("Password recovery email sent"));

        Mockito.verify(authService, Mockito.times(1)).forgotPassword(recoveryPasswordDTO.email());
    }

    @Test
    void resetPassword_ShouldReturnOk_WhenCodeIsValid() throws Exception {
        Mockito.when(authAttemptService.tryReservePasswordResetAttempt("test@example.com")).thenReturn(true);

        mockMvc.perform(post("/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\" Test@Example.com \",\"code\":\"012345\",\"newPassword\":\"newPassword123\"}"))
                .andExpect(status().isOk());

        Mockito.verify(authService).resetPassword("test@example.com", "012345", "newPassword123");
        Mockito.verify(authAttemptService).checkAndRecordPasswordResetIp("127.0.0.1");
        Mockito.verify(authAttemptService).releasePasswordResetAttempt("test@example.com");
    }

    private static final String RESET_BODY =
            "{\"email\":\"test@example.com\",\"code\":\"012345\",\"newPassword\":\"newPassword123\"}";

    @Test
    void resetPassword_ShouldReturnSame400WithoutTestingCode_WhenEmailCapIsReached() throws Exception {
        mockMvc.perform(post("/auth/reset-password").contentType(MediaType.APPLICATION_JSON).content(RESET_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired password recovery code"));

        Mockito.verifyNoInteractions(authService);
    }

    @Test
    void resetPassword_ShouldReturn429WithRetryAfter_WhenIpIsOverTheLimit() throws Exception {
        Mockito.doThrow(new com.example.financas.shared.exception.TooManyRequestsException("Too many attempts. Try again later", 120))
                .when(authAttemptService).checkAndRecordPasswordResetIp("127.0.0.1");

        mockMvc.perform(post("/auth/reset-password").contentType(MediaType.APPLICATION_JSON).content(RESET_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Retry-After", "120"));

        Mockito.verifyNoInteractions(authService);
        verify(authAttemptService, never()).tryReservePasswordResetAttempt(any());
    }

    @Test
    void resetPassword_ShouldReturnBadRequest_WhenCodeIsRejected() throws Exception {
        ResetPasswordDTO dto = new ResetPasswordDTO("test@example.com", "000000", "newPassword123");
        Mockito.when(authAttemptService.tryReservePasswordResetAttempt(dto.email())).thenReturn(true);
        Mockito.doThrow(new com.example.financas.shared.exception.dto.BadRequestException("Invalid or expired password recovery code"))
                .when(authService).resetPassword(dto.email(), dto.code(), dto.newPassword());

        mockMvc.perform(post("/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired password recovery code"));

        verify(authAttemptService, never()).releasePasswordResetAttempt(any());
    }

    @ParameterizedTest
    @CsvSource({
            "test@example.com,12345,newPassword123",
            "test@example.com,1234567,newPassword123",
            "test@example.com,12a456,newPassword123",
            "invalido,123456,newPassword123",
            "test@example.com,123456,fraca"
    })
    void resetPassword_ShouldReturnBadRequest_WhenBodyIsInvalid(String email, String code, String password) throws Exception {
        mockMvc.perform(post("/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ResetPasswordDTO(email, code, password))))
                .andExpect(status().isBadRequest());

        Mockito.verifyNoInteractions(authService);
    }

    @Test
    void login_ShouldResetEmailIpCounter_WhenCredentialsAreCorrect() throws Exception {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        Mockito.when(authService.login(any(LoginDTO.class), any())).thenReturn(new LoginResponseDTO("a", "r"));

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginDTO)))
                .andExpect(status().isOk());

        verify(authAttemptService).assertLoginAllowed("test@example.com", "127.0.0.1");
        verify(authAttemptService).resetLoginFailures("test@example.com", "127.0.0.1");
        verify(authAttemptService, never()).recordLoginFailure(any(), any());
    }

    @Test
    void login_ShouldRecordFailureAndReturn401_WhenCredentialsAreWrong() throws Exception {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "wrong");
        Mockito.when(authService.login(any(LoginDTO.class), any())).thenThrow(new BadCredentialsException("Bad credentials"));

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginDTO)))
                .andExpect(status().isUnauthorized());

        verify(authAttemptService).recordLoginFailure("test@example.com", "127.0.0.1");
        verify(authAttemptService, never()).resetLoginFailures(any(), any());
    }

    @Test
    void login_ShouldReturn429WithRetryAfter_WhenBlocked() throws Exception {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        Mockito.doThrow(new TooManyRequestsException("Too many attempts. Try again later", 300))
                .when(authAttemptService).assertLoginAllowed("test@example.com", "127.0.0.1");

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginDTO)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "300"));

        verify(authService, never()).login(any(), any());
    }

    @Test
    void requestPasswordRecovery_ShouldReturn429AndNotSendEmail_WhenBlocked() throws Exception {
        RecoveryPasswordDTO dto = new RecoveryPasswordDTO("test@example.com");
        Mockito.doThrow(new TooManyRequestsException("Too many attempts. Try again later", 1800))
                .when(authAttemptService).checkAndRecordRecovery("test@example.com", "127.0.0.1");

        mockMvc.perform(post("/auth/request-password-recovery").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "1800"));

        verify(authService, never()).forgotPassword(any());
    }

    @Test
    void requestPasswordRecovery_ShouldReturnBadRequest_WhenEmailIsInvalid() throws Exception {
        mockMvc.perform(post("/auth/request-password-recovery").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\"}"))
                .andExpect(status().isBadRequest());

        verify(authAttemptService, never()).checkAndRecordRecovery(any(), any());
    }

    @Test
    void verifyEmail_validToken_returns204() throws Exception {
        mockMvc.perform(post("/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"abc\"}"))
                .andExpect(status().isNoContent());

        verify(emailVerificationService).verify("abc");
    }

    @Test
    void verifyEmail_blankToken_returns400() throws Exception {
        mockMvc.perform(post("/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"\"}"))
                .andExpect(status().isBadRequest());

        verify(emailVerificationService, never()).verify(any());
    }

    @Test
    void resendVerification_blocked_returns429WithoutSending() throws Exception {
        Mockito.doThrow(new TooManyRequestsException("Too many attempts. Try again later", 1800))
                .when(authAttemptService).checkAndRecordVerificationResend("test@example.com", "127.0.0.1");

        mockMvc.perform(post("/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"test@example.com\"}"))
                .andExpect(status().isTooManyRequests());

        verify(emailVerificationService, never()).resend(any());
    }

    @Test
    void login_ShouldReturnBadRequest_WhenBodyIsInvalid() throws Exception {
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verify(authAttemptService, never()).assertLoginAllowed(any(), any());
    }

    @Test
    void login_ShouldReturn429AndNotLogin_WhenTwoFactorIsBlocked() throws Exception {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        Mockito.doThrow(new TooManyRequestsException("Too many attempts. Try again later", 900))
                .when(authAttemptService).assertTwoFactorAllowed("test@example.com");

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginDTO)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "900"));

        verify(authService, never()).login(any(), any());
        verify(authAttemptService, never()).recordLoginFailure(any(), any());
    }

    @Test
    void login_ShouldNotCountFailure_WhenInternalAuthenticationErrorHappens() throws Exception {
        LoginDTO loginDTO = new LoginDTO("test@example.com", "password");
        Mockito.when(authService.login(any(LoginDTO.class), any()))
                .thenThrow(new org.springframework.security.authentication.InternalAuthenticationServiceException("db down"));

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginDTO)))
                .andExpect(status().isUnauthorized());

        verify(authAttemptService, never()).recordLoginFailure(any(), any());
    }

    @Test
    void refreshToken_ShouldReturnBadRequest_WhenTokenWasReused() throws Exception {
        Mockito.when(authService.refreshToken(eq("used"), any()))
                .thenThrow(new com.example.financas.shared.exception.dto.BadRequestException("Refresh token has been invalidated"));

        mockMvc.perform(post("/auth/refresh-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequestDTO("used"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void refreshToken_ShouldReturnBadRequest_WhenBodyIsInvalid() throws Exception {
        mockMvc.perform(post("/auth/refresh-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"\"}"))
                .andExpect(status().isBadRequest());

        verify(authService, never()).refreshToken(any(), any());
    }

    @Test
    void logout_ShouldReturnNoContent_WhenTokenIsValid() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequestDTO("tok"))))
                .andExpect(status().isNoContent());

        verify(authService).logout(eq("tok"), any());
    }

    @Test
    void logout_ShouldReturnBadRequest_WhenTokenBelongsToAnotherUser() throws Exception {
        Mockito.doThrow(new com.example.financas.shared.exception.dto.BadRequestException("Invalid refresh token"))
                .when(authService).logout(eq("foreign"), any());

        mockMvc.perform(post("/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequestDTO("foreign"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void logout_ShouldReturnBadRequest_WhenBodyIsInvalid() throws Exception {
        mockMvc.perform(post("/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verify(authService, never()).logout(any(), any());
    }

    @Test
    void logoutAll_ShouldReturnNoContent() throws Exception {
        mockMvc.perform(post("/auth/logout-all"))
                .andExpect(status().isNoContent());

        verify(authService).logoutAll(any());
    }

    @Test
    void changePassword_weakNewPassword_returns400WithoutCallingService() throws Exception {
        mockMvc.perform(post("/auth/change-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Senha1234\",\"newPassword\":\"fraca\"}"))
                .andExpect(status().isBadRequest());
        verify(accountSecurityService, never()).changePassword(any(), any());
    }

    @Test
    void changePassword_valid_returns204() throws Exception {
        mockMvc.perform(post("/auth/change-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Senha1234\",\"newPassword\":\"Nova12345\"}"))
                .andExpect(status().isNoContent());
        verify(accountSecurityService).changePassword(any(), any());
    }

    @Test
    void requestEnableTwoFactor_blankPassword_returns400() throws Exception {
        mockMvc.perform(post("/auth/2fa/enable/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void confirmEnableTwoFactor_wrongCode_returns400() throws Exception {
        org.mockito.Mockito.doThrow(new com.example.financas.shared.exception.dto.BadRequestException("Invalid or expired code"))
                .when(accountSecurityService).confirmEnableTwoFactor(any(), eq("000000"));
        mockMvc.perform(post("/auth/2fa/enable/confirm").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"000000\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void requestEmailChange_invalidEmail_returns400() throws Exception {
        mockMvc.perform(post("/auth/change-email/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Senha1234\",\"newEmail\":\"nao-e-email\"}"))
                .andExpect(status().isBadRequest());
        verify(accountSecurityService, never()).requestEmailChange(any(), any());
    }

    @Test
    void requestEmailChange_emailWithSpacesAndUppercase_normalizesAndReturns204() throws Exception {
        mockMvc.perform(post("/auth/change-email/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Senha1234\",\"newEmail\":\"  NOVO@T.COM \"}"))
                .andExpect(status().isNoContent());
        verify(accountSecurityService).requestEmailChange(any(),
                org.mockito.ArgumentMatchers.argThat(dto -> "novo@t.com".equals(dto.newEmail())));
    }

    @Test
    void confirmEmailChange_valid_returns204() throws Exception {
        mockMvc.perform(post("/auth/change-email/confirm").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"123456\"}"))
                .andExpect(status().isNoContent());
    }
}
