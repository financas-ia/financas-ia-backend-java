package com.example.financas.config.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Derruba o boot se o papel de conexao da aplicacao ignora o RLS (ADR-010): superusuario, {@code BYPASSRLS}
 * ou dono de tabelas do schema {@code public}. Nesses casos o RLS viraria no-op silencioso.
 * So atua em PostgreSQL (o H2 dos testes unitarios nao tem RLS).
 */
@Component
public class RlsStartupGuard implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RlsStartupGuard.class);

    private final DataSource dataSource;

    public RlsStartupGuard(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) throws SQLException {
        String product;
        try (var connection = dataSource.getConnection()) {
            product = connection.getMetaData().getDatabaseProductName();
        }
        if (!"PostgreSQL".equals(product)) {
            return;
        }
        verify(new JdbcTemplate(dataSource));
        log.info("RlsStartupGuard: papel de conexao sem superuser, sem BYPASSRLS e sem tabelas proprias");
    }

    /** Lanca {@link IllegalStateException} com a lista de violacoes do papel de conexao atual. */
    public static void verify(JdbcTemplate jdbc) {
        List<String> problems = new ArrayList<>();
        String role = jdbc.queryForObject("SELECT current_user", String.class);

        var flags = jdbc.queryForMap("SELECT rolsuper, rolbypassrls FROM pg_roles WHERE rolname = current_user");
        if (Boolean.TRUE.equals(flags.get("rolsuper"))) {
            problems.add("o papel e superusuario");
        }
        if (Boolean.TRUE.equals(flags.get("rolbypassrls"))) {
            problems.add("o papel tem BYPASSRLS");
        }
        List<String> owned = jdbc.queryForList(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tableowner = current_user ORDER BY tablename",
                String.class);
        if (!owned.isEmpty()) {
            problems.add("o papel e dono de tabelas " + owned);
        }

        if (!problems.isEmpty()) {
            throw new IllegalStateException("RLS inoperante: a aplicacao conectou como '" + role + "' e "
                    + String.join("; ", problems)
                    + ". Use o papel financas_app em DB_APP_USER/DB_APP_PASS (ADR-010).");
        }
    }
}
