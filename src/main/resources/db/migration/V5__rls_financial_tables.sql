-- RLS nas tabelas financeiras (ADR-010): so o dono acessa, ADMIN nao (nenhuma policy usa app.is_admin()).
-- Dono direto: tb_items.users_id, budget.users_id, tb_ia.user_id. Demais, pela cadeia de FKs:
-- account -> tb_items, tb_transactions -> account -> tb_items, forecast -> budget.
-- Sem FORCE ROW LEVEL SECURITY: o dono do schema (Flyway) continua fora do RLS.
-- financas_app: policy FOR ALL com USING = WITH CHECK. financas_system: acesso total (jobs, lookup do webhook).
-- Sem contexto, app.current_user_id() e NULL e toda policy de app resolve para falso (zero linhas, nenhuma gravacao).
-- Os grants de DML ja foram dados na V2.

ALTER TABLE tb_items        ENABLE ROW LEVEL SECURITY;
ALTER TABLE account         ENABLE ROW LEVEL SECURITY;
ALTER TABLE tb_transactions ENABLE ROW LEVEL SECURITY;
ALTER TABLE budget          ENABLE ROW LEVEL SECURITY;
ALTER TABLE forecast        ENABLE ROW LEVEL SECURITY;
ALTER TABLE tb_ia           ENABLE ROW LEVEL SECURITY;

-- tb_items
CREATE POLICY tb_items_owner ON tb_items TO financas_app
    USING (users_id = (SELECT app.current_user_id()))
    WITH CHECK (users_id = (SELECT app.current_user_id()));
CREATE POLICY tb_items_system ON tb_items TO financas_system USING (true) WITH CHECK (true);

-- account
CREATE POLICY account_owner ON account TO financas_app
    USING (EXISTS (SELECT 1 FROM tb_items i
                   WHERE i.id = account.item_id AND i.users_id = (SELECT app.current_user_id())))
    WITH CHECK (EXISTS (SELECT 1 FROM tb_items i
                        WHERE i.id = account.item_id AND i.users_id = (SELECT app.current_user_id())));
CREATE POLICY account_system ON account TO financas_system USING (true) WITH CHECK (true);

-- tb_transactions
CREATE POLICY tb_transactions_owner ON tb_transactions TO financas_app
    USING (EXISTS (SELECT 1 FROM account a JOIN tb_items i ON i.id = a.item_id
                   WHERE a.id = tb_transactions.account_id AND i.users_id = (SELECT app.current_user_id())))
    WITH CHECK (EXISTS (SELECT 1 FROM account a JOIN tb_items i ON i.id = a.item_id
                        WHERE a.id = tb_transactions.account_id AND i.users_id = (SELECT app.current_user_id())));
CREATE POLICY tb_transactions_system ON tb_transactions TO financas_system USING (true) WITH CHECK (true);

-- budget
CREATE POLICY budget_owner ON budget TO financas_app
    USING (users_id = (SELECT app.current_user_id()))
    WITH CHECK (users_id = (SELECT app.current_user_id()));
CREATE POLICY budget_system ON budget TO financas_system USING (true) WITH CHECK (true);

-- forecast
CREATE POLICY forecast_owner ON forecast TO financas_app
    USING (EXISTS (SELECT 1 FROM budget b
                   WHERE b.id = forecast.budget_id AND b.users_id = (SELECT app.current_user_id())))
    WITH CHECK (EXISTS (SELECT 1 FROM budget b
                        WHERE b.id = forecast.budget_id AND b.users_id = (SELECT app.current_user_id())));
CREATE POLICY forecast_system ON forecast TO financas_system USING (true) WITH CHECK (true);

-- tb_ia
CREATE POLICY tb_ia_owner ON tb_ia TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY tb_ia_system ON tb_ia TO financas_system USING (true) WITH CHECK (true);
