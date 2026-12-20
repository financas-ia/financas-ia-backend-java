-- Modelo unificado de transacoes (Fase 2, C1 / #70), ADR-013.
-- Numeracao provisoria: V9 e V10 estao reservadas a blocos em andamento; renumerar pela ordem de merge (runbook).
-- 1) category: padrao do sistema (owner_id nulo, legivel por todos) e categorias do usuario (so o dono).
-- 2) pluggy_category_map: nome da categoria Pluggy (minusculo) -> categoria padrao; escrita so por migration.
-- 3) tb_transactions: source, user_id (dono direto), category_id, category_overridden; account_id e
--    pluggy_transactions_id passam a ser anulaveis (lancamento MANUAL). A coluna texto "category" fica nesta
--    migration (nullable) e sera removida em migration posterior, apos o codigo novo (permite rollback da aplicacao).
-- Nenhum dado financeiro e lido por ADMIN: nenhuma policy usa app.is_admin().

-- ---------------------------------------------------------------- category
CREATE TABLE category (
    id         uuid                     NOT NULL,
    owner_id   uuid,
    name       varchar(100)             NOT NULL,
    icon       varchar(50),
    kind       varchar(10)              NOT NULL,
    active     boolean                  NOT NULL DEFAULT true,
    created_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    updated_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    CONSTRAINT pk_category PRIMARY KEY (id),
    CONSTRAINT fk_category_owner_id FOREIGN KEY (owner_id) REFERENCES users (id),
    CONSTRAINT ck_category_kind CHECK (kind IN ('INCOME', 'EXPENSE', 'BOTH')),
    CONSTRAINT ck_category_name_not_blank CHECK (length(btrim(name)) > 0)
);

CREATE INDEX idx_category_owner_id ON category (owner_id);
-- Nome unico por dono, sem diferenciar maiusculas, entre ativas; padrao do sistema tem escopo proprio.
CREATE UNIQUE INDEX uk_category_owner_name_active ON category (owner_id, lower(name)) WHERE owner_id IS NOT NULL AND active;
CREATE UNIQUE INDEX uk_category_default_name ON category (lower(name)) WHERE owner_id IS NULL;

CREATE TABLE pluggy_category_map (
    id              uuid         NOT NULL,
    pluggy_category varchar(150) NOT NULL,
    category_id     uuid         NOT NULL,
    CONSTRAINT pk_pluggy_category_map PRIMARY KEY (id),
    CONSTRAINT uk_pluggy_category_map_name UNIQUE (pluggy_category),
    CONSTRAINT ck_pluggy_category_map_lower CHECK (pluggy_category = lower(btrim(pluggy_category))),
    CONSTRAINT fk_pluggy_category_map_category_id FOREIGN KEY (category_id) REFERENCES category (id)
);

-- ---------------------------------------------------------------- seed (categorias padrao)
INSERT INTO category (id, owner_id, name, icon, kind) VALUES
    ('a0000000-0000-7000-8000-000000000001', NULL, 'Outros',                 'more-horizontal', 'BOTH'),
    ('a0000000-0000-7000-8000-000000000002', NULL, 'Alimentação',            'utensils',        'EXPENSE'),
    ('a0000000-0000-7000-8000-000000000003', NULL, 'Supermercado',           'shopping-cart',   'EXPENSE'),
    ('a0000000-0000-7000-8000-000000000004', NULL, 'Transporte',             'car',             'EXPENSE'),
    ('a0000000-0000-7000-8000-000000000005', NULL, 'Moradia',                'home',            'EXPENSE'),
    ('a0000000-0000-7000-8000-000000000006', NULL, 'Saúde',                  'heart-pulse',     'EXPENSE'),
    ('a0000000-0000-7000-8000-000000000007', NULL, 'Educação',               'graduation-cap',  'EXPENSE'),
    ('a0000000-0000-7000-8000-000000000008', NULL, 'Lazer',                  'ticket',          'EXPENSE'),
    ('a0000000-0000-7000-8000-000000000009', NULL, 'Compras',                'shopping-bag',    'EXPENSE'),
    ('a0000000-0000-7000-8000-00000000000a', NULL, 'Serviços e assinaturas', 'repeat',          'EXPENSE'),
    ('a0000000-0000-7000-8000-00000000000b', NULL, 'Impostos e taxas',       'landmark',        'EXPENSE'),
    ('a0000000-0000-7000-8000-00000000000c', NULL, 'Viagens',                'plane',           'EXPENSE'),
    ('a0000000-0000-7000-8000-00000000000d', NULL, 'Transferências',         'arrow-left-right','BOTH'),
    ('a0000000-0000-7000-8000-00000000000e', NULL, 'Investimentos',          'trending-up',     'BOTH'),
    ('a0000000-0000-7000-8000-00000000000f', NULL, 'Salário',                'banknote',        'INCOME'),
    ('a0000000-0000-7000-8000-000000000010', NULL, 'Outras receitas',        'coins',           'INCOME');

