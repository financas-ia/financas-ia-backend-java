-- Papeis e permissoes (ADR-010).
-- Pre-requisito: o papel de login financas_app ja existe (docker/postgres/init/01-roles.sh ou infra em producao).
-- Sem ele, os GRANTs abaixo falham rapido. Esta migration nao carrega senha.
-- Quem executa e o dono do schema (dono do schema, `DB_USER`).

-- Papel de sistema (NOLOGIN, sem BYPASSRLS): usado por SET LOCAL ROLE em contextos explicitos.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'financas_system') THEN
        CREATE ROLE financas_system NOLOGIN NOSUPERUSER NOBYPASSRLS;
    END IF;
END
$$;

-- financas_app so assume financas_system por SET LOCAL ROLE (financas_app e NOINHERIT).
GRANT financas_system TO financas_app;

-- Nada para PUBLIC.
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

GRANT USAGE ON SCHEMA public TO financas_app, financas_system;

-- DML minimo, sem TRUNCATE/REFERENCES/TRIGGER e sem DDL.
-- users: INSERT concedido a financas_app so ate o RLS entrar (o cadastro hoje roda como app);
-- a migration que habilita RLS em users deve revogar esse INSERT (cadastro so pelo sistema).
GRANT SELECT, INSERT, UPDATE, DELETE ON
    users,
    refresh_tokens,
    password_recovery,
    two_factor_codes,
    tb_items,
    account,
    tb_transactions,
    budget,
    forecast,
    tb_ia
TO financas_app;

GRANT SELECT, INSERT, UPDATE, DELETE ON
    users,
    refresh_tokens,
    password_recovery,
    two_factor_codes,
    tb_items,
    account,
    tb_transactions,
    budget,
    forecast,
    tb_ia
TO financas_system;

GRANT USAGE, SELECT ON SEQUENCE two_factor_codes_id_seq TO financas_app, financas_system;

-- flyway_schema_history: sem GRANT para a aplicacao.
-- Sem ALTER DEFAULT PRIVILEGES: tabela nova exige GRANT + ENABLE ROW LEVEL SECURITY + policies na mesma migration.
