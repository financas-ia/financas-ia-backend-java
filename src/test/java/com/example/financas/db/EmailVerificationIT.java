package com.example.financas.db;

import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Verificacao de e-mail ligada, ponta a ponta (rotas publicas, RLS e PostgreSQL). */
@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "account.email-verification.enabled=true"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class EmailVerificationIT extends PostgresIT {

    private static final String PASSWORD = "Senha1234";

    @MockitoBean
    private RedisChatMemoryRepository redisChatMemoryRepository;
    @MockitoBean
    private ChatMemory chatMemory;
    @MockitoBean
    private ChatClient chatClient;
    @MockitoBean
    private MailService mailService;

    @Autowired
    private MockMvc mvc;

    private final ObjectMapper json = new ObjectMapper();

    private ResultActions postJson(String url, Object body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .with(r -> {
                    r.setRemoteAddr("10.158.0.1");
                    return r;
                }));
    }

    @Test
    void cadastroSoLogaDepoisDeConfirmarOEmail_eOLinkValeUmaVez() throws Exception {
        String email = "verifica158@x.com";
        postJson("/users", Map.of("email", email, "cpf", "390.533.447-05", "name", "Ana", "password", PASSWORD,
                "dateOfBirth", "1990-01-01", "phoneNumber", "11999999999"))
                .andExpect(status().is2xxSuccessful());

        Map<String, String> login = Map.of("email", email, "password", PASSWORD);
        postJson("/auth/login", login).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Email not verified"));

        postJson("/auth/resend-verification", Map.of("email", email)).andExpect(status().isNoContent());

        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailService, timeout(5000).times(2)).sendEmailVerificationEmail(eq(email), token.capture());
        // O reenvio invalida o link anterior.
        postJson("/auth/verify-email", Map.of("token", token.getAllValues().get(0))).andExpect(status().isBadRequest());

        postJson("/auth/verify-email", Map.of("token", token.getAllValues().get(1))).andExpect(status().isNoContent());
        postJson("/auth/login", login).andExpect(status().isOk());
        postJson("/auth/verify-email", Map.of("token", token.getAllValues().get(1))).andExpect(status().isBadRequest());
    }
}
