package com.example.financas.support;

import org.junit.jupiter.api.BeforeAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Base dos testes de integracao com PostgreSQL real (ADR-010).
 *
 * <ul>
 *   <li>Container {@code postgres:15} com o script real {@code docker/postgres/init/01-roles.sh},
 *       que cria o papel {@code financas_app}; a senha e gerada a cada execucao.</li>
 *   <li>Flyway roda como dono do schema (superusuario do container) e o pool da aplicacao
 *       conecta como {@code financas_app}.</li>
 *   <li>Sem Docker o teste e pulado; com a variavel {@code CI} definida ele falha (o CI nao pode pular).</li>
 * </ul>
 */
public abstract class PostgresIT {

    public static final String APP_ROLE = "financas_app";

    private static final String OWNER_USER = "financas_owner";
    private static final String OWNER_PASS = "owner-" + UUID.randomUUID();
    private static final String APP_PASS = "app-" + UUID.randomUUID();

    private static PostgreSQLContainer postgres;

    @BeforeAll
    static void startPostgres() {
        boolean dockerAvailable = dockerAvailable();
        if (!dockerAvailable && System.getenv("CI") != null) {
            fail("Docker indisponivel no CI: os testes de integracao nao podem ser pulados");
        }
        assumeTrue(dockerAvailable, "Docker indisponivel: teste de integracao ignorado");

        if (postgres == null) {
            PostgreSQLContainer container = new PostgreSQLContainer("postgres:15");
            container
                    .withDatabaseName("financas")
                    .withUsername(OWNER_USER)
                    .withPassword(OWNER_PASS)
                    // Banco descartavel: sem fsync o teste nao depende da velocidade do disco do Docker.
                    .withCommand("postgres", "-c", "fsync=off", "-c", "synchronous_commit=off", "-c", "full_page_writes=off")
                    .withEnv("DB_APP_USER", APP_ROLE)
                    .withEnv("DB_APP_PASS", APP_PASS)
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("docker/postgres/init/01-roles.sh", 0755),
                            "/docker-entrypoint-initdb.d/01-roles.sh");
            container.start();
            postgres = container;
        }
    }


    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl());
        registry.add("spring.datasource.username", () -> APP_ROLE);
        registry.add("spring.datasource.password", () -> APP_PASS);
        // Timeouts folgados (segundos) para a conexao do dono: o Docker Desktop as vezes demora a responder.
        registry.add("spring.flyway.url", () -> postgres.getJdbcUrl() + "&connectTimeout=60&socketTimeout=120");
        registry.add("spring.flyway.user", () -> OWNER_USER);
        registry.add("spring.flyway.password", () -> OWNER_PASS);
    }


    /** Conexao do dono do schema (superusuario do container): so para montar cenarios que o app nao pode fazer. */
    public static org.springframework.jdbc.datasource.DriverManagerDataSource ownerDataSource() {
        return new org.springframework.jdbc.datasource.DriverManagerDataSource(
                postgres.getJdbcUrl(), OWNER_USER, OWNER_PASS);
    }

    private static boolean dockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