-- Mapa nome Pluggy (minusculo, sem espacos nas pontas) -> categoria padrao. O que nao estiver aqui cai em "Outros".
INSERT INTO pluggy_category_map (id, pluggy_category, category_id)
SELECT gen_random_uuid(), v.name, c.id
FROM (VALUES
    ('others', 'Outros'), ('other', 'Outros'), ('uncategorized', 'Outros'),
    ('eating out', 'Alimentação'), ('food delivery', 'Alimentação'), ('food and drinks', 'Alimentação'),
    ('groceries', 'Supermercado'),
    ('transportation', 'Transporte'), ('taxi and ride-hailing', 'Transporte'), ('public transportation', 'Transporte'),
    ('gas stations', 'Transporte'), ('tolls and in vehicle payment', 'Transporte'), ('automotive', 'Transporte'),
    ('car rental', 'Transporte'),
    ('housing', 'Moradia'), ('rent', 'Moradia'), ('utilities', 'Moradia'), ('electricity', 'Moradia'),
    ('water', 'Moradia'), ('real estate', 'Moradia'),
    ('healthcare', 'Saúde'), ('health', 'Saúde'), ('pharmacy', 'Saúde'), ('dentist', 'Saúde'), ('optometry', 'Saúde'),
    ('hospital clinics and labs', 'Saúde'), ('health insurance', 'Saúde'),
    ('education', 'Educação'), ('school', 'Educação'), ('university', 'Educação'), ('online courses', 'Educação'),
    ('entertainment', 'Lazer'), ('movies and cinema', 'Lazer'), ('gaming', 'Lazer'), ('gambling', 'Lazer'),
    ('leisure', 'Lazer'), ('sports', 'Lazer'),
    ('shopping', 'Compras'), ('online shopping', 'Compras'), ('electronics', 'Compras'), ('clothing', 'Compras'),
    ('pet supplies and vet', 'Compras'), ('kids and toys', 'Compras'), ('bookstore', 'Compras'),
    ('sports goods', 'Compras'), ('office supplies', 'Compras'), ('cosmetics', 'Compras'),
    ('services', 'Serviços e assinaturas'), ('digital services', 'Serviços e assinaturas'),
    ('video streaming', 'Serviços e assinaturas'), ('music streaming', 'Serviços e assinaturas'),
    ('telecommunications', 'Serviços e assinaturas'), ('internet', 'Serviços e assinaturas'),
    ('mobile', 'Serviços e assinaturas'), ('cable tv', 'Serviços e assinaturas'),
    ('subscriptions', 'Serviços e assinaturas'), ('insurance', 'Serviços e assinaturas'),
    ('taxes', 'Impostos e taxas'), ('tax on financial operations', 'Impostos e taxas'),
    ('income taxes', 'Impostos e taxas'), ('property taxes', 'Impostos e taxas'), ('bank fees', 'Impostos e taxas'),
    ('legal obligations', 'Impostos e taxas'), ('late payment and overdraft costs', 'Impostos e taxas'),
    ('interests charged', 'Impostos e taxas'),
    ('travel', 'Viagens'), ('airport and airlines', 'Viagens'), ('accomodation', 'Viagens'),
    ('accommodation', 'Viagens'), ('mileage programs', 'Viagens'), ('bus tickets', 'Viagens'),
    ('transfers', 'Transferências'), ('transfer - pix', 'Transferências'), ('transfer - ted', 'Transferências'),
    ('transfer - doc', 'Transferências'), ('transfer - bank slip', 'Transferências'),
    ('same person transfer', 'Transferências'), ('same person transfer - bank', 'Transferências'),
    ('same person transfer - cash', 'Transferências'),
    ('investments', 'Investimentos'), ('automatic investment', 'Investimentos'), ('fixed income', 'Investimentos'),
    ('variable income', 'Investimentos'), ('margin', 'Investimentos'),
    ('proceeds interests and dividends', 'Investimentos'),
    ('income', 'Salário'), ('salary', 'Salário'), ('retirement', 'Salário'), ('government aid', 'Salário'),
    ('entrepreneurial activities', 'Outras receitas'), ('non-recurring income', 'Outras receitas')
) AS v(name, category_name)
JOIN category c ON c.owner_id IS NULL AND c.name = v.category_name;

-- ---------------------------------------------------------------- tb_transactions
ALTER TABLE tb_transactions
    ADD COLUMN source              varchar(10) NOT NULL DEFAULT 'PLUGGY',
    ADD COLUMN user_id             uuid,
    ADD COLUMN category_id         uuid,
    ADD COLUMN category_overridden boolean     NOT NULL DEFAULT false;

