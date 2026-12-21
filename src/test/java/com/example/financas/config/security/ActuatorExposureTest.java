package com.example.financas.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exposicao real do Actuator (contexto completo): so health publico; info e metrics so ADMIN; o resto nao existe. */
@SpringBootTest(properties = {
        "spring.config.import=",
        "management.health.redis.enabled=false",
        "management.health.minio.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ActuatorExposureTest {

    @MockitoBean
    private RedisChatMemoryRepository redisChatMemoryRepository;

    @MockitoBean
    private ChatMemory chatMemory;

    @MockitoBean
    private ChatClient chatClient;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void liveness_noToken_returns200WithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    void env_noToken_returns401() throws Exception {
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void exposure_configuredEndpoints_areOnlyHealthInfoAndMetrics(@Autowired Environment env) {
        // Autorizacao por papel (ADMIN/USER) fica no ActuatorSecurityWebTest; aqui se prova a exposicao real.
        assertThat(env.getProperty("management.endpoints.web.exposure.include").split("\\s*,\\s*"))
                .containsExactlyInAnyOrder("health", "info", "metrics");
    }
}
