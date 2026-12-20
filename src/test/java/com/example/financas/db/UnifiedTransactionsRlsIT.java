package com.example.financas.db;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.service.PluggyCategoryResolver;
import com.example.financas.config.db.DbContextConfig;
import com.example.financas.config.db.SystemContext;
import com.example.financas.support.PostgresIT;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V11 contra PostgreSQL real, com o pool como {@code financas_app}: RLS do modelo unificado de transacoes
 * (dono direto, MANUAL sem conta), RLS de categorias, mapa Pluggy e unique parcial.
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
@Import({DbContextConfig.class, com.example.financas.category.service.PluggyCategoryResolverImpl.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class UnifiedTransactionsRlsIT extends PostgresIT {

    private static final UUID OTHERS = Category.OTHERS_ID;

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager txManager;
    @Autowired
    private PluggyCategoryResolver resolver;

    private final List<UUID> users = new ArrayList<>();
    private UUID userA;
    private UUID userB;
    private UUID accountA;
    private UUID accountB;

    @BeforeEach
    void seed() {
        SecurityContextHolder.clearContext();
        userA = newUser();
        userB = newUser();
        accountA = newAccount(userA);
        accountB = newAccount(userB);
    }

    @AfterEach
    void clean() {
        SecurityContextHolder.clearContext();
        JdbcTemplate owner = new JdbcTemplate(ownerDataSource());
        for (UUID u : users) {
            owner.update("DELETE FROM tb_transactions WHERE user_id = ?", u);
            owner.update("DELETE FROM category WHERE owner_id = ?", u);
            owner.update("DELETE FROM account WHERE item_id IN (SELECT id FROM tb_items WHERE users_id = ?)", u);
            owner.update("DELETE FROM tb_items WHERE users_id = ?", u);
            owner.update("DELETE FROM users WHERE id = ?", u);
        }
        users.clear();
    }

    private <T> T inTx(Supplier<T> action) {
        return new TransactionTemplate(txManager).execute(s -> action.get());
    }

    private <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:unified-tx-rls", () -> inTx(action));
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

    private <T> T asUser(UUID userId, Supplier<T> action) {
        return as(userId, "ROLE_USER", action);
    }

    private UUID newUser() {
        UUID user = UUID.randomUUID();
        String hex = user.toString().replace("-", "");
        StringBuilder cpf = new StringBuilder();
        for (int i = 0; i < 11; i++) {
            cpf.append(Character.digit(hex.charAt(i), 16) % 10);
        }
        asSystem(() -> jdbc.update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                + "VALUES (?, ?, ?, 'Nome', 'hash', '1990-01-01', '11999999999', 'USER', false, now())",
                user, hex + "@teste.com", cpf.toString()));
        users.add(user);
        return user;
    }

    private UUID newAccount(UUID user) {
        UUID item = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        asSystem(() -> {
            jdbc.update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                    + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + item, user);
            return jdbc.update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                    + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 10.00, 'BRL', 'Conta', ?, now(), now())", account, "pa-" + account, item);
        });
        return account;
    }

    private int insertManual(UUID user, UUID category) {
        return jdbc.update("INSERT INTO tb_transactions (id, description, amount, date, month_year, type, source, user_id, category_id) "
                + "VALUES (?, 'Manual', -10.00, now(), '2026-12', 'EXPENSE', 'MANUAL', ?, ?)", UUID.randomUUID(), user, category);
    }

    private int insertPluggy(UUID user, UUID account, String pluggyId) {
        return jdbc.update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, source, account_id, user_id) "
                + "VALUES (?, ?, 'Pluggy', -5.00, now(), '2026-12', 'DEBIT', 'PLUGGY', ?, ?)", UUID.randomUUID(), pluggyId, account, user);
    }

    private int countTx() {
        return jdbc.queryForObject("SELECT count(*) FROM tb_transactions", Integer.class);
    }

    @Test
    void usuarioA_naoVeTransacaoDeB_manualNemPluggy() {
        asUser(userA, () -> insertManual(userA, OTHERS));
        asUser(userB, () -> insertManual(userB, OTHERS));
        asSystem(() -> insertPluggy(userB, accountB, "pt-b1"));

        assertThat(asUser(userA, this::countTx)).isEqualTo(1);
        assertThat(asUser(userB, this::countTx)).isEqualTo(2);
    }

    @Test
    void semContexto_transacoes_devolvemZeroLinhasENaoGravam() {
        asUser(userA, () -> insertManual(userA, OTHERS));

        assertThat(inTx(this::countTx)).isZero();
        assertThatThrownBy(() -> inTx(() -> insertManual(userA, OTHERS)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void admin_naoVeTransacaoDeOutroUsuario() {
        asUser(userA, () -> insertManual(userA, OTHERS));
        UUID admin = newUser();

        assertThat(as(admin, "ROLE_ADMIN", this::countTx)).isZero();
    }

    @Test
    void usuarioA_naoGravaTransacaoParaB_nemComContaDeB() {
        assertThatThrownBy(() -> asUser(userA, () -> insertManual(userB, OTHERS)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
        assertThatThrownBy(() -> asUser(userA, () -> insertPluggy(userA, accountB, "pt-x")))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void usuarioA_naoUsaCategoriaPrivadaDeB() {
        UUID categoryB = UUID.randomUUID();
        asUser(userB, () -> jdbc.update("INSERT INTO category (id, owner_id, name, kind) VALUES (?, ?, 'Pets', 'EXPENSE')", categoryB, userB));

        assertThatThrownBy(() -> asUser(userA, () -> insertManual(userA, categoryB)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
        assertThat(asUser(userB, () -> insertManual(userB, categoryB))).isEqualTo(1);
    }

    @Test
    void pluggyDuplicado_violaOUniqueParcial_manualSemIdNaoConflita() {
        asSystem(() -> insertPluggy(userA, accountA, "pt-dup"));

        assertThatThrownBy(() -> asSystem(() -> insertPluggy(userA, accountA, "pt-dup")))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("uk_tb_transactions_account_pluggy_id");
        asUser(userA, () -> {
            insertManual(userA, OTHERS);
            insertManual(userA, OTHERS);
            return null;
        });
        assertThat(asUser(userA, this::countTx)).isEqualTo(3);
    }

    @Test
    void pluggySemConta_violaOCheck() {
        assertThatThrownBy(() -> asSystem(() -> jdbc.update(
                "INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, type, source, user_id) "
                        + "VALUES (?, 'p', 'd', 1, now(), '2026-12', 'CREDIT', 'PLUGGY', ?)", UUID.randomUUID(), userA)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("ck_tb_transactions_pluggy_keys");
    }

    @Test
    void categoriasPadrao_legiveisPorTodos_masNaoEscritasPelosUsuarios() {
        assertThat(asUser(userA, () -> jdbc.queryForObject("SELECT count(*) FROM category WHERE owner_id IS NULL", Integer.class)))
                .isGreaterThanOrEqualTo(15);
        assertThat(inTx(() -> jdbc.queryForObject("SELECT count(*) FROM category WHERE owner_id IS NULL", Integer.class)))
                .isGreaterThanOrEqualTo(15);

        assertThat(asUser(userA, () -> jdbc.update("UPDATE category SET name = 'x' WHERE id = ?", OTHERS))).isZero();
        assertThat(asUser(userA, () -> jdbc.update("DELETE FROM category WHERE id = ?", OTHERS))).isZero();
        assertThatThrownBy(() -> asUser(userA, () -> jdbc.update(
                "INSERT INTO category (id, owner_id, name, kind) VALUES (?, NULL, 'Falsa', 'EXPENSE')", UUID.randomUUID())))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void categoriaDoUsuario_soODonoVe_eNomeUnicoCaseInsensitiveEntreAtivas() {
        asUser(userA, () -> jdbc.update("INSERT INTO category (id, owner_id, name, kind) VALUES (?, ?, 'Pets', 'EXPENSE')", UUID.randomUUID(), userA));

        assertThat(asUser(userB, () -> jdbc.queryForObject("SELECT count(*) FROM category WHERE name = 'Pets'", Integer.class))).isZero();
        assertThatThrownBy(() -> asUser(userA, () -> jdbc.update(
                "INSERT INTO category (id, owner_id, name, kind) VALUES (?, ?, 'pets', 'EXPENSE')", UUID.randomUUID(), userA)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("uk_category_owner_name_active");
        assertThat(asUser(userB, () -> jdbc.update("INSERT INTO category (id, owner_id, name, kind) VALUES (?, ?, 'Pets', 'EXPENSE')", UUID.randomUUID(), userB)))
                .isEqualTo(1);
    }

    @Test
    void mapaPluggy_appSoLe_eResolverUsaOMapaComFallbackParaOutros() {
        assertThat(asUser(userA, () -> jdbc.queryForObject("SELECT count(*) FROM pluggy_category_map", Integer.class))).isPositive();
        assertThatThrownBy(() -> asUser(userA, () -> jdbc.update(
                "INSERT INTO pluggy_category_map (id, pluggy_category, category_id) VALUES (?, 'x', ?)", UUID.randomUUID(), OTHERS)))
                .isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("permission denied");

        assertThat(resolver.resolve("Groceries").getName()).isEqualTo("Supermercado");
        assertThat(resolver.resolve("  EATING OUT ").getName()).isEqualTo("Alimentação");
        assertThat(resolver.resolve("categoria desconhecida").getId()).isEqualTo(OTHERS);
        assertThat(resolver.resolve(null).getName()).isEqualTo("Outros");
        assertThat(resolver.resolve(" ").getName()).isEqualTo("Outros");
    }

    @Test
    void policies_deCategoriaEMapa_naoUsamIsAdmin() {
        assertThat(jdbc.queryForList("SELECT policyname FROM pg_policies WHERE tablename IN ('category', 'pluggy_category_map', 'tb_transactions') "
                + "AND (qual LIKE '%is_admin%' OR with_check LIKE '%is_admin%')", String.class)).isEmpty();
    }
}
