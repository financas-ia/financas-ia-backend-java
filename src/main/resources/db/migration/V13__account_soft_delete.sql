-- #67: exclusao de conta com carencia (soft delete + anonimizacao, LGPD).
-- deleted_at: pedido de exclusao; purge_after: fim da carencia (ate la o login reativa a conta);
-- anonymized_at: PII ja anonimizada (irreversivel). Estado coerente garantido por CHECK.
-- A unicidade de e-mail e CPF passa a valer so entre usuarios nao excluidos (indices unicos parciais).
-- cpf fica anulavel so para conta anonimizada. Nao ha tabela nova: as policies RLS de users (V6) continuam valendo.
-- Nao ha pre-condicao de dados: as colunas sao novas e as unicidades ficam mais frouxas.

ALTER TABLE users
    ADD COLUMN deleted_at    timestamp(6) with time zone,
    ADD COLUMN purge_after   timestamp(6) with time zone,
    ADD COLUMN anonymized_at timestamp(6) with time zone;

ALTER TABLE users ADD CONSTRAINT ck_users_deletion_state CHECK (
    (deleted_at IS NULL AND purge_after IS NULL AND anonymized_at IS NULL)
    OR (deleted_at IS NOT NULL AND purge_after IS NOT NULL));

ALTER TABLE users DROP CONSTRAINT uk_users_email;
ALTER TABLE users DROP CONSTRAINT uk_users_cpf;
CREATE UNIQUE INDEX uk_users_email_active ON users (email) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uk_users_cpf_active ON users (cpf) WHERE deleted_at IS NULL;

ALTER TABLE users ALTER COLUMN cpf DROP NOT NULL;
ALTER TABLE users DROP CONSTRAINT ck_users_cpf_digits;
ALTER TABLE users ADD CONSTRAINT ck_users_cpf_digits CHECK (cpf IS NULL OR cpf ~ '^[0-9]{11}$');
ALTER TABLE users ADD CONSTRAINT ck_users_cpf_required CHECK (cpf IS NOT NULL OR anonymized_at IS NOT NULL);

-- Reativacao no login (busca por e-mail entre excluidos) e varredura do job de anonimizacao.
CREATE INDEX ix_users_deleted_email ON users (email) WHERE deleted_at IS NOT NULL;
CREATE INDEX ix_users_purge_pending ON users (purge_after) WHERE deleted_at IS NOT NULL AND anonymized_at IS NULL;
