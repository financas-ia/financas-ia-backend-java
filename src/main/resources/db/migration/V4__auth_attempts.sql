-- Limitador de tentativas de autenticacao (forca bruta), guardado no PostgreSQL.
-- key_hash e o SHA-256 (hex) do e-mail normalizado e/ou do IP: nunca o valor em claro.
-- Tabela so do sistema (ADR-010): RLS ligado, policy e grants apenas para financas_system.
-- financas_app nao tem grant nem policy; o acesso e por SystemContext (reason "auth:rate-limit").

CREATE TABLE auth_attempts (
    id                uuid                        NOT NULL,
    scope             varchar(32)                 NOT NULL,
    key_hash          varchar(64)                 NOT NULL,
    failures          integer                     NOT NULL,
    window_started_at timestamp(6) with time zone NOT NULL,
    blocked_until     timestamp(6) with time zone,
    updated_at        timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_auth_attempts PRIMARY KEY (id),
    CONSTRAINT uk_auth_attempts_scope_key UNIQUE (scope, key_hash),
    CONSTRAINT ck_auth_attempts_scope CHECK (scope IN
        ('LOGIN_EMAIL_IP', 'LOGIN_IP', 'RECOVERY_EMAIL', 'RECOVERY_IP', 'TWO_FACTOR'))
);

CREATE INDEX idx_auth_attempts_window_started_at ON auth_attempts (window_started_at);

ALTER TABLE auth_attempts ENABLE ROW LEVEL SECURITY;

CREATE POLICY auth_attempts_system ON auth_attempts TO financas_system USING (true) WITH CHECK (true);

GRANT SELECT, INSERT, UPDATE, DELETE ON auth_attempts TO financas_system;
