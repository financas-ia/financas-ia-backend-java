package com.example.financas.db;

import com.example.financas.config.db.DbContextConfig;
import com.example.financas.config.db.RlsJpaTransactionManager;
import com.example.financas.config.db.SystemContext;
import com.example.financas.config.db.UserContext;
import com.example.financas.support.PostgresIT;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prova o mecanismo de contexto de banco contra um PostgreSQL real (ADR-010): GUCs locais a transacao,
 * sem vazamento no pool (um unico conexao), papel de sistema local e funcoes auxiliares da V3.
 * O RLS ainda nao esta ligado (bloco I); aqui so o mecanismo.
 */
// Mesma configuracao do SchemaMigrationIT: o Spring reaproveita o contexto (um migrate por container).
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.clean-disabled=true",
        "spring.datasource.hikari.maximum-pool-size=1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(FlywayAutoConfiguration.class)
@Import(DbContextConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DbContextIT extends PostgresIT {

    private static final String GUC = "SELECT current_setting('app.current_user_id', true)";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager txManager;

    private TransactionTemplate tx() {
        return new TransactionTemplate(txManager);
    }

    private <T> T inTx(java.util.function.Supplier<T> action) {
        return tx().execute(s -> action.get());
    }

    private <T> T query(String sql, Class<T> type) {
        return inTx(() -> jdbc.queryForObject(sql, type));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static User user(RoleUser role) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setRole(role);
        return u;
    }

    private static void authenticate(User u, String authority) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(u, null, AuthorityUtils.createAuthorityList(authority)));
    }

    @Test
    void contexto_gerenciadorDeTransacao_ehORlsEUsadoPeloTransactionTemplate() {
        assertThat(txManager).isInstanceOf(RlsJpaTransactionManager.class);
    }

    @Test
    void transacao_comUsuarioAutenticado_gravaOIdDoUsuario() {
        User a = user(RoleUser.USER);
        authenticate(a, "ROLE_USER");

        String seen = tx().execute(s -> jdbc.queryForObject(GUC, String.class));
        UUID fn = tx().execute(s -> jdbc.queryForObject("SELECT app.current_user_id()", UUID.class));

        assertThat(seen).isEqualTo(a.getId().toString());
        assertThat(fn).isEqualTo(a.getId());
    }

    @Test
    void transacao_aposCommitERollback_naoVazaNaMesmaConexaoDoPool() {
        User a = user(RoleUser.USER);
        authenticate(a, "ROLE_USER");

        Integer pid = tx().execute(s -> jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
        assertThatThrownBy(() -> tx().execute(s -> {
            assertThat(jdbc.queryForObject(GUC, String.class)).isEqualTo(a.getId().toString());
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);

        SecurityContextHolder.clearContext();
        Integer pidAfter = tx().execute(s -> jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
        String guc = tx().execute(s -> jdbc.queryForObject(GUC, String.class));
        UUID fn = tx().execute(s -> jdbc.queryForObject("SELECT app.current_user_id()", UUID.class));

        assertThat(pidAfter).isEqualTo(pid);
        assertThat(guc).isNullOrEmpty();
        assertThat(fn).isNull();
        assertThat(jdbc.queryForObject(GUC, String.class)).isNullOrEmpty();
    }

    @Test
    void transacao_semContexto_naoDefineGucEFunciona() {
        String guc = tx().execute(s -> jdbc.queryForObject(GUC, String.class));
        Boolean admin = tx().execute(s -> jdbc.queryForObject("SELECT app.is_admin()", Boolean.class));
        String role = tx().execute(s -> jdbc.queryForObject("SELECT current_user", String.class));

        assertThat(guc).isNullOrEmpty();
        assertThat(admin).isFalse();
        assertThat(role).isEqualTo(PostgresIT.APP_ROLE);
    }

    @Test
    void isAdmin_comRoleAdminNaAuthentication_ehTrue() {
        authenticate(user(RoleUser.ADMIN), "ROLE_ADMIN");

        assertThat(query("SELECT app.is_admin()", Boolean.class)).isTrue();
    }

    @Test
    void isAdmin_preAuthDeUsuarioAdmin_ehFalse() {
        User admin = user(RoleUser.ADMIN);
        authenticate(admin, "ROLE_PRE_AUTH");

        assertThat(query("SELECT app.is_admin()", Boolean.class)).isFalse();
        assertThat(query("SELECT app.current_user_id()", UUID.class))
                .isEqualTo(admin.getId());
    }

    @Test
    void systemContext_trocaDePapelEApplicationNameSoDentroDaTransacao() {
        String inside = SystemContext.run("job:it", () ->
                tx().execute(s -> jdbc.queryForObject(
                        "SELECT current_user || '|' || current_setting('application_name')", String.class)));

        assertThat(inside).isEqualTo("financas_system|financas:job:it");
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo(PostgresIT.APP_ROLE);
        assertThat(query("SELECT current_user", String.class))
                .isEqualTo(PostgresIT.APP_ROLE);
        assertThat(jdbc.queryForObject("SELECT current_setting('application_name')", String.class))
                .doesNotContain("job:it");
    }

    @Test
    void userContextRunAs_semSecurityContext_gravaOUsuarioEMantemPapelDaAplicacao() {
        UUID b = UUID.randomUUID();

        String seen = UserContext.runAs(b, () -> tx().execute(s -> jdbc.queryForObject(
                "SELECT current_setting('app.current_user_id', true) || '|' || current_user || '|' || app.is_admin()",
                String.class)));

        assertThat(seen).isEqualTo(b + "|" + PostgresIT.APP_ROLE + "|false");
    }

    @Test
    void transacaoAninhadaRequired_herdaOContextoDaExterna() {
        User a = user(RoleUser.USER);
        authenticate(a, "ROLE_USER");

        String inner = tx().execute(outer -> tx().execute(s -> jdbc.queryForObject(GUC, String.class)));

        assertThat(inner).isEqualTo(a.getId().toString());
    }

    @Test
    void contextos_comTransacaoAtiva_lancamIllegalState() {
        tx().executeWithoutResult(s -> {
            assertThatThrownBy(() -> UserContext.runAs(UUID.randomUUID(), () -> "x"))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("fora de transacao");
            assertThatThrownBy(() -> SystemContext.run("job:x", () -> "x"))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("fora de transacao");
        });
    }

    @Test
    void funcoesDaV3_existemNoSchemaApp() {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace "
                        + "WHERE n.nspname = 'app' AND p.proname IN ('current_user_id', 'is_admin')", Integer.class);

        assertThat(count).isEqualTo(2);
    }
}
