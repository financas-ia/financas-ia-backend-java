package com.example.financas.db;

import ai.pluggy.client.PluggyClient;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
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
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ponta a ponta de {@code GET /transactions}: filtros, faixa absoluta, paginacao e isolamento (RLS, ADMIN sem acesso).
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
class TransactionsListingHttpIT extends PostgresIT {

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

    // ----- helpers -----

    record Person(UUID id, String email, String token) {
    }

    private <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:tx-listing-http", () -> new TransactionTemplate(txManager).execute(s -> action.get()));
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
        String ip = "10.8." + (IP.incrementAndGet() / 250) + "." + (IP.get() % 250);
        return b.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private MockHttpServletRequestBuilder jsonBody(MockHttpServletRequestBuilder b, Object body) throws Exception {
        return b.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private Person signup(boolean admin) throws Exception {
        String email = "u" + UUID.randomUUID().toString().substring(0, 8) + "@t.com";
        MvcResult res = mvc.perform(jsonBody(withIp(post("/users")), Map.of(
                        "email", email, "cpf", cpf(), "name", "Pessoa", "password", PASSWORD,
                        "dateOfBirth", "1990-01-01", "phoneNumber", "11999999999")))
                .andExpect(status().is2xxSuccessful()).andReturn();
        UUID id = UUID.fromString(JsonPath.read(res.getResponse().getContentAsString(), "$.id"));
        if (admin) {
            asSystem(() -> jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id = ?", id));
        }
        MvcResult login = mvc.perform(jsonBody(withIp(post("/auth/login")), Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().isOk()).andReturn();
        return new Person(id, email, JsonPath.read(login.getResponse().getContentAsString(), "$.acessToken"));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, Person p) {
        return b.header("Authorization", "Bearer " + p.token());
    }

    private String createCategory(Person p, String name, String kind) throws Exception {
        MvcResult res = mvc.perform(as(jsonBody(post("/categories"), Map.of("name", name, "kind", kind)), p))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(res.getResponse().getContentAsString(), "$.id");
    }

    private Map<String, Object> txBody(String amount, String type, String date, String categoryId) {
        return Map.of("description", "Mercado", "amount", new java.math.BigDecimal(amount), "type", type,
                "date", date, "categoryId", categoryId);
    }

    private String createTx(Person p, String categoryId) throws Exception {
        MvcResult res = mvc.perform(as(jsonBody(post("/transactions"),
                        txBody("10.50", "DEBIT", OffsetDateTime.now().minusDays(1).toString(), categoryId)), p))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(res.getResponse().getContentAsString(), "$.id");
    }

    private void seedPluggy(Person p, String desc, String amount, String date) {
        UUID item = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID tx = UUID.randomUUID();
        asSystem(() -> {
            jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                    + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + item, p.id());
            jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                    + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, item);
            return jdbc.update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, source, account_id, user_id) "
                    + "VALUES (?, ?, ?, ?::numeric, ?::timestamptz, '01/2026', ?, 'PLUGGY', ?, ?)", tx, "pt-" + tx, desc,
                    amount, date, amount.startsWith("-") ? "DEBIT" : "CREDIT", account, p.id());
        });
    }

    private String manual(Person p, String desc, String amount, String type, String date, String cat) throws Exception {
        MvcResult res = mvc.perform(as(jsonBody(post("/transactions"), Map.of("description", desc,
                "amount", new java.math.BigDecimal(amount), "type", type, "date", date, "categoryId", cat)), p))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(res.getResponse().getContentAsString(), "$.id");
    }

    private String list(Person p, String... params) throws Exception {
        MockHttpServletRequestBuilder b = as(get("/transactions"), p);
        for (int i = 0; i < params.length; i += 2) {
            b = b.param(params[i], params[i + 1]);
        }
        return mvc.perform(b).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private java.util.List<String> descriptions(String body) {
        return JsonPath.read(body, "$.content[*].description");
    }

    @Test
    void listagem_manualEPluggy_ordenadaPorDataDecrescente() throws Exception {
        Person a = signup(false);
        String cat = createCategory(a, "Geral", "BOTH");
        manual(a, "antigo", "10", "DEBIT", "2026-01-05T15:00:00Z", cat);
        seedPluggy(a, "pluggy-meio", "-20.00", "2026-01-10T15:00:00Z");
        manual(a, "recente", "30", "CREDIT", "2026-01-15T15:00:00Z", cat);

        String body = list(a);

        assertThat(descriptions(body)).containsExactly("recente", "pluggy-meio", "antigo");
        assertThat(JsonPath.<java.util.List<Object>>read(body, "$.content[?(@.source=='PLUGGY')]")).hasSize(1);
    }

    @Test
    void listagem_filtros_periodoTipoSourceCategoriaTexto() throws Exception {
        Person a = signup(false);
        String c1 = createCategory(a, "Mercado", "EXPENSE");
        String c2 = createCategory(a, "Salario", "INCOME");
        manual(a, "Compra Padaria", "10", "DEBIT", "2026-02-01T15:00:00Z", c1);
        manual(a, "Salario Janeiro", "100", "CREDIT", "2026-02-10T15:00:00Z", c2);
        seedPluggy(a, "Pix Padaria", "-50.00", "2026-02-20T15:00:00Z");

        assertThat(descriptions(list(a, "type", "CREDIT"))).containsExactly("Salario Janeiro");
        assertThat(descriptions(list(a, "source", "PLUGGY"))).containsExactly("Pix Padaria");
        assertThat(descriptions(list(a, "categoryId", c2))).containsExactly("Salario Janeiro");
        assertThat(descriptions(list(a, "categoryId", c1, "categoryId", c2))).hasSize(2);
        assertThat(descriptions(list(a, "search", "padaria"))).containsExactlyInAnyOrder("Compra Padaria", "Pix Padaria");
        assertThat(descriptions(list(a, "startDate", "2026-02-05", "endDate", "2026-02-10"))).containsExactly("Salario Janeiro");
        assertThat(descriptions(list(a, "startDate", "2026-03-01"))).isEmpty();
    }

    @Test
    void listagem_faixaDeValorAbsoluta_incluiLimitesEDebitosECreditos() throws Exception {
        Person a = signup(false);
        String cat = createCategory(a, "Geral", "BOTH");
        manual(a, "d10", "10", "DEBIT", "2026-02-01T15:00:00Z", cat);
        manual(a, "c50", "50", "CREDIT", "2026-02-02T15:00:00Z", cat);
        manual(a, "d80", "80", "DEBIT", "2026-02-03T15:00:00Z", cat);
        manual(a, "c100", "100", "CREDIT", "2026-02-04T15:00:00Z", cat);

        assertThat(descriptions(list(a, "minAmount", "20", "maxAmount", "80"))).containsExactlyInAnyOrder("c50", "d80");
        assertThat(descriptions(list(a, "minAmount", "50"))).containsExactlyInAnyOrder("c50", "d80", "c100");
    }

    @Test
    void listagem_paginacao_respeitaTamanhoETeto() throws Exception {
        Person a = signup(false);
        String cat = createCategory(a, "Geral", "BOTH");
        for (int i = 1; i <= 3; i++) {
            manual(a, "t" + i, "1", "DEBIT", "2026-02-0" + i + "T15:00:00Z", cat);
        }

        String page = list(a, "size", "2", "page", "1");

        assertThat(descriptions(page)).containsExactly("t1");
        assertThat(JsonPath.<java.util.List<Integer>>read(page, "$..totalElements")).first().isEqualTo(3);
        assertThat(JsonPath.<java.util.List<Integer>>read(list(a, "size", "5000"), "$..size")).allMatch(n -> n <= 100);
    }

    @Test
    void listagem_validacoes_devolve400() throws Exception {
        Person a = signup(false);

        mvc.perform(as(get("/transactions").param("startDate", "2026-03-02").param("endDate", "2026-03-01"), a))
                .andExpect(status().isBadRequest());
        mvc.perform(as(get("/transactions").param("minAmount", "9").param("maxAmount", "1"), a)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/transactions").param("type", "XYZ"), a)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/transactions").param("startDate", "ontem"), a)).andExpect(status().isBadRequest());
    }

    @Test
    void listagem_isolamento_outroUsuarioEAdminNaoVeemNemFiltramPorUserId() throws Exception {
        Person a = signup(false);
        Person b = signup(false);
        Person admin = signup(true);
        String catB = createCategory(b, "Pets", "EXPENSE");
        String catA = createCategory(a, "Geral", "BOTH");
        manual(b, "segredo-b", "10", "DEBIT", "2026-02-01T15:00:00Z", catB);
        manual(a, "meu-a", "10", "DEBIT", "2026-02-01T15:00:00Z", catA);

        assertThat(descriptions(list(a))).containsExactly("meu-a");
        assertThat(descriptions(list(admin))).isEmpty();
        assertThat(descriptions(list(a, "userId", b.id().toString()))).containsExactly("meu-a");
        mvc.perform(as(get("/transactions").param("categoryId", catB), a)).andExpect(status().isNotFound());
        mvc.perform(as(get("/transactions").param("categoryId", catB), admin)).andExpect(status().isNotFound());
        assertThat(descriptions(list(a, "accountId", UUID.randomUUID().toString()))).isEmpty();
    }

    @Test
    void listagem_semToken_retorna401() throws Exception {
        mvc.perform(get("/transactions")).andExpect(status().isUnauthorized());
    }

    @Test
    void listagem_searchComCuringas_ehLiteral() throws Exception {
        Person a = signup(false);
        String cat = createCategory(a, "Geral", "BOTH");
        manual(a, "Taxa 100% ok", "1", "DEBIT", "2026-02-01T15:00:00Z", cat);
        manual(a, "Taxa 1000 ok", "1", "DEBIT", "2026-02-02T15:00:00Z", cat);
        manual(a, "a_b", "1", "DEBIT", "2026-02-03T15:00:00Z", cat);
        manual(a, "axb", "1", "DEBIT", "2026-02-04T15:00:00Z", cat);

        assertThat(descriptions(list(a, "search", "100%"))).containsExactly("Taxa 100% ok");
        assertThat(descriptions(list(a, "search", "a_b"))).containsExactly("a_b");
    }

    @Test
    void listagem_limiteDoDia_fusoSaoPaulo() throws Exception {
        Person a = signup(false);
        String cat = createCategory(a, "Geral", "BOTH");
        manual(a, "dentro", "1", "DEBIT", "2026-02-10T23:30:00-03:00", cat);
        manual(a, "fora", "1", "DEBIT", "2026-02-11T00:00:00-03:00", cat);

        assertThat(descriptions(list(a, "endDate", "2026-02-10"))).containsExactly("dentro");
        assertThat(descriptions(list(a, "startDate", "2026-02-11"))).containsExactly("fora");
    }

    @Test
    void listagem_sortInvalido_400_eSortValidoFunciona() throws Exception {
        Person a = signup(false);
        mvc.perform(as(get("/transactions").param("sort", "foo"), a)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/transactions").param("sort", "amount,asc"), a)).andExpect(status().isOk());
    }
}
