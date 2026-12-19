package com.example.financas.db;

import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ponta a ponta da normalizacao de e-mail e CPF (filtros reais, RLS e PostgreSQL). */
@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class NormalizeEmailCpfIT extends PostgresIT {

    private static final String PASSWORD = "Senha1234";
    private static final AtomicInteger IP = new AtomicInteger(1);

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

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    private MockHttpServletRequestBuilder postJson(String url, Object body) throws Exception {
        String ip = "10.9." + (IP.incrementAndGet() / 250) + "." + (IP.get() % 250);
        return post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                });
    }

    private Map<String, String> signupBody(String email, String cpf) {
        return Map.of("email", email, "cpf", cpf, "name", "Ana", "password", PASSWORD,
                "dateOfBirth", "1990-01-01", "phoneNumber", "11999999999");
    }

    @Test
    void cadastroLoginRefreshERecuperacao_comGrafiasDiferentes_tratamMesmaIdentidade() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String email = "ana" + suffix + "@x.com";

        MvcResult created = mvc.perform(postJson("/users", signupBody(" " + email.toUpperCase() + " ", "529.982.247-25")))
                .andExpect(status().is2xxSuccessful()).andReturn();
        String body = created.getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(body, "$.id"));
        assertThat((String) JsonPath.read(body, "$.email")).isEqualTo(email);
        assertThat(body).doesNotContain("52998224725").doesNotContain("529.982.247-25");

        MvcResult login = mvc.perform(postJson("/auth/login", Map.of("email", email.toUpperCase(), "password", PASSWORD)))
                .andExpect(status().isOk()).andReturn();
        String loginBody = login.getResponse().getContentAsString();
        String access = JsonPath.read(loginBody, "$.acessToken");
        String refresh = JsonPath.read(loginBody, "$.refreshToken");

        MvcResult got = mvc.perform(get("/users/" + id).header("Authorization", "Bearer " + access))
                .andExpect(status().isOk()).andReturn();
        assertThat((String) JsonPath.read(got.getResponse().getContentAsString(), "$.email")).isEqualTo(email);
        assertThat(got.getResponse().getContentAsString()).contains("***.982.247-**");

        mvc.perform(postJson("/auth/refresh-token", Map.of("refreshToken", refresh))).andExpect(status().isOk());

        mvc.perform(postJson("/auth/request-password-recovery", Map.of("email", email.replace("@x.com", "@X.COM"))))
                .andExpect(status().isOk());
        verify(mailService, atLeastOnce()).sendResetPasswordEmail(eq(email), anyString());
    }

    @Test
    void cadastro_mesmoEmailOuCpfEmOutraGrafia_retorna409() throws Exception {
        String email = "dup" + UUID.randomUUID().toString().substring(0, 6) + "@x.com";
        String cpf = validCpf();
        String otherCpf = validCpf();
        mvc.perform(postJson("/users", signupBody(email, cpf))).andExpect(status().is2xxSuccessful());

        mvc.perform(postJson("/users", signupBody(email.toUpperCase(), otherCpf)))
                .andExpect(status().isConflict());
        String masked = cpf.substring(0, 3) + "." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-" + cpf.substring(9);
        mvc.perform(postJson("/users", signupBody("outro" + email, masked)))
                .andExpect(status().isConflict());
    }

    @Test
    void cadastro_cpfComDigitoVerificadorInvalido_retorna400() throws Exception {
        mvc.perform(postJson("/users", signupBody("inv" + UUID.randomUUID().toString().substring(0, 6) + "@x.com", "529.982.247-26")))
                .andExpect(status().isBadRequest());
    }

    private static String validCpf() {
        java.util.Random r = new java.util.Random();
        int[] d = new int[11];
        for (int i = 0; i < 9; i++) {
            d[i] = r.nextInt(10);
        }
        for (int j = 9; j < 11; j++) {
            int sum = 0;
            for (int i = 0; i < j; i++) {
                sum += d[i] * (j + 1 - i);
            }
            int mod = (sum * 10) % 11;
            d[j] = mod == 10 ? 0 : mod;
        }
        StringBuilder sb = new StringBuilder();
        for (int x : d) {
            sb.append(x);
        }
        return sb.toString();
    }
}
