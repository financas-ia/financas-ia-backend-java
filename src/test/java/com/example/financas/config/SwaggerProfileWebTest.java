package com.example.financas.config;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Contrato minimo do OpenAPI: sobe no profile dev e some sem ele (base segura).
class SwaggerProfileWebTest {

    @Nested
    @SpringBootTest(properties = "spring.config.import=")
    @ActiveProfiles({"dev", "test"})
    class ComProfileDev extends Mocks {

        @Autowired
        WebApplicationContext context;

        @Test
        void apiDocs_profileDev_retorna200ComRotas() throws Exception {
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .apply(SecurityMockMvcConfigurers.springSecurity()).build();
            mvc.perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paths['/auth/login']").exists())
                    .andExpect(jsonPath("$.paths['/users']").exists())
                    .andExpect(jsonPath("$.components.schemas.AccountResponseDTO.properties.itemId.description")
                            .isNotEmpty())
                    .andExpect(jsonPath("$.components.schemas.AccountResponseDTO.properties.active.description")
                            .isNotEmpty());
        }
    }

    @Nested
    @SpringBootTest(properties = "spring.config.import=")
    @ActiveProfiles("test")
    class SemProfileDev extends Mocks {

        @Autowired
        WebApplicationContext context;

        @Test
        void apiDocs_semProfileDev_naoExpoeDocumentacao() throws Exception {
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .apply(SecurityMockMvcConfigurers.springSecurity()).build();
            int status = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getStatus();
            org.assertj.core.api.Assertions.assertThat(status).isIn(404, 500);
            org.assertj.core.api.Assertions.assertThat(
                    mvc.perform(get("/swagger-ui/index.html")).andReturn().getResponse().getStatus()).isIn(404, 500);
        }
    }

    abstract static class Mocks {
        @MockitoBean
        RedisChatMemoryRepository redisChatMemoryRepository;
        @MockitoBean
        ChatMemory chatMemory;
        @MockitoBean
        ChatClient chatClient;
    }
}
