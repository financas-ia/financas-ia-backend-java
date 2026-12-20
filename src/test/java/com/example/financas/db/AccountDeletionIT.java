package com.example.financas.db;

import ai.pluggy.client.PluggyClient;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
import com.example.financas.user.service.AccountAnonymizationJob;
import com.example.financas.user.service.SavePhotoService;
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

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exclusao de conta com carencia (#67) com PostgreSQL real e o pool como {@code financas_app}: pedido, bloqueio, indices
 * unicos parciais, reativacao no login e job de anonimizacao (a carencia vencida e simulada movendo {@code purge_after}).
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
class AccountDeletionIT extends PostgresIT {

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
    @MockitoBean
    private SavePhotoService savePhotoService;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager txManager;
    @Autowired
    private AccountAnonymizationJob job;

    private final ObjectMapper json = new ObjectMapper();

    record Person(UUID id, String email, String cpf) {
    }

    private <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:account-deletion", () -> new TransactionTemplate(txManager).execute(s -> action.get()));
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
        String ip = "10.7." + (IP.incrementAndGet() / 250) + "." + (IP.get() % 250);
        return post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                });
    }

    private MockHttpServletRequestBuilder deleteJson(String url, String access, Object body) throws Exception {
        MockHttpServletRequestBuilder b = delete(url).header("Authorization", "Bearer " + access);
        return body == null ? b : b.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private Person signup(String email, String cpf, int expectedStatus) throws Exception {
        MvcResult res = mvc.perform(postJson("/users", Map.of(
                        "email", email, "cpf", cpf, "name", "Pessoa", "password", PASSWORD,
                        "dateOfBirth", LocalDate.of(1990, 1, 1).toString(), "phoneNumber", "11999999999")))
                .andExpect(status().is(expectedStatus)).andReturn();
        if (expectedStatus != 201) {
            return null;
        }
        return new Person(UUID.fromString(JsonPath.read(res.getResponse().getContentAsString(), "$.id")), email, cpf);
    }

    private Person signup() throws Exception {
        return signup("d" + UUID.randomUUID().toString().substring(0, 8) + "@t.com", cpf(), 201);
    }

    private String[] login(String email, int expectedStatus) throws Exception {
        MvcResult res = mvc.perform(postJson("/auth/login", Map.of("email", email, "password", PASSWORD)))
                .andExpect(status().is(expectedStatus)).andReturn();
        if (expectedStatus != 200) {
            return null;
        }
        String body = res.getResponse().getContentAsString();
        return new String[]{JsonPath.read(body, "$.acessToken"), JsonPath.read(body, "$.refreshToken")};
    }

    private Map<String, Object> row(UUID id) {
        return asSystem(() -> jdbc.queryForMap("SELECT * FROM users WHERE id = ?", id));
    }

    private void expireGrace(UUID id) {
        asSystem(() -> jdbc.update("UPDATE users SET purge_after = now() - interval '1 day' WHERE id = ?", id));
    }

    @Test
    void pedidoDeExclusao_bloqueiaAcessoRevogaSessoesELiberaEmailECpf() throws Exception {
        Person p = signup();
        String[] tokens = login(p.email(), 200);

        mvc.perform(deleteJson("/users/me", tokens[0], Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());

        Map<String, Object> r = row(p.id());
        assertThat(r.get("deleted_at")).isNotNull();
        assertThat(r.get("purge_after")).isNotNull();
        assertThat(r.get("anonymized_at")).isNull();
        assertThat(asSystem(() -> jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL", Integer.class, p.id()))).isZero();
        verify(savePhotoService, atLeastOnce()).deletePhotos(p.id());

        // token de acesso antigo e refresh antigo deixam de valer
        mvc.perform(get("/users/" + p.id()).header("Authorization", "Bearer " + tokens[0])).andExpect(status().isUnauthorized());
        mvc.perform(postJson("/auth/refresh-token", Map.of("refreshToken", tokens[1]))).andExpect(status().isBadRequest());

        // unicidade so entre nao excluidos: o mesmo e-mail e CPF podem ser cadastrados de novo; entre ativos, 409
        Person again = signup(p.email(), p.cpf(), 201);
        signup(p.email(), cpf(), 409);
        signup("outro" + UUID.randomUUID().toString().substring(0, 6) + "@t.com", p.cpf(), 409);

        // com conta nova ativa no mesmo e-mail, o login vai para a conta nova e a excluida continua excluida
        login(again.email(), 200);
        assertThat(row(p.id()).get("deleted_at")).isNotNull();
    }

    @Test
    void tokenAntigoDaContaExcluida_naoAutenticaComoContaNovaComMesmoEmail() throws Exception {
        Person a = signup();
        String[] old = login(a.email(), 200);
        mvc.perform(deleteJson("/users/me", old[0], Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());
        Person b = signup(a.email(), cpf(), 201);
        String bAccess = login(b.email(), 200)[0];

        // o access token de A (subject = e-mail) nao pode virar B
        mvc.perform(get("/users/" + b.id()).header("Authorization", "Bearer " + old[0])).andExpect(status().isUnauthorized());
        mvc.perform(get("/users/" + b.id()).header("Authorization", "Bearer " + bAccess)).andExpect(status().isOk());
        // o refresh de A continua revogado
        mvc.perform(postJson("/auth/refresh-token", Map.of("refreshToken", old[1]))).andExpect(status().isBadRequest());
    }

    @Test
    void pedidoDeExclusao_senhaErradaOuAusente_retorna400SemEfeitos() throws Exception {
        Person p = signup();
        String access = login(p.email(), 200)[0];

        mvc.perform(deleteJson("/users/me", access, Map.of("currentPassword", "Errada123"))).andExpect(status().isBadRequest());
        mvc.perform(deleteJson("/users/me", access, null)).andExpect(status().isBadRequest());
        mvc.perform(delete("/users/me")).andExpect(status().isUnauthorized());

        assertThat(row(p.id()).get("deleted_at")).isNull();
    }

    @Test
    void loginDuranteCarencia_reativaAContaMasMantemSessoesAntigasRevogadas() throws Exception {
        Person p = signup();
        String[] old = login(p.email(), 200);
        mvc.perform(deleteJson("/users/" + p.id(), old[0], Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());
        assertThat(row(p.id()).get("deleted_at")).isNotNull();

        String[] fresh = login(p.email(), 200);

        Map<String, Object> r = row(p.id());
        assertThat(r.get("deleted_at")).isNull();
        assertThat(r.get("purge_after")).isNull();
        mvc.perform(get("/users/" + p.id()).header("Authorization", "Bearer " + fresh[0])).andExpect(status().isOk());
        mvc.perform(postJson("/auth/refresh-token", Map.of("refreshToken", old[1]))).andExpect(status().isBadRequest());
    }

    @Test
    void loginEmContaExcluidaComSenhaErrada_retorna401ENaoReativa() throws Exception {
        Person p = signup();
        String access = login(p.email(), 200)[0];
        mvc.perform(deleteJson("/users/me", access, Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());

        mvc.perform(postJson("/auth/login", Map.of("email", p.email(), "password", "Errada123"))).andExpect(status().isUnauthorized());

        assertThat(row(p.id()).get("deleted_at")).isNotNull();
    }

    @Test
    void jobDeAnonimizacao_aposCarencia_anonimizaPiiApagaSessoesEEIdempotente() throws Exception {
        Person p = signup();
        String access = login(p.email(), 200)[0];
        mvc.perform(deleteJson("/users/me", access, Map.of("currentPassword", PASSWORD))).andExpect(status().isNoContent());
        Person still = signup();
        String stillAccess = login(still.email(), 200)[0];

        // carencia no futuro: o job nao toca
        job.run();
        assertThat(row(p.id()).get("anonymized_at")).isNull();
        assertThat(row(p.id()).get("email")).isEqualTo(p.email());

        expireGrace(p.id());
        job.run();

        Map<String, Object> r = row(p.id());
        assertThat(r.get("anonymized_at")).isNotNull();
        assertThat(r.get("email")).isEqualTo("anonymized-" + p.id() + "@anonymized.invalid");
        assertThat(r.get("cpf")).isNull();
        assertThat(r.get("name")).isEqualTo("Usuario anonimizado");
        assertThat(r.get("phone_number")).isEqualTo("");
        assertThat(r.get("photo_url")).isNull();
        assertThat(asSystem(() -> jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, p.id()))).isZero();

        // usuario ativo intocado
        assertThat(row(still.id()).get("email")).isEqualTo(still.email());
        mvc.perform(get("/users/" + still.id()).header("Authorization", "Bearer " + stillAccess)).andExpect(status().isOk());

        // irreversivel: o e-mail antigo nao reativa nada
        login(p.email(), 401);

        // idempotente: a segunda execucao nao altera nada
        Timestamp first = (Timestamp) asSystem(() -> jdbc.queryForObject("SELECT anonymized_at FROM users WHERE id = ?", Timestamp.class, p.id()));
        job.run();
        Timestamp second = (Timestamp) asSystem(() -> jdbc.queryForObject("SELECT anonymized_at FROM users WHERE id = ?", Timestamp.class, p.id()));
        assertThat(second).isEqualTo(first);

        // e-mail e CPF liberados
        signup(p.email(), p.cpf(), 201);
    }

    @Test
    void admin_excluiUsuarioComumSemSenha_masNaoOutroAdmin() throws Exception {
        Person admin = signup();
        Person other = signup();
        Person otherAdmin = signup();
        asSystem(() -> jdbc.update("UPDATE users SET role = 'ADMIN' WHERE id IN (?, ?)", admin.id(), otherAdmin.id()));
        String adminAccess = login(admin.email(), 200)[0];

        mvc.perform(deleteJson("/users/" + otherAdmin.id(), adminAccess, null)).andExpect(status().isForbidden());
        mvc.perform(deleteJson("/users/" + other.id(), adminAccess, null)).andExpect(status().isNoContent());
        mvc.perform(deleteJson("/users/" + other.id(), adminAccess, null)).andExpect(status().isNotFound());

        assertThat(row(other.id()).get("deleted_at")).isNotNull();
        assertThat(row(otherAdmin.id()).get("deleted_at")).isNull();
        // listagem e leitura nao mostram excluidos
        mvc.perform(get("/users/" + other.id()).header("Authorization", "Bearer " + adminAccess)).andExpect(status().isNotFound());
    }

    @Test
    void usuarioComum_naoExcluiContaDeOutro() throws Exception {
        Person a = signup();
        Person b = signup();
        String access = login(a.email(), 200)[0];

        mvc.perform(deleteJson("/users/" + b.id(), access, Map.of("currentPassword", PASSWORD))).andExpect(status().isForbidden());

        assertThat(row(b.id()).get("deleted_at")).isNull();
    }
}
