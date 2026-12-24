package com.example.financas.db;

import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

/** Recuperacao de senha por codigo (#172) ponta a ponta, com RLS e PostgreSQL. */
@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PasswordRecoveryOtpIT extends PostgresIT {

    private static final String PASSWORD = "Senha1234";
    private static final String NEW_PASSWORD = "Nova12345";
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
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager txManager;

    private final ObjectMapper json = new ObjectMapper();

    private MvcResult postJson(String url, Object body) throws Exception {
        int n = IP.incrementAndGet();
        return postFrom("10.7." + (n / 250) + "." + (n % 250), url, body);
    }

    private MvcResult postFrom(String ip, String url, Object body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                })).andReturn();
    }

    private static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    private String signup() throws Exception {
        String email = "o" + UUID.randomUUID().toString().substring(0, 8) + "@t.com";
        assertThat(status(postJson("/users", Map.of("email", email, "cpf", validCpf(), "name", "Pessoa",
                "password", PASSWORD, "dateOfBirth", "1990-01-01", "phoneNumber", "11999999999")))).isBetween(200, 299);
        return email;
    }

    private String requestCode(String email) throws Exception {
        reset(mailService);
        assertThat(status(postJson("/auth/request-password-recovery", Map.of("email", email)))).isEqualTo(200);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailService, timeout(5000)).sendResetPasswordEmail(eq(email), code.capture());
        assertThat(code.getValue()).matches("\\d{6}");
        return code.getValue();
    }

    private MvcResult resetPassword(String email, String code) throws Exception {
        return postJson("/auth/reset-password", Map.of("email", email, "code", code, "newPassword", NEW_PASSWORD));
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    private int login(String email, String password) throws Exception {
        return status(postJson("/auth/login", Map.of("email", email, "password", password)));
    }

    private int attemptsOf(String email) {
        return SystemContext.run("test:recovery-otp", () -> new TransactionTemplate(txManager).execute(s ->
                jdbc.queryForObject("SELECT r.attempts FROM password_recovery r JOIN users u ON u.id = r.user_id "
                        + "WHERE u.email = ? AND r.valid", Integer.class, email)));
    }

    @Test
    void cincoCodigosErrados_depoisOCertoDa400ESenhaNaoMuda() throws Exception {
        String email = signup();
        String code = requestCode(email);

        for (int i = 0; i < 5; i++) {
            assertThat(status(resetPassword(email, wrong(code)))).isEqualTo(400);
        }

        assertThat(attemptsOf(email)).isEqualTo(5);
        assertThat(status(resetPassword(email, code))).isEqualTo(400);
        assertThat(login(email, PASSWORD)).isEqualTo(200);
        assertThat(login(email, NEW_PASSWORD)).isEqualTo(401);
    }

    @Test
    void emailSemConta_respondeIgualACodigoErrado() throws Exception {
        String email = signup();
        String code = requestCode(email);

        MvcResult wrongCode = resetPassword(email, wrong(code));
        MvcResult noAccount = resetPassword("ninguem" + UUID.randomUUID().toString().substring(0, 6) + "@t.com", code);

        assertThat(status(wrongCode)).isEqualTo(400);
        assertThat(status(noAccount)).isEqualTo(400);
        assertThat(noAccount.getResponse().getContentAsString())
                .isEqualTo(wrongCode.getResponse().getContentAsString())
                .contains("Invalid or expired password recovery code");
    }

    @Test
    void codigoNovoInvalidaOAnteriorEValeUmaVezSo() throws Exception {
        String email = signup();
        String first = requestCode(email);
        String second = requestCode(email);

        if (!first.equals(second)) {
            assertThat(status(resetPassword(email, first))).isEqualTo(400);
        }
        assertThat(status(resetPassword(email, second))).isEqualTo(200);
        assertThat(status(resetPassword(email, second))).isEqualTo(400);
        assertThat(login(email, NEW_PASSWORD)).isEqualTo(200);
    }

    @Test
    void pedidosEmParalelo_naoPassamDeCincoTentativas() throws Exception {
        String email = signup();
        String code = requestCode(email);
        Callable<Integer> attempt = () -> status(resetPassword(email, wrong(code)));

        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            for (Future<Integer> result : pool.invokeAll(java.util.Collections.nCopies(20, attempt))) {
                assertThat(result.get()).isEqualTo(400);
            }
        }

        assertThat(attemptsOf(email)).isEqualTo(5);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:recovery-otp", () -> new TransactionTemplate(txManager).execute(s -> action.get()));
    }

    @Test
    void codigoVencido_da400ESenhaNaoMuda() throws Exception {
        String email = signup();
        String code = requestCode(email);
        asSystem(() -> jdbc.update("UPDATE password_recovery SET expiration_date = now() - interval '1 minute' "
                + "WHERE user_id = (SELECT id FROM users WHERE email = ?)", email));

        assertThat(status(resetPassword(email, code))).isEqualTo(400);
        assertThat(login(email, PASSWORD)).isEqualTo(200);
    }

    @Test
    void contaComExclusaoPendente_naoRecebeCodigoNemRedefine() throws Exception {
        String email = signup();
        String code = requestCode(email);
        String access = body(postJson("/auth/login", Map.of("email", email, "password", PASSWORD))).get("acessToken").asString();
        assertThat(mvc.perform(delete("/users/me").header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", PASSWORD))))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        reset(mailService);

        assertThat(status(resetPassword(email, code))).isEqualTo(400);
        assertThat(status(postJson("/auth/request-password-recovery", Map.of("email", email)))).isEqualTo(200);
        verify(mailService, after(1000).never()).sendResetPasswordEmail(eq(email), anyString());
    }

    @Test
    void codigoCertoEmParalelo_soUmPedidoRedefine() throws Exception {
        String email = signup();
        String code = requestCode(email);
        Callable<Integer> attempt = () -> status(resetPassword(email, code));
        int ok = 0;

        try (ExecutorService pool = Executors.newFixedThreadPool(5)) {
            for (Future<Integer> result : pool.invokeAll(java.util.Collections.nCopies(5, attempt))) {
                assertThat(result.get()).isIn(200, 400);
                ok += result.get() == 200 ? 1 : 0;
            }
        }

        assertThat(ok).isEqualTo(1);
    }

    @Test
    void refreshTokenAnterior_eRecusadoDepoisDaRedefinicao() throws Exception {
        String email = signup();
        String refresh = body(postJson("/auth/login", Map.of("email", email, "password", PASSWORD)))
                .get("refreshToken").asString();

        assertThat(status(resetPassword(email, requestCode(email)))).isEqualTo(200);

        assertThat(status(postJson("/auth/refresh-token", Map.of("refreshToken", refresh)))).isEqualTo(400);
    }

    @Test
    void limitePorIp_trigesimaPrimeiraChamadaDa429ComRetryAfter() throws Exception {
        String ip = "10.8.0.1";
        for (int i = 0; i < 30; i++) {
            assertThat(status(postFrom(ip, "/auth/reset-password", Map.of("email", "ip" + i + "@t.com",
                    "code", "123456", "newPassword", NEW_PASSWORD)))).isEqualTo(400);
        }

        MvcResult blocked = postFrom(ip, "/auth/reset-password",
                Map.of("email", "ip@t.com", "code", "123456", "newPassword", NEW_PASSWORD));

        assertThat(status(blocked)).isEqualTo(429);
        assertThat(blocked.getResponse().getHeader("Retry-After")).isNotBlank();
    }

    @Test
    void tetoPorConta_depoisDeVinteErrosNemOCodigoCertoETestado() throws Exception {
        String email = signup();
        for (int i = 0; i < 20; i++) {
            assertThat(status(resetPassword(email, "000000"))).isEqualTo(400);
        }
        String code = requestCode(email);

        MvcResult capped = resetPassword(email, code);

        assertThat(status(capped)).isEqualTo(400);
        assertThat(capped.getResponse().getContentAsString()).contains("Invalid or expired password recovery code");
        assertThat(attemptsOf(email)).isZero();
        assertThat(login(email, PASSWORD)).isEqualTo(200);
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
