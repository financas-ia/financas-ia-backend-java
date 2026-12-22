-- #134: bloqueio de usuario pelo ADMIN. Independente de deleted_at (exclusao com carencia, revertida no login).
-- Sem tabela nova: os GRANTs de users (V2/V6) sao por tabela e as policies RLS continuam valendo para a coluna.
ALTER TABLE users ADD COLUMN status varchar(20) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE users ADD CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'BLOCKED'));
