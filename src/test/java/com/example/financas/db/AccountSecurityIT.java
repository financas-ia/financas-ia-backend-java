package com.example.financas.db;

import ai.pluggy.client.PluggyClient;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
import tools.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Seguranca da conta (#69) com PostgreSQL real e o pool como {@code financas_app}: 2FA, troca de senha e troca de e-mail. Mesma configuracao de contexto do {@link RlsHttpIT}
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
class AccountSecurityIT extends PostgresIT {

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

    private final ObjectMapper json = new ObjectMapper();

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

    private MockHttpServletRequestBuilder auth(String url, String access, Object body) throws Exception {
        return postJson(url, body).header("Authorization", "Bearer " + access);
    }

    private String capturedTwoFactorCode(String email) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailService, atLeastOnce()).sendTwoFactorCode(eq(email), code.capture());
        return code.getValue();
    }

    private String capturedEmailChangeCode(String email) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailService, atLeastOnce()).sendEmailChangeCode(eq(email), code.capture());
        return code.getValue();
    }

    private boolean twoFactorEnabled(Person p) {
        return asSystem(() -> jdbc.queryForObject("SELECT two_factor_enabled FROM users WHERE id = ?", Boolean.class, p.id()));
    }

    @Test
    void ativar2fa_fluxoCompleto_proximoLoginExigeCodigo() throws Exception {
        Person p = signup();
        String access = login(p, "D")[0];

        mvc.perform(auth("/auth/2fa/enable/request", access, Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());
        assertThat(twoFactorEnabled(p)).isFalse();
        String code = capturedTwoFactorCode(p.email());
        mvc.perform(auth("/auth/2fa/enable/confirm", access, Map.of("code", code))).andExpect(status().isNoContent());
        assertThat(twoFactorEnabled(p)).isTrue();

        MvcResult res = mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", PASSWORD)))
                .andExpect(status().isOk()).andReturn();
        assertThat(JsonPath.<Object>read(res.getResponse().getContentAsString(), "$.code")).isNotNull();

        mvc.perform(auth("/auth/2fa/disable", access, Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());
        assertThat(twoFactorEnabled(p)).isFalse();
    }

    @Test
    void ativar2fa_senhaErradaOuCodigoErrado_retorna400ENaoLiga() throws Exception {
        Person p = signup();
        String access = login(p, "D")[0];

        mvc.perform(auth("/auth/2fa/enable/request", access, Map.of("currentPassword", "Errada123"))).andExpect(status().isBadRequest());
        verify(mailService, never()).sendTwoFactorCode(eq(p.email()), anyString());

        mvc.perform(auth("/auth/2fa/enable/request", access, Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());
        mvc.perform(auth("/auth/2fa/enable/confirm", access, Map.of("code", "000000"))).andExpect(status().isBadRequest());
        assertThat(twoFactorEnabled(p)).isFalse();
    }

    @Test
    void ativar2fa_semAutenticacao_retorna401() throws Exception {
        mvc.perform(postJson("/auth/2fa/enable/request", Map.of("currentPassword", PASSWORD))).andExpect(status().isUnauthorized());
        mvc.perform(postJson("/auth/change-password", Map.of("currentPassword", PASSWORD, "newPassword", "Nova12345")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void senhaAtualErradaRepetida_bloqueiaCom429() throws Exception {
        Person p = signup();
        String access = login(p, "D")[0];

        for (int i = 0; i < 5; i++) {
            mvc.perform(auth("/auth/2fa/disable", access, Map.of("currentPassword", "Errada123"))).andExpect(status().isBadRequest());
        }
        mvc.perform(auth("/auth/2fa/disable", access, Map.of("currentPassword", PASSWORD))).andExpect(status().isTooManyRequests());
    }

    @Test
    void trocaDeSenha_mantemSessaoAtualERevogaAsOutras() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        String[] laptop = login(p, "Laptop");

        mvc.perform(auth("/auth/change-password", phone[0],
                Map.of("currentPassword", PASSWORD, "newPassword", "Nova12345", "refreshToken", phone[1])))
                .andExpect(status().isNoContent());

        assertThat(activeSessions(p)).isEqualTo(1);
        refresh(laptop[1], 400);
        refreshOk(phone[1]);
        mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", "Nova12345"))).andExpect(status().isOk());
        mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", PASSWORD))).andExpect(status().isUnauthorized());
    }

    @Test
    void trocaDeSenha_semRefreshToken_revogaTodas() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        login(p, "Laptop");

        mvc.perform(auth("/auth/change-password", phone[0], Map.of("currentPassword", PASSWORD, "newPassword", "Nova12345")))
                .andExpect(status().isNoContent());

        assertThat(activeSessions(p)).isZero();
    }

    @Test
    void trocaDeSenha_senhaAtualErradaOuNovaFraca_retorna400ENaoAltera() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        login(p, "Laptop");

        mvc.perform(auth("/auth/change-password", phone[0], Map.of("currentPassword", "Errada123", "newPassword", "Nova12345")))
                .andExpect(status().isBadRequest());
        mvc.perform(auth("/auth/change-password", phone[0], Map.of("currentPassword", PASSWORD, "newPassword", "fraca")))
                .andExpect(status().isBadRequest());

        assertThat(activeSessions(p)).isEqualTo(2);
        mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", PASSWORD))).andExpect(status().isOk());
    }

    @Test
    void trocaDeEmail_fluxoCompleto_efetivaSoAposCodigoERevogaSessoes() throws Exception {
        Person p = signup();
        String[] phone = login(p, "Phone");
        String newEmail = "novo" + UUID.randomUUID().toString().substring(0, 8) + "@t.com";

        mvc.perform(auth("/auth/change-email/request", phone[0], Map.of("currentPassword", PASSWORD, "newEmail", "  " + newEmail.toUpperCase() + " ")))
                .andExpect(status().isNoContent());
        // ainda nao efetivou
        mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", PASSWORD))).andExpect(status().isOk());
        mvc.perform(auth("/auth/change-email/confirm", phone[0], Map.of("code", "000000"))).andExpect(status().isBadRequest());

        String code = capturedEmailChangeCode(newEmail);
        mvc.perform(auth("/auth/change-email/confirm", phone[0], Map.of("code", code))).andExpect(status().isNoContent());

        assertThat(activeSessions(p)).isZero();
        refresh(phone[1], 400);
        mvc.perform(postJson("/auth/login", Map.of("email", newEmail, "password", PASSWORD))).andExpect(status().isOk());
        mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", PASSWORD))).andExpect(status().isUnauthorized());
        // codigo nao pode ser reutilizado
        String access = JsonPath.read(mvc.perform(postJson("/auth/login", Map.of("email", newEmail, "password", PASSWORD)))
                .andReturn().getResponse().getContentAsString(), "$.acessToken");
        mvc.perform(auth("/auth/change-email/confirm", access, Map.of("code", code))).andExpect(status().isBadRequest());
    }

    @Test
    void trocaDeEmail_emailJaUsadoOuSenhaErrada_naoAltera() throws Exception {
        Person a = signup();
        Person b = signup();
        String access = login(a, "D")[0];

        mvc.perform(auth("/auth/change-email/request", access, Map.of("currentPassword", PASSWORD, "newEmail", b.email().toUpperCase())))
                .andExpect(status().isConflict());
        mvc.perform(auth("/auth/change-email/request", access, Map.of("currentPassword", "Errada123", "newEmail", "livre@t.com")))
                .andExpect(status().isBadRequest());

        verify(mailService, never()).sendEmailChangeCode(anyString(), anyString());
        assertThat(asSystem(() -> jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, a.id()))).isEqualTo(a.email());
    }

    @Test
    void trocaDeEmail_pedidoDeOutroUsuarioNaoValeParaMim() throws Exception {
        Person a = signup();
        Person b = signup();
        String accessA = login(a, "A")[0];
        String accessB = login(b, "B")[0];
        String newEmail = "outro" + UUID.randomUUID().toString().substring(0, 8) + "@t.com";
        mvc.perform(auth("/auth/change-email/request", accessA, Map.of("currentPassword", PASSWORD, "newEmail", newEmail)))
                .andExpect(status().isNoContent());
        String code = capturedEmailChangeCode(newEmail);

        mvc.perform(auth("/auth/change-email/confirm", accessB, Map.of("code", code))).andExpect(status().isBadRequest());

        assertThat(asSystem(() -> jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, b.id()))).isEqualTo(b.email());
    }
}
