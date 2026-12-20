-- Issue #63/#64: idempotencia da sincronizacao Pluggy.
-- Unicidade de item e de conta, controle de sincronizacao e flag de conta ativa.
-- Roda como dono do schema (fora do RLS). Tabelas existentes: RLS, policies e grants permanecem.

DO $$
DECLARE
    dup_items    bigint;
    dup_accounts bigint;
BEGIN
    SELECT count(*) INTO dup_items
      FROM (SELECT pluggy_item_id FROM tb_items GROUP BY pluggy_item_id HAVING count(*) > 1) d;
    SELECT count(*) INTO dup_accounts
      FROM (SELECT item_id, pluggy_account_id FROM account GROUP BY item_id, pluggy_account_id HAVING count(*) > 1) d;
    IF dup_items > 0 OR dup_accounts > 0 THEN
        RAISE EXCEPTION 'V14: % item(ns) e % conta(s) duplicados; consolidar manualmente antes de migrar',
            dup_items, dup_accounts;
    END IF;
END $$;

ALTER TABLE tb_items
    ADD COLUMN last_synced_at  timestamp(6) with time zone,
    ADD COLUMN disconnected_at timestamp(6) with time zone,
    ADD CONSTRAINT uk_tb_items_pluggy_item_id UNIQUE (pluggy_item_id);

ALTER TABLE account
    ADD COLUMN active boolean NOT NULL DEFAULT true,
    ADD CONSTRAINT uk_account_item_pluggy_account UNIQUE (item_id, pluggy_account_id);
