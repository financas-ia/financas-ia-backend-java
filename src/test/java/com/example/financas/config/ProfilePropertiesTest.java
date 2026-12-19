package com.example.financas.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

// Confere as propriedades-chave de cada profile sem subir o contexto da aplicacao.
class ProfilePropertiesTest {

    private ApplicationContextRunner runner(String... props) {
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.config.import=")
                .withPropertyValues(props);
    }

    @Test
    void base_semProfile_swaggerECorsDesligadosESemSql() {
        runner().run(ctx -> {
            var env = ctx.getEnvironment();
            assertThat(env.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
            assertThat(env.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
            assertThat(env.getProperty("app.cors.allowed-origins")).isEmpty();
            assertThat(env.getProperty("app.frontend-url")).isEmpty();
            assertThat(env.getProperty("pluggy.webhook.url")).isEmpty();
            assertThat(env.getProperty("spring.jpa.show-sql")).isEqualTo("false");
            assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        });
    }

    @Test
    void dev_ativo_ligaSwaggerSqlECorsLocal() {
        runner("spring.profiles.active=dev").run(ctx -> {
            var env = ctx.getEnvironment();
            assertThat(env.getProperty("springdoc.api-docs.enabled")).isEqualTo("true");
            assertThat(env.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("true");
            assertThat(env.getProperty("spring.jpa.show-sql")).isEqualTo("true");
            assertThat(env.getProperty("app.cors.allowed-origins")).isEqualTo("http://localhost:5173");
            assertThat(env.getProperty("app.frontend-url")).isEqualTo("http://localhost:5173");
        });
    }

    @Test
    void prod_ativo_desligaSwaggerEEscondeDetalhesDeErro() {
        runner("spring.profiles.active=prod").run(ctx -> {
            var env = ctx.getEnvironment();
            assertThat(env.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
            assertThat(env.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
            assertThat(env.getProperty("spring.jpa.show-sql")).isEqualTo("false");
            assertThat(env.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("false");
            assertThat(env.getProperty("server.error.include-message")).isEqualTo("never");
            assertThat(env.getProperty("server.error.include-stacktrace")).isEqualTo("never");
        });
    }

    @Test
    void dev_comCorsEFrontendInformados_usaOsValoresDoAmbiente() {
        runner("spring.profiles.active=dev", "CORS_ALLOWED_ORIGINS=https://app.test", "FRONTEND_URL=https://app.test")
                .run(ctx -> {
                    assertThat(ctx.getEnvironment().getProperty("app.cors.allowed-origins")).isEqualTo("https://app.test");
                    assertThat(ctx.getEnvironment().getProperty("app.frontend-url")).isEqualTo("https://app.test");
                });
    }
}
