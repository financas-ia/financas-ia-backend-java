package com.example.financas.config.security;

import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.controller.AuthController;
import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.controller.UserController;
import com.example.financas.user.service.SavePhotoService;
import com.example.financas.user.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CORS nas duas cadeias, Swagger fechado e webhook publico, com SecurityConfig e filtros reais. */
@WebMvcTest(controllers = {UserController.class, AuthController.class}, properties = {
        "api.security.token.secret=test-access-secret-with-more-than-32-characters-01",
        "api.security.refresh-token.secret=test-refresh-secret-with-more-than-32-characters-02",
        "api.security.preauth.token=test-preauth-secret-with-more-than-32-characters-03",
        "app.cors.allowed-origins=https://app.test, https://admin.test",
        "springdoc.api-docs.enabled=false",
        "springdoc.swagger-ui.enabled=false"
})
@Import({SecurityConfig.class, CorsConfig.class, SecurityFilter.class, PreAuthTokenFilter.class,
        RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, com.example.financas.auth.security.ClientIpResolver.class,
        AccessTokenJwt.class, PreAuthTokenJwt.class, RestExceptionHandle.class, com.example.financas.config.ClockConfig.class})
class CorsWebTest {

    @Autowired
    private MockMvc mockMvc;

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

    @Test
    void preflight_originPermitida_returns200ComHeader() throws Exception {
        mockMvc.perform(options("/transactional")
                        .header("Origin", "https://app.test")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.test"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void preflight_originNaoListada_returns403() throws Exception {
        mockMvc.perform(options("/transactional")
                        .header("Origin", "https://evil.test")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void preflight_cadeiaPreAuth_seguraMesmaRegra() throws Exception {
        mockMvc.perform(options("/auth/verify-2fa")
                        .header("Origin", "https://admin.test")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://admin.test"));
        mockMvc.perform(options("/auth/verify-2fa")
                        .header("Origin", "https://evil.test")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void swagger_desligado_returns404() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
    }

    @Test
    void webhook_semJwt_naoRetorna401() throws Exception {
        // Sem controller no slice, 404/405 provam que a cadeia nao exige JWT (o segredo e validado no controller).
        int status = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/pluggy/webhook").contentType("application/json").content("{}"))
                .andReturn().getResponse().getStatus();
        assertThat(status).isNotIn(401, 403);
    }

    @Test
    void corsConfigurationSource_vazia_naoPermiteNenhumaOrigin() {
        CorsConfigurationSource source = new CorsConfig().corsConfigurationSource("");
        CorsConfiguration cfg = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/x"));
        assertThat(cfg).isNotNull();
        assertThat(cfg.getAllowedOrigins()).isEmpty();
    }

    @Test
    void corsConfigurationSource_comCuringa_ignoraCuringa() {
        CorsConfigurationSource source = new CorsConfig().corsConfigurationSource("*, https://a.test");
        CorsConfiguration cfg = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/x"));
        assertThat(cfg.getAllowedOrigins()).containsExactly("https://a.test");
        assertThat(cfg.getAllowCredentials()).isTrue();
    }

    @Test
    void corsConfigurationSource_qualquerConfig_expoeRetryAfterEContentDisposition() {
        CorsConfigurationSource source = new CorsConfig().corsConfigurationSource("https://a.test");
        CorsConfiguration cfg = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/x"));
        assertThat(cfg.getExposedHeaders()).containsExactly("Retry-After", "Content-Disposition");
    }
}
