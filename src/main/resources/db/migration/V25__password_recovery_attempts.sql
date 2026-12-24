-- Recuperacao de senha por codigo de 6 digitos (#172): limite de tentativas por codigo.
ALTER TABLE password_recovery ADD COLUMN attempts integer NOT NULL DEFAULT 0;

-- Teto de erros por conta e limite por IP em /auth/reset-password.
ALTER TABLE auth_attempts DROP CONSTRAINT ck_auth_attempts_scope;
ALTER TABLE auth_attempts ADD CONSTRAINT ck_auth_attempts_scope CHECK (scope IN
    ('LOGIN_EMAIL_IP', 'LOGIN_IP', 'RECOVERY_EMAIL', 'RECOVERY_IP', 'TWO_FACTOR', 'ACCOUNT_PASSWORD', 'ACCOUNT_CODE_REQUEST',
     'VERIFICATION_EMAIL', 'VERIFICATION_IP', 'SIGNUP_IP', 'PASSWORD_RESET_EMAIL', 'PASSWORD_RESET_IP'));
