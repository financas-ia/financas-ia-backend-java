package com.example.financas.config.security;

import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.config.logging.CorrelationIdFilter;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regras de acesso do SecurityConfig para /actuator/** (com a cadeia e os filtros reais). Os endpoints do Actuator sao
 * simulados por um controller de teste: o que se valida aqui e a autorizacao, nao o conteudo.
 */
@WebMvcTest(controllers = ActuatorSecurityWebTest.StubActuator.class, properties = {
        "api.security.token.secret=test-access-secret-with-more-than-32-characters-01",
        "api.security.refresh-token.secret=test-refresh-secret-with-more-than-32-characters-02",
        "api.security.preauth.token=test-preauth-secret-with-more-than-32-characters-03"
})
@Import({SecurityConfig.class, SecurityFilter.class, PreAuthTokenFilter.class, CorrelationIdFilter.class,
        RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class,
        AccessTokenJwt.class, PreAuthTokenJwt.class, RestExceptionHandle.class, com.example.financas.config.ClockConfig.class,
        ActuatorSecurityWebTest.StubActuator.class})
class ActuatorSecurityWebTest {

    @RestController
    static class StubActuator {
        @GetMapping({"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness",
                "/actuator/health/db", "/actuator/info", "/actuator/metrics"})
        Map<String, String> ok() {
            return Map.of("status", "UP");
        }
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccessTokenJwt accessTokenJwt;

    @MockitoBean(name = "jpaMappingContext")
    private org.springframework.data.jpa.mapping.JpaMetamodelMappingContext jpaMappingContext;
    @MockitoBean
    private UserDetailsService userDetailsService;

    private String tokenFor(String email, RoleUser role) {
        User u = new User();
        u.setId(UUID.nameUUIDFromBytes(email.getBytes()));
        u.setEmail(email);
        u.setRole(role);
        when(userDetailsService.loadUserByUsername(email)).thenReturn(u);
        return accessTokenJwt.generateToken(email, u.getId(), role);
    }

    @Test
    void health_noToken_returns200() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void livenessAndReadiness_noToken_returns200() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }

    @Test
    void healthComponent_noToken_returns401() throws Exception {
        mockMvc.perform(get("/actuator/health/db")).andExpect(status().isUnauthorized());
    }

    @Test
    void info_noToken_returns401WithCorrelationIdHeader() throws Exception {
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Correlation-Id"));
    }

    @Test
    void info_userRole_returns403() throws Exception {
        String token = tokenFor("u@x.com", RoleUser.USER);

        mockMvc.perform(get("/actuator/info").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void infoAndMetrics_adminRole_returns200() throws Exception {
        String token = tokenFor("a@x.com", RoleUser.ADMIN);

        mockMvc.perform(get("/actuator/info").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    @Test
    void metrics_noToken_returns401() throws Exception {
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
    }

    @Test
    void notExposedEndpoints_noToken_neverReturn200() throws Exception {
        for (String path : new String[]{"/actuator/env", "/actuator/beans", "/actuator/heapdump",
                "/actuator/threaddump", "/actuator/loggers"}) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void notExposedEndpoints_admin_returns404() throws Exception {
        String token = tokenFor("a@x.com", RoleUser.ADMIN);

        for (String path : new String[]{"/actuator/env", "/actuator/beans", "/actuator/heapdump",
                "/actuator/threaddump", "/actuator/loggers"}) {
            mockMvc.perform(get(path).header("Authorization", "Bearer " + token)).andExpect(status().isNotFound());
        }
    }
}
