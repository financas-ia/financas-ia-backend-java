-- #133: momento do ultimo login, verify-2fa ou refresh, para a contagem de usuarios ativos do painel admin.
-- Sem backfill: o historico comeca no deploy. Sem tabela nova: os GRANTs e as policies RLS de users (V6) valem para a coluna.
ALTER TABLE users ADD COLUMN last_login_at timestamp(6) with time zone;
