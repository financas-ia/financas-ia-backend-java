package com.example.financas.config.security;

import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.controller.AuthController;
import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.controller.UserController;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.service.SavePhotoService;
import com.example.financas.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice web com a SecurityConfig e os filtros reais (nao usa standaloneSetup). */
@WebMvcTest(controllers = {UserController.class, AuthController.class,
        com.example.financas.admin.controller.AdminStatsController.class}, properties = {
        "api.security.token.secret=test-access-secret-with-more-than-32-characters-01",
        "api.security.refresh-token.secret=test-refresh-secret-with-more-than-32-characters-02",
        "api.security.preauth.token=test-preauth-secret-with-more-than-32-characters-03"
})
@Import({SecurityConfig.class, SecurityFilter.class, PreAuthTokenFilter.class,
        RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, com.example.financas.auth.security.ClientIpResolver.class,
        AccessTokenJwt.class, PreAuthTokenJwt.class, RestExceptionHandle.class, com.example.financas.config.ClockConfig.class})
class SecurityChainWebTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccessTokenJwt accessTokenJwt;
    @Autowired
    private PreAuthTokenJwt preAuthTokenJwt;
    @Autowired
    private List<FilterRegistrationBean<?>> registrations;

    // @EnableJpaAuditing fica em FinancasApplication e entra no slice; o mock evita exigir o metamodelo JPA.
    @MockitoBean(name = "jpaMappingContext")
    private org.springframework.data.jpa.mapping.JpaMetamodelMappingContext jpaMappingContext;
    @MockitoBean
    private UserDetailsService userDetailsService;
    @MockitoBean
    private UserService userService;
    @MockitoBean
    private com.example.financas.user.service.UserStatusService userStatusService;
    @MockitoBean
    private SavePhotoService savePhotoService;
    @MockitoBean
    private com.example.financas.admin.service.AdminStatsService adminStatsService;
    @MockitoBean
    private com.example.financas.user.service.AccountDeletionService accountDeletionService;
    @MockitoBean
    private AuthService authService;
    @MockitoBean
    private com.example.financas.auth.security.AuthAttemptService authAttemptService;
    @MockitoBean
    private com.example.financas.auth.service.TwoFactorCodeService twoFactorCodeService;
    @MockitoBean
    private com.example.financas.auth.service.AccountSecurityService accountSecurityService;
    @MockitoBean
    private com.example.financas.auth.service.EmailVerificationService emailVerificationService;

    private User user(String email, RoleUser role) {
        User u = new User();
        u.setId(UUID.nameUUIDFromBytes(email.getBytes()));
        u.setEmail(email);
        u.setRole(role);
        return u;
    }

    @Test
    void getUser_validJwtForDeletedUser_returns401Json() throws Exception {
        when(userDetailsService.loadUserByUsername("gone@x.com"))
                .thenThrow(new UsernameNotFoundException("Not found user"));
        String token = accessTokenJwt.generateToken("gone@x.com", java.util.UUID.nameUUIDFromBytes("gone@x.com".getBytes()), RoleUser.USER);

        mockMvc.perform(get("/users/" + UUID.randomUUID()).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("401 UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void getUser_noCredentials_returns401Json() throws Exception {
        mockMvc.perform(get("/users/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("401 UNAUTHORIZED"));
    }

    @Test
    void getUsers_userRole_returns403Json() throws Exception {
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(user("u@x.com", RoleUser.USER));
        String token = accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        mockMvc.perform(get("/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value("403 FORBIDDEN"));
    }

    @Test
    void getUsers_adminRole_returns200() throws Exception {
        when(userDetailsService.loadUserByUsername("a@x.com")).thenReturn(user("a@x.com", RoleUser.ADMIN));
        when(userService.findAllUsers(any(), any())).thenReturn(Page.empty());
        String token = accessTokenJwt.generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.ADMIN);

        mockMvc.perform(get("/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void getUsers_adminClaimButUserInDatabase_returns403() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        String token = accessTokenJwt.generateToken("u@x.com", u.getId(), RoleUser.ADMIN);

        mockMvc.perform(get("/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void getUsers_userClaimButAdminInDatabase_returns200() throws Exception {
        User u = user("a@x.com", RoleUser.ADMIN);
        when(userDetailsService.loadUserByUsername("a@x.com")).thenReturn(u);
        when(userService.findAllUsers(any(), any())).thenReturn(Page.empty());
        String token = accessTokenJwt.generateToken("a@x.com", u.getId(), RoleUser.USER);

        mockMvc.perform(get("/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void getUser_headerWithExtraSpaces_tokenIsExtractedAfterPrefix() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        String token = accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        mockMvc.perform(get("/users/" + u.getId()).header("Authorization", "Bearer   " + token + "  "))
                .andExpect(status().isOk());
    }

    @Test
    void getUser_headerWithoutBearerPrefix_returns401() throws Exception {
        String token = accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        mockMvc.perform(get("/users/" + UUID.randomUUID()).header("Authorization", token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void login_badCredentials_returns401Json() throws Exception {
        when(authService.login(any(), any())).thenThrow(new BadCredentialsException("Bad credentials"));

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"a@x.com\",\"password\":\"123456\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("401 UNAUTHORIZED"));
    }

    @Test
    void filterRegistrations_securityFilters_areDisabledAsGlobalServletFilters() {
        long disabled = registrations.stream()
                .filter(r -> r.getFilter() instanceof SecurityFilter || r.getFilter() instanceof PreAuthTokenFilter)
                .peek(r -> assertFalse(r.isEnabled()))
                .count();
        org.junit.jupiter.api.Assertions.assertEquals(2, disabled);
    }

    private static final String VERIFY_BODY = "{\"code\":\"123456\"}";

    @Test
    void verify2fa_validPreAuthTokenAndCorrectCode_returns200WithTokens() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        when(authService.verifyTwoFactorCode("123456", u, null))
                .thenReturn(new com.example.financas.auth.domain.dto.LoginResponseDTO("acc", "ref"));
        String token = preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acessToken").value("acc"))
                .andExpect(jsonPath("$.refreshToken").value("ref"));
    }

    @Test
    void verify2fa_noToken_returns401() throws Exception {
        mockMvc.perform(post("/auth/verify-2fa").contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("401 UNAUTHORIZED"));
    }

    @Test
    void verify2fa_invalidPreAuthToken_returns401() throws Exception {
        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer lixo")
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void verify2fa_expiredPreAuthToken_returns401() throws Exception {
        var past = java.time.Clock.fixed(java.time.Instant.now().minusSeconds(3600), java.time.ZoneOffset.UTC);
        String token = new PreAuthTokenJwt("test-preauth-secret-with-more-than-32-characters-03",
                java.time.Duration.ofMinutes(10), past).generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void verify2fa_preAuthTokenForDeletedUser_returns401() throws Exception {
        when(userDetailsService.loadUserByUsername("gone@x.com"))
                .thenThrow(new UsernameNotFoundException("Not found user"));
        String token = preAuthTokenJwt.generatePreAuthToken("gone@x.com", java.util.UUID.nameUUIDFromBytes("gone@x.com".getBytes()));

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void verify2fa_accessToken_returns401() throws Exception {
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(user("u@x.com", RoleUser.USER));
        String token = accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getUser_preAuthToken_returns401() throws Exception {
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(user("u@x.com", RoleUser.USER));
        String token = preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(get("/users/" + UUID.randomUUID()).header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void verify2fa_wrongCode_returns401WithGenericBody() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        when(authService.verifyTwoFactorCode(any(), any(), any()))
                .thenThrow(new BadCredentialsException("Invalid two-factor code"));
        String token = preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required or invalid credentials"));
    }

    @Test
    void login_blockedByRateLimit_returns429JsonWithRetryAfter() throws Exception {
        org.mockito.Mockito.doThrow(new com.example.financas.shared.exception.TooManyRequestsException("Too many attempts. Try again later", 240))
                .when(authAttemptService).assertLoginAllowed(any(), any());

        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"a@x.com\",\"password\":\"123456\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Retry-After", "240"))
                .andExpect(jsonPath("$.status").value("429 TOO_MANY_REQUESTS"));
    }

    @Test
    void verify2fa_fifthWrongCode_recordsFailureAndInvalidatesCode() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        when(authService.verifyTwoFactorCode(any(), any(), any()))
                .thenThrow(new BadCredentialsException("Invalid two-factor code"));
        when(authAttemptService.recordTwoFactorFailure("u@x.com")).thenReturn(5);
        when(authAttemptService.shouldInvalidateCode(5)).thenReturn(true);
        String token = preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized());

        org.mockito.Mockito.verify(twoFactorCodeService).invalidateCodes(u);
    }

    @Test
    void verify2fa_wrongCodeBelowLimit_doesNotInvalidateCode() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        when(authService.verifyTwoFactorCode(any(), any(), any()))
                .thenThrow(new BadCredentialsException("Invalid two-factor code"));
        String token = preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isUnauthorized());

        org.mockito.Mockito.verify(authAttemptService).recordTwoFactorFailure("u@x.com");
        org.mockito.Mockito.verify(twoFactorCodeService, org.mockito.Mockito.never()).invalidateCodes(any());
    }

    @Test
    void verify2fa_blockedTwoFactor_returns429BeforeCheckingCode() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        org.mockito.Mockito.doThrow(new com.example.financas.shared.exception.TooManyRequestsException("Too many attempts. Try again later", 600))
                .when(authAttemptService).assertTwoFactorAllowed("u@x.com");
        String token = preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(post("/auth/verify-2fa").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(VERIFY_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Retry-After", "600"));

        org.mockito.Mockito.verify(authService, org.mockito.Mockito.never()).verifyTwoFactorCode(any(), any(), any());
    }

    @Test
    void logout_noCredentials_returns401Json() throws Exception {
        mockMvc.perform(post("/auth/logout").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"r\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("401 UNAUTHORIZED"));
        mockMvc.perform(post("/auth/logout-all"))
                .andExpect(status().isUnauthorized());

        org.mockito.Mockito.verifyNoInteractions(authService);
    }

    @Test
    void logout_preAuthToken_returns401() throws Exception {
        String token = preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        mockMvc.perform(post("/auth/logout-all").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());

        org.mockito.Mockito.verifyNoInteractions(authService);
    }

    @Test
    void logoutAndLogoutAll_validAccessToken_return204() throws Exception {
        User u = user("u@x.com", RoleUser.USER);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        String token = accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"r\"}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/auth/logout-all").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        org.mockito.Mockito.verify(authService).logout("r", u);
        org.mockito.Mockito.verify(authService).logoutAll(u);
    }

    @Test
    void refreshToken_isPublicAndReuseReturns400Json() throws Exception {
        when(authService.refreshToken(eq("used"), any()))
                .thenThrow(new com.example.financas.shared.exception.dto.BadRequestException("Refresh token has been invalidated"));

        mockMvc.perform(post("/auth/refresh-token").contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"used\"}"))
                .andExpect(status().isBadRequest());
    }

    private org.springframework.test.web.servlet.ResultActions patchStatus(String email, RoleUser role) throws Exception {
        User u = user(email, role);
        when(userDetailsService.loadUserByUsername(email)).thenReturn(u);
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .patch("/users/" + UUID.randomUUID() + "/status")
                .header("Authorization", "Bearer " + accessTokenJwt.generateToken(email, u.getId(), u.getRole()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"BLOCKED\"}"));
    }

    @Test
    void patchUserStatus_userRole_returns403() throws Exception {
        patchStatus("u@x.com", RoleUser.USER).andExpect(status().isForbidden());

        org.mockito.Mockito.verifyNoInteractions(userStatusService);
    }

    @Test
    void patchUserStatus_adminRole_returns200() throws Exception {
        patchStatus("a@x.com", RoleUser.ADMIN).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions getAdminStats(String email, RoleUser role) throws Exception {
        User u = user(email, role);
        when(userDetailsService.loadUserByUsername(email)).thenReturn(u);
        return mockMvc.perform(get("/admin/stats")
                .header("Authorization", "Bearer " + accessTokenJwt.generateToken(email, u.getId(), u.getRole())));
    }

    @Test
    void adminStats_adminRole_returns200WithCounts() throws Exception {
        when(adminStatsService.getStats())
                .thenReturn(new com.example.financas.admin.domain.dto.AdminStatsDTO(10, 4));

        getAdminStats("a@x.com", RoleUser.ADMIN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").value(10))
                .andExpect(jsonPath("$.activeUsersLast30Days").value(4));
    }

    @Test
    void adminStats_userRole_returns403() throws Exception {
        getAdminStats("u@x.com", RoleUser.USER).andExpect(status().isForbidden());

        org.mockito.Mockito.verifyNoInteractions(adminStatsService);
    }

    @Test
    void adminStats_anonymous_returns401() throws Exception {
        mockMvc.perform(get("/admin/stats")).andExpect(status().isUnauthorized());

        org.mockito.Mockito.verifyNoInteractions(adminStatsService);
    }
}