ALTER TABLE tb_transactions
    ALTER COLUMN account_id DROP NOT NULL,
    ALTER COLUMN pluggy_transactions_id DROP NOT NULL,
    ALTER COLUMN category DROP NOT NULL;

-- Backfill (a migration roda como dono do schema, fora do RLS).
UPDATE tb_transactions t
SET user_id = i.users_id
FROM account a
JOIN tb_items i ON i.id = a.item_id
WHERE a.id = t.account_id;

UPDATE tb_transactions t
SET category_id = COALESCE(
    (SELECT m.category_id FROM pluggy_category_map m WHERE m.pluggy_category = lower(btrim(t.category))),
    'a0000000-0000-7000-8000-000000000001');

DO $$
DECLARE
    orphans bigint;
BEGIN
    SELECT count(*) INTO orphans FROM tb_transactions WHERE user_id IS NULL OR category_id IS NULL;
    IF orphans > 0 THEN
        RAISE EXCEPTION 'V11: % transacao(oes) sem dono ou sem categoria apos o backfill; corrigir manualmente', orphans;
    END IF;
END $$;

ALTER TABLE tb_transactions
    ALTER COLUMN user_id SET NOT NULL,
    ALTER COLUMN category_id SET NOT NULL,
    ALTER COLUMN category_id SET DEFAULT 'a0000000-0000-7000-8000-000000000001',
    ADD CONSTRAINT fk_tb_transactions_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    ADD CONSTRAINT fk_tb_transactions_category_id FOREIGN KEY (category_id) REFERENCES category (id),
    ADD CONSTRAINT ck_tb_transactions_source CHECK (source IN ('MANUAL', 'PLUGGY')),
    ADD CONSTRAINT ck_tb_transactions_pluggy_keys CHECK (
        source <> 'PLUGGY' OR (account_id IS NOT NULL AND pluggy_transactions_id IS NOT NULL));

CREATE UNIQUE INDEX uk_tb_transactions_account_pluggy_id
    ON tb_transactions (account_id, pluggy_transactions_id) WHERE source = 'PLUGGY';
CREATE INDEX idx_transaction_user_date ON tb_transactions (user_id, date);
CREATE INDEX idx_transaction_user_category ON tb_transactions (user_id, category_id);
CREATE INDEX idx_transaction_category_id ON tb_transactions (category_id);

-- ---------------------------------------------------------------- RLS
ALTER TABLE category            ENABLE ROW LEVEL SECURITY;
ALTER TABLE pluggy_category_map ENABLE ROW LEVEL SECURITY;

GRANT SELECT, INSERT, UPDATE, DELETE ON category TO financas_app, financas_system;
-- Mapa: leitura para a aplicacao; escrita so por migration.
GRANT SELECT ON pluggy_category_map TO financas_app, financas_system;

-- category: SELECT do padrao (owner_id nulo) ou do dono; escrita so do dono (padrao so muda por migration).
CREATE POLICY category_select_app ON category FOR SELECT TO financas_app
    USING (owner_id IS NULL OR owner_id = (SELECT app.current_user_id()));
CREATE POLICY category_insert_app ON category FOR INSERT TO financas_app
    WITH CHECK (owner_id = (SELECT app.current_user_id()));
CREATE POLICY category_update_app ON category FOR UPDATE TO financas_app
    USING (owner_id = (SELECT app.current_user_id()))
    WITH CHECK (owner_id = (SELECT app.current_user_id()));
CREATE POLICY category_delete_app ON category FOR DELETE TO financas_app
    USING (owner_id = (SELECT app.current_user_id()));
CREATE POLICY category_system ON category TO financas_system USING (true) WITH CHECK (true);

CREATE POLICY pluggy_category_map_select_app ON pluggy_category_map FOR SELECT TO financas_app USING (true);
CREATE POLICY pluggy_category_map_system ON pluggy_category_map FOR SELECT TO financas_system USING (true);

-- tb_transactions: dono direto. A categoria precisa ser visivel ao usuario (padrao ou propria, via RLS de category)
-- e, se houver conta, ela tambem precisa ser do usuario (evita apontar para conta alheia).
DROP POLICY tb_transactions_owner ON tb_transactions;
CREATE POLICY tb_transactions_owner ON tb_transactions TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id())
                AND EXISTS (SELECT 1 FROM category c WHERE c.id = tb_transactions.category_id)
                AND (account_id IS NULL
                     OR EXISTS (SELECT 1 FROM account a JOIN tb_items i ON i.id = a.item_id
                                WHERE a.id = tb_transactions.account_id AND i.users_id = (SELECT app.current_user_id()))));
