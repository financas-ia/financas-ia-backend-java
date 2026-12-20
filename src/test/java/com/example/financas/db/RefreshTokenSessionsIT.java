package com.example.financas.db;

import ai.pluggy.client.PluggyClient;
import com.example.financas.auth.service.RefreshTokenCleanupJob;
import com.example.financas.config.db.SystemContext;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sessoes por refresh token (B4) com PostgreSQL real e o pool como {@code financas_app}: multi-sessao, limite de 5,
 * rotacao, reuso, logout, isolamento entre usuarios e limpeza. Mesma configuracao de contexto do {@link RlsHttpIT}
 * (reaproveita o cache de contexto do Spring).
 */
@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class RefreshTokenSessionsIT extends PostgresIT {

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
    @MockitoBean
    private PluggyClient pluggyClient;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager txManager;
    @Autowired
    private RefreshTokenCleanupJob cleanupJob;

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    record Person(UUID id, String email) {
    }

    // ----- helpers -----

    private <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:refresh-sessions", () -> new TransactionTemplate(txManager).execute(s -> action.get()));
    }

    private static String cpf() {
        int[] d = new int[11];
        java.util.Random r = new java.util.Random();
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

    private MockHttpServletRequestBuilder postJson(String url, Object body) throws Exception {
        String ip = "10.5." + (IP.incrementAndGet() / 250) + "." + (IP.get() % 250);
        return post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                });
    }

    private Person signup() throws Exception {
        String email = "s" + UUID.randomUUID().toString().substring(0, 8) + "@t.com";
        MvcResult res = mvc.perform(postJson("/users", Map.of(
                        "email", email, "cpf", cpf(), "name", "Pessoa", "password", PASSWORD,
                        "dateOfBirth", LocalDate.of(1990, 1, 1).toString(), "phoneNumber", "11999999999")))
                .andExpect(status().is2xxSuccessful()).andReturn();
        return new Person(UUID.fromString(JsonPath.read(res.getResponse().getContentAsString(), "$.id")), email);
    }

    /** Devolve {access, refresh}. */
    private String[] login(Person p, String userAgent) throws Exception {
        MvcResult res = mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", PASSWORD))
                        .header("User-Agent", userAgent))
                .andExpect(status().isOk()).andReturn();
        String body = res.getResponse().getContentAsString();
        return new String[]{JsonPath.read(body, "$.acessToken"), JsonPath.read(body, "$.refreshToken")};
    }

    private MvcResult refresh(String refreshToken, int expectedStatus) throws Exception {
        return mvc.perform(postJson("/auth/refresh-token", Map.of("refreshToken", refreshToken)))
                .andExpect(status().is(expectedStatus)).andReturn();
    }

    private String refreshOk(String refreshToken) throws Exception {
        return JsonPath.read(refresh(refreshToken, 200).getResponse().getContentAsString(), "$.refreshToken");
    }

    private void logout(String path, String access, String refreshToken, int expectedStatus) throws Exception {
        MockHttpServletRequestBuilder b = postJson(path, Map.of("refreshToken", refreshToken == null ? "x" : refreshToken))
                .header("Authorization", "Bearer " + access);
        mvc.perform(b).andExpect(status().is(expectedStatus));
    }

    private int activeSessions(Person p) {
        return asSystem(() -> jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL", Integer.class, p.id()));
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    // ----- testes -----

    @Test
    void doisDispositivos_refreshFuncionaDeFormaIndependente() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        String[] laptop = login(p, "Laptop");

        refreshOk(phone[1]);
        refreshOk(laptop[1]);

        assertThat(activeSessions(p)).isEqualTo(2);
        assertThat(asSystem(() -> jdbc.queryForList("SELECT DISTINCT user_agent FROM refresh_tokens WHERE user_id = ?",
                String.class, p.id()))).containsExactlyInAnyOrder("Phone", "Laptop");
    }

    @Test
    void sextoLogin_revogaASessaoMaisAntiga() throws Exception {
        Person p = signup();
        String[] first = login(p, "D1");
        for (int i = 2; i <= 5; i++) {
            login(p, "D" + i);
        }
        assertThat(activeSessions(p)).isEqualTo(5);

        String[] sixth = login(p, "D6");

        assertThat(activeSessions(p)).isEqualTo(5);
        refresh(first[1], 400);
        refreshOk(sixth[1]);
    }

    @Test
    void banco_naoGuardaOJwtEOHashTem64Caracteres() throws Exception {
        Person p = signup();
        String[] tokens = login(p, "D");

        List<String> columns = asSystem(() -> jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_name = 'refresh_tokens'", String.class));
        assertThat(columns).doesNotContain("token", "valid").contains("token_hash", "family_id", "expires_at", "revoked_at");

        List<String> hashes = asSystem(() -> jdbc.queryForList(
                "SELECT token_hash FROM refresh_tokens WHERE user_id = ?", String.class, p.id()));
        assertThat(hashes).containsExactly(sha256(tokens[1]));
        assertThat(hashes.get(0)).hasSize(64);
    }

    @Test
    void emailLongo_naoEstouraMaisAColunaDoToken() throws Exception {
        String email = "u" + UUID.randomUUID().toString().replace("-", "") + "@" + "a".repeat(60) + ".com.br";
        MvcResult res = mvc.perform(postJson("/users", Map.of(
                        "email", email, "cpf", cpf(), "name", "Pessoa", "password", PASSWORD,
                        "dateOfBirth", LocalDate.of(1990, 1, 1).toString(), "phoneNumber", "11999999999")))
                .andExpect(status().is2xxSuccessful()).andReturn();
        Person p = new Person(UUID.fromString(JsonPath.read(res.getResponse().getContentAsString(), "$.id")), email.toLowerCase());

        String[] tokens = login(p, "D");

        assertThat(tokens[1].length()).isGreaterThan(255);
        refreshOk(tokens[1]);
    }

    @Test
    void reuso_revogaAFamiliaInteira() throws Exception {
        Person p = signup();
        String a = login(p, "D")[1];
        String b = refreshOk(a);

        refresh(a, 400); // reuso
        refresh(b, 400); // o token novo da mesma familia tambem caiu

        assertThat(activeSessions(p)).isZero();
    }

    @Test
    void reuso_naoAtingeOutrasSessoes() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        String[] laptop = login(p, "Laptop");
        refreshOk(phone[1]);

        refresh(phone[1], 400);

        refreshOk(laptop[1]);
    }

    @Test
    void logout_revogaSoAFamiliaDoToken() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        String[] laptop = login(p, "Laptop");

        logout("/auth/logout", phone[0], phone[1], 204);

        refresh(phone[1], 400);
        refreshOk(laptop[1]);
    }

    @Test
    void logoutAll_revogaTodasAsSessoes() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        String[] laptop = login(p, "Laptop");

        logout("/auth/logout-all", phone[0], null, 204);

        refresh(phone[1], 400);
        refresh(laptop[1], 400);
        assertThat(activeSessions(p)).isZero();
    }

    @Test
    void logout_comTokenDeOutroUsuario_retorna400ENaoRevogaNada() throws Exception {
        Person a = signup();
        Person b = signup();
        String[] tokensA = login(a, "A");
        String[] tokensB = login(b, "B");

        logout("/auth/logout", tokensB[0], tokensA[1], 400);

        assertThat(activeSessions(a)).isEqualTo(1);
        refreshOk(tokensA[1]);
    }

    @Test
    void logout_semAutenticacao_retorna401() throws Exception {
        mvc.perform(postJson("/auth/logout", Map.of("refreshToken", "x"))).andExpect(status().isUnauthorized());
        mvc.perform(postJson("/auth/logout-all", Map.of())).andExpect(status().isUnauthorized());
    }

    @Test
    void limpeza_removeSoLinhasElegiveisEmSystemContext() throws Exception {
        Person p = signup();
        UUID oldExpired = seed(p, "now() - interval '8 days'", null);
        UUID recentExpired = seed(p, "now() - interval '2 days'", null);
        UUID oldRevoked = seed(p, "now() + interval '1 day'", "now() - interval '31 days'");
        UUID recentRevoked = seed(p, "now() + interval '1 day'", "now() - interval '2 days'");
        UUID active = seed(p, "now() + interval '1 day'", null);

        cleanupJob.run();

        List<UUID> left = asSystem(() -> jdbc.queryForList("SELECT id FROM refresh_tokens WHERE user_id = ?", UUID.class, p.id()));
        assertThat(left).containsExactlyInAnyOrder(recentExpired, recentRevoked, active)
                .doesNotContain(oldExpired, oldRevoked);
    }

    private UUID seed(Person p, String expiresExpr, String revokedExpr) throws Exception {
        UUID id = UUID.randomUUID();
        asSystem(() -> {
            try {
                return jdbc.update("INSERT INTO refresh_tokens (id, token_hash, family_id, expires_at, revoked_at, user_id, created_at, updated_at) "
                                + "VALUES (?, ?, ?, " + expiresExpr + ", " + (revokedExpr == null ? "NULL" : revokedExpr) + ", ?, now(), now())",
                        id, sha256("seed-" + id), UUID.randomUUID(), p.id());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        return id;
    }
}
