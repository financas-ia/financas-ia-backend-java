package com.example.financas.db;

import com.example.financas.auth.domain.entity.TwoFactorCode;
import com.example.financas.auth.repository.TwoFactorCodeRepository;
import com.example.financas.config.db.DbContextConfig;
import com.example.financas.config.db.SystemContext;
import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.support.PostgresIT;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Isolamento por usuario com RLS ligado (V5/V6), contra PostgreSQL real e com o pool conectando como
 * {@code financas_app}: SQL direto e repositorios, usuario A x B, ADMIN, pre-auth, sem contexto e sistema.
 */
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
class RlsIsolationIT extends PostgresIT {

    /** Tabela -> coluna do id, para as 11 tabelas com dono. */
    private static final List<String> TABLES = List.of(
            "users", "refresh_tokens", "password_recovery", "two_factor_codes",
            "tb_items", "account", "tb_transactions", "budget", "forecast", "tb_ia", "category_rule");

    record Seed(UUID userId, Map<String, Object> ids) {
        Object id(String table) {
            return ids.get(table);
        }
    }

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager txManager;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private TransactionsRepository transactionsRepository;
    @Autowired
    private BudgetRepository budgetRepository;
    @Autowired
    private TwoFactorCodeRepository twoFactorCodeRepository;
    @Autowired
    private com.example.financas.category.repository.CategoryRuleRepository categoryRuleRepository;

    private Seed a;
    private Seed b;
    private Seed admin;

    @BeforeEach
    void seed() {
        SecurityContextHolder.clearContext();
        a = seed(RoleUser.USER);
        b = seed(RoleUser.USER);
        admin = seed(RoleUser.ADMIN);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ----- helpers -----

    private <T> T inTx(Supplier<T> action) {
        return new TransactionTemplate(txManager).execute(s -> action.get());
    }

    private <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:rls-seed", () -> inTx(action));
    }

