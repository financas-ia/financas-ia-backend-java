-- B4 (#51): refresh tokens com hash, familia de rotacao e multi-sessao.
-- O JWT em claro deixa de ser gravado (a coluna token, varchar(255), tambem estourava com e-mails longos):
-- guarda-se so o SHA-256 em hexadecimal (64 caracteres). Todas as sessoes atuais caem; os usuarios refazem login.
-- Sem grants novos (V2 cobre as colunas) e sem policy nova (as de V6, por user_id, continuam valendo).

DELETE FROM refresh_tokens;

ALTER TABLE refresh_tokens DROP COLUMN token;
ALTER TABLE refresh_tokens DROP COLUMN valid;

ALTER TABLE refresh_tokens ADD COLUMN token_hash   varchar(64)                 NOT NULL;
ALTER TABLE refresh_tokens ADD COLUMN family_id    uuid                        NOT NULL;
ALTER TABLE refresh_tokens ADD COLUMN expires_at   timestamp(6) with time zone NOT NULL;
ALTER TABLE refresh_tokens ADD COLUMN revoked_at   timestamp(6) with time zone;
ALTER TABLE refresh_tokens ADD COLUMN last_used_at timestamp(6) with time zone;
ALTER TABLE refresh_tokens ADD COLUMN user_agent   varchar(255);

CREATE UNIQUE INDEX ux_refresh_tokens_token_hash ON refresh_tokens (token_hash);
CREATE INDEX ix_refresh_tokens_user_id    ON refresh_tokens (user_id);
CREATE INDEX ix_refresh_tokens_family_id  ON refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_expires_at ON refresh_tokens (expires_at);
