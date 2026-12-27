package com.example.financas.pluggy;

import ai.pluggy.client.PluggyClient;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.mail.MailService;
import com.example.financas.support.PostgresIT;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Base dos ITs de repositorio/servico do Pluggy em PostgreSQL real, com RLS ligado e o pool como
 * {@code financas_app}. A configuracao do contexto e a mesma de {@code RlsHttpIT} (reaproveita o cache do Spring).
 * Dados semeados pelo dono do schema (ignora RLS); leituras e execucoes via {@code SystemContext}/{@code UserContext}.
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
public abstract class PluggyPostgresBase extends PostgresIT {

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
    protected PlatformTransactionManager txManager;

    private JdbcTemplate owner;
    private final List<UUID> seededUsers = new ArrayList<>();

    protected JdbcTemplate owner() {
        if (owner == null) {
            owner = new JdbcTemplate(ownerDataSource());
        }
        return owner;
    }

    protected <T> T inTx(Supplier<T> action) {
        return new TransactionTemplate(txManager).execute(s -> action.get());
    }

    protected <T> T asSystem(Supplier<T> action) {
        return SystemContext.run("test:pluggy-it", () -> inTx(action));
    }

    /** Remove o que o teste semeou (o dono ignora RLS; ordem respeita as FKs). */
    protected void cleanSeed() {
        for (UUID u : seededUsers) {
            owner().update("DELETE FROM tb_transactions WHERE user_id = ?", u);
            owner().update("DELETE FROM category WHERE owner_id = ?", u);
            owner().update("DELETE FROM account WHERE item_id IN (SELECT id FROM tb_items WHERE users_id = ?)", u);
            owner().update("DELETE FROM investment_position WHERE user_id = ?", u);
            owner().update("DELETE FROM tb_items WHERE users_id = ?", u);
            owner().update("DELETE FROM forecast WHERE user_id = ?", u);
            owner().update("DELETE FROM budget WHERE users_id = ?", u);
            owner().update("DELETE FROM users WHERE id = ?", u);
        }
        seededUsers.clear();
    }

    /** Usuario com item e duas contas. */
    protected record Person(UUID userId, UUID account1, UUID account2) {
    }

    protected Person seedPerson() {
        UUID user = UUID.randomUUID();
        String suffix = user.toString().replace("-", "");
        UUID item = UUID.randomUUID();
        UUID account1 = UUID.randomUUID();
        UUID account2 = UUID.randomUUID();
        owner().update("INSERT INTO users (id, email, cpf, name, password, date_of_birth, phone_number, role, two_factor_enabled, created_at) "
                + "VALUES (?, ?, ?, 'Nome', 'hash', '1990-01-01', '11999999999', 'USER', false, now())",
                user, suffix + "@teste.com", cpfDigits(suffix));
        seededUsers.add(user);
        owner().update("INSERT INTO tb_items (id, pluggy_item_id, status, institution_name, institution_image_url, users_id) "
                + "VALUES (?, ?, 'UPDATED', 'Banco', 'http://img', ?)", item, "pl-" + suffix, user);
        for (UUID account : List.of(account1, account2)) {
            owner().update("INSERT INTO account (id, pluggy_account_id, type, subtype, number, balance, currency_code, name, item_id, created_at, updated_at) "
                    + "VALUES (?, ?, 'BANK', 'CHECKING', '1', 10.00, 'BRL', 'Conta', ?, now(), now())",
                    account, "pa-" + account, item);
        }
        return new Person(user, account1, account2);
    }

    /** {@code isoDate} com offset, ex.: {@code 2026-03-01T00:00:00-03:00}. */
    protected void seedTransaction(UUID account, String amount, String category, String isoDate) {
        UUID categoryId = defaultCategoryId(category);
        owner().update("INSERT INTO tb_transactions (id, pluggy_transactions_id, description, amount, date, month_year, category_id, type, account_id, user_id) "
                + "VALUES (?, ?, 'desc', ?::numeric, ?::timestamptz, '03/2026', ?, 'DEBIT', ?, "
                + "(SELECT i.users_id FROM account a JOIN tb_items i ON i.id = a.item_id WHERE a.id = ?))",
                UUID.randomUUID(), "pt-" + UUID.randomUUID(), amount, isoDate, categoryId, account, account);
    }

    /** Categoria padrao (owner nulo) com o nome dado; cria se nao existir e devolve o id. */
    protected UUID defaultCategoryId(String name) {
        owner().update("INSERT INTO category (id, owner_id, name, kind) VALUES (?, NULL, ?, 'BOTH') ON CONFLICT DO NOTHING",
                UUID.randomUUID(), name);
        return owner().queryForObject("SELECT id FROM category WHERE owner_id IS NULL AND lower(name) = lower(?)", UUID.class, name);
    }

    protected void seedBudget(UUID userId, String monthYear, String monthExpenses) {
        owner().update("INSERT INTO budget (id, month_budget, month_forecast, month_expenses, month_year, expected_returns, users_id, created_at) "
                + "VALUES (?, 100.00, 0, ?::numeric, ?, 0, ?, now())", UUID.randomUUID(), monthExpenses, monthYear, userId);
    }

    /** 11 digitos derivados do sufixo hexadecimal (a V7 exige CPF so com digitos). */
    private static String cpfDigits(String hex) {
        StringBuilder sb = new StringBuilder(11);
        for (int i = 0; i < 11; i++) {
            sb.append(Character.digit(hex.charAt(i), 16) % 10);
        }
        return sb.toString();
    }
}
