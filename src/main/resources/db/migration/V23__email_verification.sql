-- #158: verificacao de e-mail apos o cadastro. So o hash SHA-256 do token e gravado.
-- Contas que ja existem contam como verificadas: ligar a exigencia nao pode tranca-las para fora.
-- Mesmo modelo de email_change_requests (ADR-010): RLS ligado, o dono ve so as proprias linhas e financas_system tudo.

ALTER TABLE users ADD COLUMN email_verified_at timestamp(6) with time zone;
UPDATE users SET email_verified_at = now();

CREATE TABLE email_verification_tokens (
    id          uuid                        NOT NULL,
    user_id     uuid                        NOT NULL,
    token_hash  varchar(64)                 NOT NULL,
    expires_at  timestamp(6) with time zone NOT NULL,
    created_at  timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_email_verification_tokens PRIMARY KEY (id),
    CONSTRAINT uk_email_verification_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_email_verification_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX ix_email_verification_tokens_user_id ON email_verification_tokens (user_id);

ALTER TABLE email_verification_tokens ENABLE ROW LEVEL SECURITY;

CREATE POLICY email_verification_tokens_owner ON email_verification_tokens TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY email_verification_tokens_system ON email_verification_tokens TO financas_system
    USING (true) WITH CHECK (true);

GRANT SELECT, INSERT, UPDATE, DELETE ON email_verification_tokens TO financas_app, financas_system;

ALTER TABLE auth_attempts DROP CONSTRAINT ck_auth_attempts_scope;
ALTER TABLE auth_attempts ADD CONSTRAINT ck_auth_attempts_scope CHECK (scope IN
    ('LOGIN_EMAIL_IP', 'LOGIN_IP', 'RECOVERY_EMAIL', 'RECOVERY_IP', 'TWO_FACTOR', 'ACCOUNT_PASSWORD', 'ACCOUNT_CODE_REQUEST',
     'VERIFICATION_EMAIL', 'VERIFICATION_IP'));
