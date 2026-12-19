-- Funcoes auxiliares do RLS (ADR-010). Nenhuma tabela ganha RLS nesta migration (isso entra na V4/V5).
-- O RlsJpaTransactionManager grava app.current_user_id e app.current_role com set_config(..., true)
-- (local a transacao). Sem contexto os GUCs ficam ausentes ou vazios e as funcoes devolvem NULL/false.

CREATE SCHEMA IF NOT EXISTS app;

-- Usuario da transacao; NULL sem contexto (fail-closed nas policies).
CREATE OR REPLACE FUNCTION app.current_user_id() RETURNS uuid
    LANGUAGE sql STABLE
AS $$ SELECT NULLIF(current_setting('app.current_user_id', true), '')::uuid $$;

-- true somente quando a aplicacao marcou o papel ADMIN (vem das authorities da Authentication).
CREATE OR REPLACE FUNCTION app.is_admin() RETURNS boolean
    LANGUAGE sql STABLE
AS $$ SELECT COALESCE(current_setting('app.current_role', true), '') = 'ADMIN' $$;

REVOKE ALL ON SCHEMA app FROM PUBLIC;
REVOKE ALL ON FUNCTION app.current_user_id() FROM PUBLIC;
REVOKE ALL ON FUNCTION app.is_admin() FROM PUBLIC;

GRANT USAGE ON SCHEMA app TO financas_app, financas_system;
GRANT EXECUTE ON FUNCTION app.current_user_id() TO financas_app, financas_system;
GRANT EXECUTE ON FUNCTION app.is_admin() TO financas_app, financas_system;
