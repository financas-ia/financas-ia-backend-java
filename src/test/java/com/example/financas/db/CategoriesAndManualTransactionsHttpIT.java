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
 * Ponta a ponta de {@code /categories} e {@code /transactions} (filtros reais, services, RLS e PostgreSQL com o
 * pool como {@code financas_app}): isolamento entre usuarios, ADMIN sem acesso, regras de categoria e lancamentos.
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
class CategoriesAndManualTransactionsHttpIT extends PostgresIT {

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
        return SystemContext.run("test:categories-tx-http", () -> new TransactionTemplate(txManager).execute(s -> action.get()));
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
        String ip = "10.7." + (IP.incrementAndGet() / 250) + "." + (IP.get() % 250);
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

    // ----- categorias -----

    @Test
    void categorias_listaPadraoEProprias_eNomeUnicoSemCase() throws Exception {
        Person a = signup(false);
        Person b = signup(false);
        String pets = createCategory(a, "Pets", "EXPENSE");

        mvc.perform(as(jsonBody(post("/categories"), Map.of("name", "pETS", "kind", "EXPENSE")), a))
                .andExpect(status().isConflict());
        // outro usuario pode ter o mesmo nome
        createCategory(b, "Pets", "EXPENSE");

        String listA = mvc.perform(as(get("/categories").param("size", "100"), a)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(listA).contains(pets).contains("Outros");
        int namedPets = JsonPath.<java.util.List<Object>>read(listA, "$.content[?(@.name=='Pets')]").size();
        assertThat(namedPets).isEqualTo(1);
    }

    @Test
    void categorias_deOutroUsuario_404NoPatchEDelete_eAdminTambem() throws Exception {
        Person a = signup(false);
        Person b = signup(false);
        Person admin = signup(true);
        String petsB = createCategory(b, "Pets", "EXPENSE");

        mvc.perform(as(jsonBody(patch("/categories/" + petsB), Map.of("name", "X")), a)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/categories/" + petsB), a)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/categories/" + petsB), admin)).andExpect(status().isNotFound());
        String listA = mvc.perform(as(get("/categories").param("size", "100"), a)).andReturn().getResponse().getContentAsString();
        assertThat(listA).doesNotContain(petsB);
    }

    @Test
    void categorias_padrao_naoEditavelNemExcluivel_403() throws Exception {
        Person a = signup(false);

        mvc.perform(as(jsonBody(patch("/categories/" + Category.OTHERS_ID), Map.of("name", "X")), a)).andExpect(status().isForbidden());
        mvc.perform(as(delete("/categories/" + Category.OTHERS_ID), a)).andExpect(status().isForbidden());
    }

    @Test
    void categorias_excluirSemUsoApaga_emUsoInativaEPreservaLancamento() throws Exception {
        Person a = signup(false);
        String livre = createCategory(a, "Livre", "EXPENSE");
        String usada = createCategory(a, "Usada", "EXPENSE");
        String tx = createTx(a, usada);

        mvc.perform(as(delete("/categories/" + livre), a)).andExpect(status().isOk());
        assertThat(asSystem(() -> jdbc.queryForObject("SELECT count(*) FROM category WHERE id = ?::uuid", Integer.class, livre))).isZero();

        MvcResult res = mvc.perform(as(delete("/categories/" + usada), a)).andExpect(status().isOk()).andReturn();
        assertThat((Boolean) JsonPath.read(res.getResponse().getContentAsString(), "$.active")).isFalse();
        mvc.perform(as(get("/transactions/" + tx), a)).andExpect(status().isOk());
        // inativa some da listagem padrao e nao aceita novos lancamentos
        assertThat(mvc.perform(as(get("/categories").param("size", "100"), a)).andReturn().getResponse().getContentAsString())
                .doesNotContain(usada);
        mvc.perform(as(jsonBody(post("/transactions"), txBody("1", "DEBIT", OffsetDateTime.now().toString(), usada)), a))
                .andExpect(status().isBadRequest());
        // o nome liberado pode ser reutilizado
        createCategory(a, "Usada", "EXPENSE");
    }

    // ----- lancamentos manuais -----

    @Test
    void lancamento_criaEditaExclui_comSinalEMonthYear() throws Exception {
        Person a = signup(false);
        String cat = createCategory(a, "Lazer", "BOTH");

        MvcResult created = mvc.perform(as(jsonBody(post("/transactions"),
                        txBody("12.34", "DEBIT", "2026-03-01T02:00:00Z", cat)), a)).andExpect(status().isCreated()).andReturn();
        String body = created.getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        assertThat(JsonPath.<Object>read(body, "$.source")).isEqualTo("MANUAL");
        assertThat(JsonPath.<Object>read(body, "$.monthYear")).isEqualTo("02/2026"); // 28/02 23h em Sao Paulo
        assertThat(((Number) JsonPath.read(body, "$.amount")).doubleValue()).isEqualTo(-12.34);

        mvc.perform(as(jsonBody(patch("/transactions/" + id), Map.of("amount", 20, "type", "CREDIT")), a))
                .andExpect(status().isOk());
        assertThat(asSystem(() -> jdbc.queryForObject("SELECT amount FROM tb_transactions WHERE id = ?::uuid",
                java.math.BigDecimal.class, id))).isEqualByComparingTo("20.00");

        mvc.perform(as(delete("/transactions/" + id), a)).andExpect(status().isNoContent());
        mvc.perform(as(get("/transactions/" + id), a)).andExpect(status().isNotFound());
    }

    @Test
    void lancamento_validacoes_devolve400() throws Exception {
        Person a = signup(false);
        String expense = createCategory(a, "Contas", "EXPENSE");

        String farFuture = OffsetDateTime.now().plusYears(1).plusDays(5).toString();
        mvc.perform(as(jsonBody(post("/transactions"), txBody("10", "DEBIT", farFuture, expense)), a)).andExpect(status().isBadRequest());
        mvc.perform(as(jsonBody(post("/transactions"), txBody("0", "DEBIT", OffsetDateTime.now().toString(), expense)), a))
                .andExpect(status().isBadRequest());
        mvc.perform(as(jsonBody(post("/transactions"), txBody("1.999", "DEBIT", OffsetDateTime.now().toString(), expense)), a))
                .andExpect(status().isBadRequest());
        mvc.perform(as(jsonBody(post("/transactions"), txBody("10", "CREDIT", OffsetDateTime.now().toString(), expense)), a))
                .andExpect(status().isBadRequest());
        // data futura dentro do limite e aceita
        mvc.perform(as(jsonBody(post("/transactions"), txBody("10", "DEBIT", OffsetDateTime.now().plusMonths(6).toString(), expense)), a))
                .andExpect(status().isCreated());
    }

    @Test
    void lancamento_categoriaDeOutroUsuario_404_eTransacaoDeOutro_404ParaTodos() throws Exception {
        Person a = signup(false);
        Person b = signup(false);
        Person admin = signup(true);
        String catB = createCategory(b, "Pets", "EXPENSE");
        String txB = createTx(b, catB);

        mvc.perform(as(jsonBody(post("/transactions"), txBody("1", "DEBIT", OffsetDateTime.now().toString(), catB)), a))
                .andExpect(status().isNotFound());
        for (Person p : new Person[]{a, admin}) {
            mvc.perform(as(get("/transactions/" + txB), p)).andExpect(status().isNotFound());
            mvc.perform(as(jsonBody(patch("/transactions/" + txB), Map.of("description", "hack")), p)).andExpect(status().isNotFound());
            mvc.perform(as(delete("/transactions/" + txB), p)).andExpect(status().isNotFound());
        }
        mvc.perform(as(get("/transactions/" + txB), b)).andExpect(status().isOk());
    }

    @Test
    void lancamento_pluggy_soTrocaCategoria_naoEditaNemExclui() throws Exception {
        Person a = signup(false);
        String pluggyTx = UUID.randomUUID().toString();
        UUID item = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        asSystem(() -> {
            jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                    + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + item, a.id());
            jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                    + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, item);
            return jdbc.update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, source, account_id, user_id) "
                    + "VALUES (?::uuid, ?, 'Pluggy', -5.00, now(), '12/2026', 'DEBIT', 'PLUGGY', ?, ?)", pluggyTx, "pt-" + pluggyTx, account, a.id());
        });
        String food = createCategory(a, "Comida", "EXPENSE");

        mvc.perform(as(jsonBody(patch("/transactions/" + pluggyTx), Map.of("description", "x")), a)).andExpect(status().isBadRequest());
        mvc.perform(as(delete("/transactions/" + pluggyTx), a)).andExpect(status().isBadRequest());
        MvcResult res = mvc.perform(as(jsonBody(patch("/transactions/" + pluggyTx), Map.of("categoryId", food)), a))
                .andExpect(status().isOk()).andReturn();
        assertThat((Boolean) JsonPath.read(res.getResponse().getContentAsString(), "$.categoryOverridden")).isTrue();
        assertThat(asSystem(() -> jdbc.queryForObject("SELECT category_overridden FROM tb_transactions WHERE id = ?::uuid",
                Boolean.class, pluggyTx))).isTrue();
    }

    @Test
    void semToken_retorna401() throws Exception {
        mvc.perform(get("/categories")).andExpect(status().isUnauthorized());
        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
    }
}
