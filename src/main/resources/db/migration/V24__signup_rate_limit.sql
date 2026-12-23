-- #167: escopo do limitador para o cadastro publico.
ALTER TABLE auth_attempts DROP CONSTRAINT ck_auth_attempts_scope;
ALTER TABLE auth_attempts ADD CONSTRAINT ck_auth_attempts_scope CHECK (scope IN
    ('LOGIN_EMAIL_IP', 'LOGIN_IP', 'RECOVERY_EMAIL', 'RECOVERY_IP', 'TWO_FACTOR', 'ACCOUNT_PASSWORD', 'ACCOUNT_CODE_REQUEST',
     'VERIFICATION_EMAIL', 'VERIFICATION_IP', 'SIGNUP_IP'));
