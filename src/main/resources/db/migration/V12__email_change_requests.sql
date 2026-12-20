-- #69: troca de e-mail com verificacao. O pedido pendente guarda o novo e-mail e o hash BCrypt do codigo enviado a ele.
-- Mesmo modelo de two_factor_codes/password_recovery (ADR-010): RLS ligado, o dono ve so as proprias linhas e
-- financas_system acessa tudo. O novo e-mail so vai para users depois da confirmacao do codigo.
-- Tambem inclui no limitador os escopos ACCOUNT_PASSWORD (senha atual errada) e ACCOUNT_CODE_REQUEST
-- (pedidos de codigo por e-mail: enable do 2FA e troca de e-mail, por usuario).

CREATE TABLE email_change_requests (
    id          uuid                        NOT NULL,
    user_id     uuid                        NOT NULL,
    new_email   varchar(255)                NOT NULL,
    code_hash   varchar(255)                NOT NULL,
    valid       boolean                     NOT NULL DEFAULT true,
    expires_at  timestamp(6) with time zone NOT NULL,
    created_at  timestamp(6) with time zone NOT NULL,
    updated_at  timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_email_change_requests PRIMARY KEY (id),
    CONSTRAINT fk_email_change_requests_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX ix_email_change_requests_user_id ON email_change_requests (user_id);

ALTER TABLE email_change_requests ENABLE ROW LEVEL SECURITY;

CREATE POLICY email_change_requests_owner ON email_change_requests TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY email_change_requests_system ON email_change_requests TO financas_system USING (true) WITH CHECK (true);

GRANT SELECT, INSERT, UPDATE, DELETE ON email_change_requests TO financas_app, financas_system;

ALTER TABLE auth_attempts DROP CONSTRAINT ck_auth_attempts_scope;
ALTER TABLE auth_attempts ADD CONSTRAINT ck_auth_attempts_scope CHECK (scope IN
    ('LOGIN_EMAIL_IP', 'LOGIN_IP', 'RECOVERY_EMAIL', 'RECOVERY_IP', 'TWO_FACTOR', 'ACCOUNT_PASSWORD', 'ACCOUNT_CODE_REQUEST'));
