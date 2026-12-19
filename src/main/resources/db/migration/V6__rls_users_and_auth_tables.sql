-- RLS em users e nas tabelas de autenticacao (ADR-010).
-- users: o dono ve/edita/apaga a propria linha; ADMIN (app.is_admin(), vindo das authorities da Authentication)
-- ve/edita/apaga qualquer usuario. O pre-auth token (ROLE_PRE_AUTH) NAO e ADMIN, mesmo de um usuario ADMIN.
-- Sem policy de INSERT para financas_app (e sem o grant): o cadastro roda em contexto de sistema (auth:signup).
-- refresh_tokens, password_recovery, two_factor_codes: so as linhas do proprio usuario (inclui /auth/verify-2fa,
-- cujo principal e o do pre-auth token); login, refresh e recuperacao de senha usam financas_system.
-- Sem contexto: zero linhas e nenhuma gravacao. Sem FORCE ROW LEVEL SECURITY.

-- Revoga o INSERT provisorio concedido na V2.
REVOKE INSERT ON users FROM financas_app;

ALTER TABLE users             ENABLE ROW LEVEL SECURITY;
ALTER TABLE refresh_tokens    ENABLE ROW LEVEL SECURITY;
ALTER TABLE password_recovery ENABLE ROW LEVEL SECURITY;
ALTER TABLE two_factor_codes  ENABLE ROW LEVEL SECURITY;

-- users
CREATE POLICY users_select ON users FOR SELECT TO financas_app
    USING (id = (SELECT app.current_user_id()) OR (SELECT app.is_admin()));
CREATE POLICY users_update ON users FOR UPDATE TO financas_app
    USING (id = (SELECT app.current_user_id()) OR (SELECT app.is_admin()))
    WITH CHECK (id = (SELECT app.current_user_id()) OR (SELECT app.is_admin()));
CREATE POLICY users_delete ON users FOR DELETE TO financas_app
    USING (id = (SELECT app.current_user_id()) OR (SELECT app.is_admin()));
CREATE POLICY users_system ON users TO financas_system USING (true) WITH CHECK (true);

-- refresh_tokens
CREATE POLICY refresh_tokens_owner ON refresh_tokens TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY refresh_tokens_system ON refresh_tokens TO financas_system USING (true) WITH CHECK (true);

-- password_recovery
CREATE POLICY password_recovery_owner ON password_recovery TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY password_recovery_system ON password_recovery TO financas_system USING (true) WITH CHECK (true);

-- two_factor_codes
CREATE POLICY two_factor_codes_owner ON two_factor_codes TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY two_factor_codes_system ON two_factor_codes TO financas_system USING (true) WITH CHECK (true);
