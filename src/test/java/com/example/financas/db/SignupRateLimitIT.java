package com.example.financas.db;

import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
import org.junit.jupiter.api.Test;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Limite de cadastros por IP, ponta a ponta, com o IP vindo do cabecalho do CDN. */
@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "auth.rate-limit.signup.max-per-ip=2",
        "auth.rate-limit.client-ip-header=CF-Connecting-IP"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class SignupRateLimitIT extends PostgresIT {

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

    private ResultActions signup(String ip, String email, String cpf) throws Exception {
        Map<String, String> body = Map.of("email", email, "cpf", cpf, "name", "Ana", "password", "Senha1234",
                "dateOfBirth", "1990-01-01", "phoneNumber", "11999999999");
        return mvc.perform(post("/users").header("CF-Connecting-IP", ip)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @Test
    void cadastro_acimaDoLimiteDoIp_retorna429SemCriarContaESemAfetarOutroIp() throws Exception {
        signup("203.0.113.1", "limite1@x.com", "862.883.667-57").andExpect(status().isCreated());
        signup("203.0.113.1", "limite2@x.com", "275.484.389-23").andExpect(status().isCreated());

        signup("203.0.113.1", "limite3@x.com", "935.411.347-80")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        // Outro IP segue livre, e a conta recusada nao foi criada (senao seria 409).
        signup("203.0.113.2", "limite3@x.com", "935.411.347-80").andExpect(status().isCreated());
    }
}
