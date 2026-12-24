package com.example.financas.db;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.WebhookEventType;
import com.example.financas.config.db.SystemContext;
import com.example.financas.pluggy.service.BudgetService;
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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fluxos HTTP reais (filtros de seguranca, services, RLS e PostgreSQL) com o pool como {@code financas_app}:
 * cadastro, login, refresh, recuperacao de senha, 2FA, isolamento entre usuarios e webhook.
 * Mockados so os servicos externos (e-mail, Pluggy, Redis e Gemini).
 */
@SpringBootTest(properties = {
        "spring.config.import=",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "pluggy.webhook.async=false",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class RlsHttpIT extends PostgresIT {

    private static final String WEBHOOK_SECRET = "test-webhook-secret";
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
    private BudgetService budgetService;
    @Autowired
    private Clock clock;

    private final ObjectMapper json = new ObjectMapper();

    // ----- helpers -----

    private <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:rls-http", () -> new TransactionTemplate(txManager).execute(s -> action.get()));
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

    private MockHttpServletRequestBuilder withIp(MockHttpServletRequestBuilder b) {
        String ip = "10.1." + (IP.incrementAndGet() / 250) + "." + (IP.get() % 250);
        return b.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private MockHttpServletRequestBuilder postJson(String url, Object body) throws Exception {
        return withIp(post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    record Person(UUID id, String email) {
    }

    private Person signup() throws Exception {
        // E-mail curto: o refresh token (JWT) e gravado em varchar(255) e e-mails longos estouram a coluna (limitacao ja existente).
        String email = "u" + UUID.randomUUID().toString().substring(0, 8) + "@t.com";
        MvcResult res = mvc.perform(postJson("/users", java.util.Map.of(
                        "email", email, "cpf", cpf(), "name", "Pessoa", "password", PASSWORD,
                        "dateOfBirth", LocalDate.of(1990, 1, 1).toString(), "phoneNumber", "11999999999")))
                .andExpect(status().is2xxSuccessful()).andReturn();
        UUID id = UUID.fromString(JsonPath.read(res.getResponse().getContentAsString(), "$.id"));
        return new Person(id, email);
    }

    private String[] login(Person p, String password) throws Exception {
        MvcResult res = mvc.perform(postJson("/auth/login", java.util.Map.of("email", p.email(), "password", password)))
                .andExpect(status().isOk()).andReturn();
        String body = res.getResponse().getContentAsString();
        return new String[]{JsonPath.read(body, "$.acessToken"), JsonPath.read(body, "$.refreshToken")};
    }

    private String accessToken(Person p) throws Exception {
        return login(p, PASSWORD)[0];
    }

    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder b, String token) {
        return b.header("Authorization", "Bearer " + token);
    }

    private Person admin() throws Exception {
        Person p = signup();
        asSystem(() -> jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", p.id()));
        return p;
    }

    private UUID budgetOf(Person p) {
        return asSystem(() -> jdbc.queryForObject("SELECT id FROM budget WHERE users_id = ?", UUID.class, p.id()));
    }

    private UUID seedItem(Person p, String pluggyItemId) {
        UUID item = UUID.randomUUID();
        asSystem(() -> jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, pluggyItemId, p.id()));
        return item;
    }

    private UUID seedTransaction(UUID item) {
        UUID account = UUID.randomUUID();
        UUID tx = UUID.randomUUID();
        asSystem(() -> {
            jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                    + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, item);
            jdbc.update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, account_id, user_id) "
                    + "VALUES (?, ?, 'Compra', 5.00, now(), '2026-12', 'DEBIT', ?, (SELECT i.users_id FROM tb_items i WHERE i.id = ?))",
                    tx, "pt-" + tx, account, item);
            return null;
        });
        return tx;
    }

    // ----- cadastro, login, refresh, recuperacao -----

    @Test
    void cadastroELogin_comRlsLigado_funcionamEUsuarioLeSoOProprio() throws Exception {
        Person a = signup();
        Person b = signup();

        assertThat(budgetOf(a)).isNotNull(); // budget do mes criado no cadastro (contexto de sistema)

        String tokenA = accessToken(a);
        mvc.perform(bearer(get("/users/" + a.id()), tokenA)).andExpect(status().isOk());
        mvc.perform(bearer(get("/users/" + b.id()), tokenA)).andExpect(status().isForbidden());
    }

    @Test
    void cadastro_cpfOuEmailRepetido_devolve409() throws Exception {
        Person a = signup();
        mvc.perform(postJson("/users", java.util.Map.of(
                        "email", a.email(), "cpf", cpf(), "name", "Outro", "password", PASSWORD,
                        "dateOfBirth", "1990-01-01", "phoneNumber", "11999999999")))
                .andExpect(status().isConflict());
    }

    @Test
    void admin_listaEVeQualquerUsuario_mas404NosDadosFinanceirosDeTerceiros() throws Exception {
        Person admin = admin();
        Person b = signup();
        String tokenAdmin = accessToken(admin);
        UUID txB = seedTransaction(seedItem(b, "pl-" + UUID.randomUUID()));

        mvc.perform(bearer(get("/users/" + b.id()), tokenAdmin)).andExpect(status().isOk());
        MvcResult list = mvc.perform(bearer(get("/users").param("size", "200"), tokenAdmin)).andExpect(status().isOk()).andReturn();
        assertThat(list.getResponse().getContentAsString()).contains(b.id().toString());

        mvc.perform(bearer(get("/transactional/" + txB), tokenAdmin)).andExpect(status().isNotFound());
        mvc.perform(bearer(get("/budget/" + budgetOf(b)), tokenAdmin)).andExpect(status().isNotFound());
    }

    @Test
    void usuarioA_naoLeTransacaoNemBudgetDeB_masBLeOsProprios() throws Exception {
        Person a = signup();
        Person b = signup();
        UUID txB = seedTransaction(seedItem(b, "pl-" + UUID.randomUUID()));
        UUID budgetB = budgetOf(b);
        String tokenA = accessToken(a);
        String tokenB = accessToken(b);

        mvc.perform(bearer(get("/transactional/" + txB), tokenA)).andExpect(status().isNotFound());
        mvc.perform(bearer(get("/budget/" + budgetB), tokenA)).andExpect(status().isNotFound());
        mvc.perform(bearer(get("/transactional/" + txB), tokenB)).andExpect(status().isOk());
        mvc.perform(bearer(get("/budget/" + budgetB), tokenB)).andExpect(status().isOk());
        // listagem de A nao traz a transacao de B, mesmo com userId legado na query
        MvcResult list = mvc.perform(bearer(get("/transactional").param("userId", b.id().toString()), tokenA))
                .andExpect(status().isOk()).andReturn();
        assertThat(list.getResponse().getContentAsString()).doesNotContain(txB.toString());
    }

    @Test
    void refreshToken_rotacionaOTokenEOAnteriorDeixaDeValer() throws Exception {
        Person a = signup();
        String[] tokens = login(a, PASSWORD);

        MvcResult res = mvc.perform(postJson("/auth/refresh-token", java.util.Map.of("refreshToken", tokens[1])))
                .andExpect(status().isOk()).andReturn();
        assertThat((String) JsonPath.read(res.getResponse().getContentAsString(), "$.refreshToken")).isNotBlank();

        mvc.perform(postJson("/auth/refresh-token", java.util.Map.of("refreshToken", tokens[1])))
                .andExpect(status().isBadRequest());
    }

    @Test
    void recuperacaoDeSenha_gravaCodigoEResetaASenhaSobRls() throws Exception {
        Person a = signup();
        reset(mailService);

        mvc.perform(postJson("/auth/request-password-recovery", java.util.Map.of("email", a.email()))).andExpect(status().isOk());
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailService, timeout(5000)).sendResetPasswordEmail(eq(a.email()), code.capture());

        mvc.perform(postJson("/auth/reset-password", java.util.Map.of(
                        "email", a.email(), "code", code.getValue(), "newPassword", "Nova12345")))
                .andExpect(status().isOk());
        login(a, "Nova12345");
    }

    @Test
    void doisFatores_loginGeraCodigoEVerifyConsumeComPrincipalPreAuth() throws Exception {
        Person a = signup();
        asSystem(() -> jdbc.update("UPDATE users SET two_factor_enabled = true WHERE id = ?", a.id()));
        reset(mailService);

        MvcResult res = mvc.perform(postJson("/auth/login", java.util.Map.of("email", a.email(), "password", PASSWORD)))
                .andExpect(status().isOk()).andReturn();
        String preAuth = JsonPath.read(res.getResponse().getContentAsString(), "$.code");
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailService).sendTwoFactorCode(eq(a.email()), code.capture());

        // o pre-auth token nao vale fora de /auth/verify-2fa
        mvc.perform(bearer(get("/users/" + a.id()), preAuth)).andExpect(status().isUnauthorized());

        mvc.perform(bearer(postJson("/auth/verify-2fa", java.util.Map.of("code", "000000")), preAuth))
                .andExpect(status().isUnauthorized());
        MvcResult ok = mvc.perform(bearer(postJson("/auth/verify-2fa", java.util.Map.of("code", code.getValue())), preAuth))
                .andExpect(status().isOk()).andReturn();
        String access = JsonPath.read(ok.getResponse().getContentAsString(), "$.acessToken");
        mvc.perform(bearer(get("/users/" + a.id()), access)).andExpect(status().isOk());
        // codigo ja consumido
        mvc.perform(bearer(postJson("/auth/verify-2fa", java.util.Map.of("code", code.getValue())), preAuth))
                .andExpect(status().isUnauthorized());
    }

    // ----- webhook -----

    private MockHttpServletRequestBuilder webhook(String itemId, WebhookEventType type) throws Exception {
        String body = "{\"eventId\":\"ev-" + UUID.randomUUID() + "\",\"event\":\"" + type + "\",\"itemId\":\"" + itemId + "\"}";
        return post("/pluggy/webhook").param("token", WEBHOOK_SECRET)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void webhook_itemError_marcaOItemDoDonoComoErroSobRunAs() throws Exception {
        Person a = signup();
        Person b = signup();
        String pluggyA = "pl-" + UUID.randomUUID();
        String pluggyB = "pl-" + UUID.randomUUID();
        UUID itemA = seedItem(a, pluggyA);
        UUID itemB = seedItem(b, pluggyB);

        mvc.perform(webhook(pluggyA, WebhookEventType.ITEM_ERROR)).andExpect(status().isOk());

        assertThat(asSystem(() -> jdbc.queryForObject("SELECT status FROM tb_items WHERE id = ?", String.class, itemA))).isEqualTo("ERROR");
        assertThat(asSystem(() -> jdbc.queryForObject("SELECT status FROM tb_items WHERE id = ?", String.class, itemB))).isEqualTo("UPDATED");
    }

    @Test
    void webhook_itemInexistente_devolve404() throws Exception {
        mvc.perform(webhook("pl-inexistente-" + UUID.randomUUID(), WebhookEventType.ITEM_ERROR)).andExpect(status().isNotFound());
    }

    // ----- jobs de budget (SystemContext sem usuario logado) -----

    private JdbcTemplate owner;

    private JdbcTemplate owner() {
        if (owner == null) {
            owner = new JdbcTemplate(ownerDataSource());
        }
        return owner;
    }

    private String currentMonthYear(Person p) {
        return owner().queryForObject("SELECT month_year FROM budget WHERE users_id = ?", String.class, p.id());
    }

    @Test
    void createBudgetJob_comRls_criaBudgetParaTodosOsUsuarios() throws Exception {
        Person a = signup();
        Person b = signup();
        String monthYear = currentMonthYear(a);
        // O dono do schema nao passa pelo RLS: apaga os budgets criados no cadastro para o job recria-los.
        owner().update("DELETE FROM budget WHERE users_id IN (?, ?)", a.id(), b.id());

        budgetService.createBudget();

        Integer count = owner().queryForObject(
                "SELECT count(*) FROM budget WHERE users_id IN (?, ?) AND month_year = ?", Integer.class, a.id(), b.id(), monthYear);
        assertThat(count).isEqualTo(2);
    }

    @Test
    void updateBudgetJob_comRls_recalculaDespesasDeTodosOsUsuarios() throws Exception {
        // No dia 1 o job diario recalcula o mes anterior, que nao tem budget criado no cadastro.
        assumeTrue(LocalDate.now(clock.withZone(ZoneId.of("America/Sao_Paulo"))).getDayOfMonth() != 1);
        Person a = signup();
        Person b = signup();
        owner().update("UPDATE budget SET month_expenses = 99 WHERE users_id IN (?, ?)", a.id(), b.id());

        budgetService.updateBudget();

        for (Person p : new Person[]{a, b}) {
            BigDecimal expenses = owner().queryForObject(
                    "SELECT month_expenses FROM budget WHERE users_id = ?", BigDecimal.class, p.id());
            assertThat(expenses).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }
}