    private <T> T as(UUID userId, String authority, Supplier<T> action) {
        User u = new User();
        u.setId(userId);
        u.setRole(RoleUser.USER);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(u, null, AuthorityUtils.createAuthorityList(authority)));
        try {
            return inTx(action);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private <T> T asUser(Seed s, Supplier<T> action) {
        return as(s.userId(), "ROLE_USER", action);
    }

    private Seed seed(RoleUser role) {
        UUID user = UUID.randomUUID();
        String suffix = user.toString().replace("-", "");
        Map<String, Object> ids = new LinkedHashMap<>();
        UUID item = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID tx = UUID.randomUUID();
        UUID budget = UUID.randomUUID();
        UUID forecast = UUID.randomUUID();
        UUID ia = UUID.randomUUID();
        UUID rule = UUID.randomUUID();
        UUID refresh = UUID.randomUUID();
        UUID recovery = UUID.randomUUID();
        ids.put("users", user);
        ids.put("tb_items", item);
        ids.put("account", account);
        ids.put("tb_transactions", tx);
        ids.put("budget", budget);
        ids.put("forecast", forecast);
        ids.put("tb_ia", ia);
        ids.put("category_rule", rule);
        ids.put("refresh_tokens", refresh);
        ids.put("password_recovery", recovery);
        asSystem(() -> {
            jdbc.update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                    + "VALUES (?, ?, ?, 'Nome', 'hash', '1990-01-01', '11999999999', ?, false, now())",
                    user, suffix + "@teste.com", cpfDigits(suffix), role.name());
            jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                    + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + suffix, user);
            jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                    + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + suffix, item);
            jdbc.update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, account_id, user_id) "
                    + "VALUES (?, ?, 'Compra', 5.00, now(), '2026-12', 'DEBIT', ?, ?)", tx, "pt-" + suffix, account, user);
            jdbc.update("INSERT INTO budget (id, month_budget, month_forecast, month_expenses, month_year, expected_returns, users_id, created_at) "
                    + "VALUES (?, 100.00, 0, 0, '2026-12', 0, ?, now())", budget, user);
            jdbc.update("INSERT INTO forecast (id, user_id, month_year, predicted_amount, method, history_months, created_at, updated_at) "
                    + "VALUES (?, ?, '12/2026', 1.00, 'WMA_SEASONAL', 6, now(), now())", forecast, user);
            jdbc.update("INSERT INTO tb_ia (id, insight, user_id, month_year, created_at, updated_at) VALUES (?, 'x', ?, '12/2026', now(), now())", ia, user);
            jdbc.update("INSERT INTO category_rule (id, user_id, description_key, category_id, hits, created_at, updated_at) "
                    + "VALUES (?, ?, 'uber trip', ?, 1, now(), now())", rule, user, com.example.financas.category.domain.entity.Category.OTHERS_ID);
            jdbc.update("INSERT INTO refresh_tokens (id, token_hash, family_id, expires_at, user_id, created_at, updated_at) "
                    + "VALUES (?, ?, ?, now() + interval '7 days', ?, now(), now())",
                    refresh, hash64("rt-" + suffix), UUID.randomUUID(), user);
            jdbc.update("INSERT INTO password_recovery (id, user_id, token, valid, expiration_date, created_at, updated_at) "
                    + "VALUES (?, ?, ?, true, now() + interval '10 minutes', now(), now())", recovery, user, "pr-" + suffix);
            Long codeId = jdbc.queryForObject("INSERT INTO two_factor_codes (user_id, valid, code, expiration_time, created_at, updated_at) "
                    + "VALUES (?, true, 'hash', now() + interval '10 minutes', now(), now()) RETURNING id", Long.class, user);
            ids.put("two_factor_codes", codeId);
            return null;
        });
        return new Seed(user, ids);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private List<Object> idsOf(String table) {
        return jdbc.queryForList("SELECT id FROM " + table).stream().map(r -> (Object) r.values().iterator().next()).toList();
    }

    // ----- sem contexto -----

    @Test
    void semContexto_todasAsTabelas_devolvemZeroLinhas() {
        for (String table : TABLES) {
            assertThat(inTx(() -> count(table))).as(table).isZero();
        }
    }

    @Test
    void semContexto_nenhumaGravacaoEAceita() {
        assertThatThrownBy(() -> inTx(() -> jdbc.update(
                "INSERT INTO tb_ia (id, insight, user_id, month_year, created_at, updated_at) VALUES (?, 'x', ?, '12/2026', now(), now())",
                UUID.randomUUID(), a.userId())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
        assertThat(inTx(() -> jdbc.update("UPDATE budget SET month_budget = 1"))).isZero();
        assertThat(inTx(() -> jdbc.update("DELETE FROM tb_transactions"))).isZero();
    }

    // ----- usuario A x B -----

    @Test
    void usuarioA_leTodasAsTabelasPorQueryNativa_vendoSoOsProprios() {
        for (String table : TABLES) {
            List<Object> seen = asUser(a, () -> idsOf(table));
            assertThat(seen).as(table).contains(a.id(table)).doesNotContain(b.id(table)).doesNotContain(admin.id(table));
        }
    }

    @Test
    void usuarioA_buscaPorIdLinhasDeB_naoEncontra() {
        for (String table : TABLES) {
            Object other = b.id(table);
            Integer found = asUser(a, () -> jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ?", Integer.class, other));
            assertThat(found).as(table).isZero();
        }
    }

    @Test
    void usuarioA_repositorios_findByIdDeB_devolveVazio() {
        asUser(a, () -> {
            assertThat(userRepository.findById(b.userId())).isEmpty();
            assertThat(itemRepository.findById((UUID) b.id("tb_items"))).isEmpty();
            assertThat(accountRepository.findById((UUID) b.id("account"))).isEmpty();
            assertThat(transactionsRepository.findById((UUID) b.id("tb_transactions"))).isEmpty();
            assertThat(budgetRepository.findById((UUID) b.id("budget"))).isEmpty();
            return null;
        });
        asUser(a, () -> {
            assertThat(userRepository.findById(a.userId())).isPresent();
            assertThat(transactionsRepository.findById((UUID) a.id("tb_transactions"))).isPresent();
            assertThat(budgetRepository.findById((UUID) a.id("budget"))).isPresent();
            assertThat(userRepository.findAll()).extracting(User::getId).containsExactly(a.userId());
            return null;
        });
    }

    @Test
    void usuarioA_insertEmTransacaoApontandoContaDeB_eRejeitado() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, account_id, user_id) "
                        + "VALUES (?, 'x', 'd', 1, now(), '2026-12', 'DEBIT', ?, ?)", UUID.randomUUID(), b.id("account"), a.userId())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void usuarioA_insertEmContaApontandoItemDeB_eRejeitado() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                        + "VALUES (?, 'x', 'BANK', 'C', '1', 1, 'BRL', 'n', ?, now(), now())", UUID.randomUUID(), b.id("tb_items"))))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void usuarioA_insertEmBudgetEmNomeDeB_eRejeitado() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO budget (id, month_forecast, month_expenses, month_year, expected_returns, users_id, created_at) "
                        + "VALUES (?, 0, 0, '2027-01', 0, ?, now())", UUID.randomUUID(), b.userId())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void usuarioA_insertEmForecastEmNomeDeB_eRejeitado() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO forecast (id, user_id, month_year, predicted_amount, method, history_months, created_at, updated_at) "
                        + "VALUES (?, ?, '01/2027', 1.00, 'WMA_SEASONAL', 6, now(), now())", UUID.randomUUID(), b.userId())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void usuarioA_insertEmCategoryRuleEmNomeDeB_eRejeitado() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO category_rule (id, user_id, description_key, category_id, hits, created_at, updated_at) "
                        + "VALUES (?, ?, 'x', ?, 1, now(), now())", UUID.randomUUID(), b.userId(),
                com.example.financas.category.domain.entity.Category.OTHERS_ID)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void categoryRule_insertIfAbsentDuasVezes_mantemUmaLinhaComAPrimeiraCategoria() {
        UUID alimentacao = UUID.fromString("a0000000-0000-7000-8000-000000000002");
        UUID outros = com.example.financas.category.domain.entity.Category.OTHERS_ID;
        assertThat(asUser(a, () -> categoryRuleRepository.insertIfAbsent(UUID.randomUUID(), a.userId(), "padaria",
                alimentacao, Instant.now()))).isEqualTo(1);
        assertThat(asUser(a, () -> categoryRuleRepository.insertIfAbsent(UUID.randomUUID(), a.userId(), "padaria",
                outros, Instant.now()))).isZero();

        var rule = asUser(a, () -> categoryRuleRepository.findByUserIdAndDescriptionKey(a.userId(), "padaria")).orElseThrow();
        assertThat(rule.getCategoryId()).isEqualTo(alimentacao);
        assertThat(rule.getHits()).isEqualTo(1);
        assertThat(asUser(a, () -> jdbc.queryForObject(
                "SELECT count(*) FROM category_rule WHERE description_key = 'padaria'", Integer.class))).isEqualTo(1);
        // B com a mesma descricao tem regra propria e nao ve a de A
        assertThat(asUser(b, () -> categoryRuleRepository.findByUserIdAndDescriptionKey(a.userId(), "padaria"))).isEmpty();
    }

    @Test
    void categoryRule_excluirCategoriaDoUsuario_apagaAsRegrasDela() {
        UUID cat = UUID.randomUUID();
        asUser(a, () -> jdbc.update("INSERT INTO category (id, owner_id, name, kind, active, created_at, updated_at) "
                + "VALUES (?, ?, 'Minha', 'EXPENSE', true, now(), now())", cat, a.userId()));
        asUser(a, () -> categoryRuleRepository.insertIfAbsent(UUID.randomUUID(), a.userId(), "minha loja", cat, Instant.now()));

        asUser(a, () -> jdbc.update("DELETE FROM category WHERE id = ?", cat));

        assertThat(asUser(a, () -> categoryRuleRepository.findByUserIdAndDescriptionKey(a.userId(), "minha loja"))).isEmpty();
    }

    @Test
    void forecast_unicidadePorUsuarioMesETotalOuCategoria() {
        String sql = "INSERT INTO forecast (id, user_id, category_id, month_year, predicted_amount, method, history_months, created_at, updated_at) "
                + "VALUES (?, ?, ?, '02/2027', 1.00, 'WMA_SEASONAL', 6, now(), now())";
        UUID outros = com.example.financas.category.domain.entity.Category.OTHERS_ID;
        UUID alimentacao = UUID.fromString("a0000000-0000-7000-8000-000000000002");
        asUser(a, () -> jdbc.update(sql, UUID.randomUUID(), a.userId(), null));
        asUser(a, () -> jdbc.update(sql, UUID.randomUUID(), a.userId(), outros));
        asUser(a, () -> jdbc.update(sql, UUID.randomUUID(), a.userId(), alimentacao));
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(sql, UUID.randomUUID(), a.userId(), null)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("uk_forecast_user_month_total");
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(sql, UUID.randomUUID(), a.userId(), outros)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("uk_forecast_user_month_category");
    }

    @Test
    void usuarioA_updateEDeleteEmLinhasDeB_afetamZeroLinhas() {
        assertThat(asUser(a, () -> jdbc.update("UPDATE budget SET month_budget = 999 WHERE id = ?", b.id("budget")))).isZero();
        assertThat(asUser(a, () -> jdbc.update("DELETE FROM budget WHERE id = ?", b.id("budget")))).isZero();
        assertThat(asUser(a, () -> jdbc.update("UPDATE users SET name = 'x' WHERE id = ?", b.userId()))).isZero();
        assertThat(asUser(a, () -> jdbc.update("DELETE FROM users WHERE id = ?", b.userId()))).isZero();
        assertThat(asUser(a, () -> jdbc.update("UPDATE tb_transactions SET description = 'x' WHERE id = ?", b.id("tb_transactions")))).isZero();
        assertThat(asSystem(() -> jdbc.queryForObject(
                "SELECT month_budget FROM budget WHERE id = ?", java.math.BigDecimal.class, b.id("budget"))))
                .isEqualByComparingTo("100.00");
    }

    @Test
    void usuarioA_naoPodeMoverLinhaPropriaParaB_withCheck() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update("UPDATE tb_ia SET user_id = ? WHERE id = ?", b.userId(), a.id("tb_ia"))))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void usuarioA_naoLeTbIaDeB_zeroLinhas() {
        assertThat(asUser(a, () -> jdbc.queryForList("SELECT id FROM tb_ia WHERE id = ?", b.id("tb_ia")))).isEmpty();
        assertThat(asUser(a, () -> jdbc.queryForList("SELECT id FROM tb_ia WHERE user_id = ?", b.userId()))).isEmpty();
    }

    @Test
    void tbIa_insightComTextoLongoEAceito() {
        String longText = "a".repeat(5000);
        asUser(a, () -> jdbc.update("UPDATE tb_ia SET insight = ? WHERE id = ?", longText, a.id("tb_ia")));
        assertThat(asUser(a, () -> jdbc.queryForObject("SELECT length(insight) FROM tb_ia WHERE id = ?",
                Integer.class, a.id("tb_ia")))).isEqualTo(5000);
    }

    @Test
    void tbIa_doisInsightsDoMesmoUsuarioEMes_violaUnicidade() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO tb_ia (id, insight, user_id, month_year, created_at, updated_at) VALUES (?, 'y', ?, '12/2026', now(), now())",
                UUID.randomUUID(), a.userId())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("uk_tb_ia_user_month");
    }

    @Test
    void tbIa_sourceInvalidoViolaCheck() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO tb_ia (id, insight, user_id, month_year, source, created_at, updated_at) VALUES (?, 'y', ?, '11/2026', 'OUTRO', now(), now())",
                UUID.randomUUID(), a.userId())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("ck_tb_ia_source");
    }

    @Test
    void usuarioA_naoInsereEmUsers_semGrantDeInsert() {
        assertThatThrownBy(() -> asUser(a, () -> jdbc.update(
                "INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                        + "VALUES (?, 'x@x.com', '00000000000', 'n', 'p', '1990-01-01', '1', 'USER', false, now())", UUID.randomUUID())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");
    }

    // ----- ADMIN -----

    @Test
    void admin_leTodosOsUsers_masDadosFinanceirosSoOsProprios() {
        List<Object> users = as(admin.userId(), "ROLE_ADMIN", () -> idsOf("users"));
        assertThat(users).contains(a.userId(), b.userId(), admin.userId());

        for (String table : List.of("account", "tb_transactions", "budget", "forecast", "tb_items", "tb_ia",
                "refresh_tokens", "password_recovery", "two_factor_codes")) {
            List<Object> seen = as(admin.userId(), "ROLE_ADMIN", () -> idsOf(table));
            assertThat(seen).as(table).containsExactly(admin.id(table));
        }
    }

    @Test
    void admin_editaEApagaUsers_masNaoDadosFinanceirosDeTerceiros() {
        assertThat(as(admin.userId(), "ROLE_ADMIN", () -> jdbc.update("UPDATE users SET name = 'Editado' WHERE id = ?", b.userId()))).isEqualTo(1);
        assertThat(as(admin.userId(), "ROLE_ADMIN", () -> jdbc.update("UPDATE budget SET month_budget = 1 WHERE id = ?", b.id("budget")))).isZero();
        assertThat(as(admin.userId(), "ROLE_ADMIN", () -> jdbc.update("DELETE FROM tb_transactions WHERE id = ?", b.id("tb_transactions")))).isZero();
        assertThat(as(admin.userId(), "ROLE_ADMIN", () -> transactionsRepository.findById((UUID) b.id("tb_transactions")))).isEmpty();
    }

    @Test
    void preAuth_principalAdminSemRoleAdmin_naoEnxergaOutrosUsers() {
        // /auth/verify-2fa: o principal e o usuario, mas a authority e so ROLE_PRE_AUTH.
        List<Object> users = as(admin.userId(), "ROLE_PRE_AUTH", () -> idsOf("users"));
        assertThat(users).containsExactly(admin.userId());
    }

    // ----- fluxo de 2FA (pre-auth) -----

    @Test
    void preAuth_twoFactorCodes_leConsomeEGravaSoOsDoProprioUsuario() {
        User userA = asSystem(() -> userRepository.findById(a.userId()).orElseThrow());
        User userB = asSystem(() -> userRepository.findById(b.userId()).orElseThrow());
        Long codeA = (Long) a.id("two_factor_codes");
        Long codeB = (Long) b.id("two_factor_codes");

        List<TwoFactorCode> own = as(a.userId(), "ROLE_PRE_AUTH", () -> twoFactorCodeRepository.findByUserAndValidTrue(userA));
        List<TwoFactorCode> foreign = as(a.userId(), "ROLE_PRE_AUTH", () -> twoFactorCodeRepository.findByUserAndValidTrue(userB));
        assertThat(own).extracting(TwoFactorCode::getId).containsExactly(codeA);
        assertThat(foreign).isEmpty();

        assertThat(as(a.userId(), "ROLE_PRE_AUTH", () -> twoFactorCodeRepository.consume(codeB, Instant.now()))).isZero();
        assertThat(as(a.userId(), "ROLE_PRE_AUTH", () -> twoFactorCodeRepository.consume(codeA, Instant.now()))).isEqualTo(1);
        assertThat(as(a.userId(), "ROLE_PRE_AUTH", () -> twoFactorCodeRepository.consume(codeA, Instant.now()))).isZero();

        // Refresh token do proprio usuario pode ser gravado no verify-2fa; o de outro, nao.
        assertThat(as(a.userId(), "ROLE_PRE_AUTH", () -> jdbc.update(
                "INSERT INTO refresh_tokens (id, token_hash, family_id, expires_at, user_id, created_at, updated_at) "
                        + "VALUES (?, ?, ?, now() + interval '7 days', ?, now(), now())",
                UUID.randomUUID(), hash64("n-" + UUID.randomUUID()), UUID.randomUUID(), a.userId()))).isEqualTo(1);
        assertThatThrownBy(() -> as(a.userId(), "ROLE_PRE_AUTH", () -> jdbc.update(
                "INSERT INTO refresh_tokens (id, token_hash, family_id, expires_at, user_id, created_at, updated_at) "
                        + "VALUES (?, ?, ?, now() + interval '7 days', ?, now(), now())",
                UUID.randomUUID(), hash64("n-" + UUID.randomUUID()), UUID.randomUUID(), b.userId())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    // ----- sistema -----

    @Test
    void sistema_veTodasAsLinhasEGravaEmQualquerTabela() {
        for (String table : TABLES) {
            List<Object> seen = asSystem(() -> idsOf(table));
            assertThat(seen).as(table).contains(a.id(table), b.id(table), admin.id(table));
        }
        // cadastro: INSERT em users so pelo sistema
        UUID novo = UUID.randomUUID();
        String s = novo.toString().replace("-", "");
        assertThat(asSystem(() -> jdbc.update(
                "INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                        + "VALUES (?, ?, ?, 'n', 'p', '1990-01-01', '1', 'USER', false, now())", novo, s + "@t.com", cpfDigits(s)))).isEqualTo(1);
    }

    @Test
    void sistema_leUsuarioPorEmail_comoNaCargaDeAutenticacao() {
        String email = asSystem(() -> jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, b.userId()));
        assertThat(asSystem(() -> userRepository.findByEmail(email))).isPresent();
        // Sem contexto de sistema, o mesmo e-mail nao e encontrado: a unicidade/autenticacao dependem do sistema.
        assertThat(inTx(() -> userRepository.findByEmail(email))).isEmpty();
    }

    // ----- webhook (runAs) -----

    @Test
    void runAs_gravaDadosDoProprioDono_masNaoContaDeOutroUsuario() {
        UUID conta = UUID.randomUUID();
        assertThat(UserContext.runAs(a.userId(), () -> inTx(() -> jdbc.update(
                "INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                        + "VALUES (?, 'w', 'BANK', 'C', '1', 1, 'BRL', 'n', ?, now(), now())", conta, a.id("tb_items"))))).isEqualTo(1);

        assertThatThrownBy(() -> UserContext.runAs(a.userId(), () -> inTx(() -> jdbc.update(
                "INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                        + "VALUES (?, 'w2', 'BANK', 'C', '1', 1, 'BRL', 'n', ?, now(), now())", UUID.randomUUID(), b.id("tb_items")))))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
        assertThat(UserContext.runAs(a.userId(), () -> inTx(() -> jdbc.update(
                "UPDATE tb_items SET status = 'ERROR' WHERE id = ?", b.id("tb_items"))))).isZero();
        assertThat(UserContext.runAs(a.userId(), () -> inTx(() -> jdbc.update(
                "UPDATE tb_items SET status = 'ERROR' WHERE id = ?", a.id("tb_items"))))).isEqualTo(1);
    }

    // ----- papeis -----

    @Test
    void app_naoAssumeODonoDoSchema_eSoAssumeOPapelDeSistemaDentroDaTransacao() {
        assertThatThrownBy(() -> jdbc.execute("SET ROLE financas_owner"))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");

        assertThat(inTx(() -> {
            jdbc.execute("SET LOCAL ROLE financas_system");
            return jdbc.queryForObject("SELECT current_user", String.class);
        })).isEqualTo("financas_system");
        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo(APP_ROLE);
    }

    @Test
    void authAttempts_appForaDoSistema_negado_eDentroDoSistemaLeEGrava() {
        assertThatThrownBy(() -> inTx(() -> jdbc.queryForList("SELECT * FROM auth_attempts")))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");
        assertThatThrownBy(() -> as(a.userId(), "ROLE_USER", () -> jdbc.queryForList("SELECT * FROM auth_attempts")))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");

        UUID id = UUID.randomUUID();
        assertThat(SystemContext.run("auth:rate-limit", () -> inTx(() -> jdbc.update(
                "INSERT INTO auth_attempts (id, scope, key_hash, failures, window_started_at, updated_at) "
                        + "VALUES (?, 'LOGIN_IP', ?, 1, now(), now())", id, id.toString().replace("-", "") + "00000000000000000000000000000000")))).isEqualTo(1);
        assertThat(SystemContext.run("auth:rate-limit", () -> inTx(() -> jdbc.queryForObject(
                "SELECT count(*) FROM auth_attempts WHERE id = ?", Integer.class, id)))).isEqualTo(1);
    }

    /** 11 digitos derivados do sufixo hexadecimal (a V7 exige CPF so com digitos; DV e validado na aplicacao). */
    private static String cpfDigits(String hex) {
        StringBuilder sb = new StringBuilder(11);
        for (int i = 0; i < 11; i++) {
            sb.append(Character.digit(hex.charAt(i), 16) % 10);
        }
        return sb.toString();
    }

    /** token_hash e varchar(64) unico: o teste usa um hex de 64 caracteres derivado do valor. */
    private static String hash64(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
