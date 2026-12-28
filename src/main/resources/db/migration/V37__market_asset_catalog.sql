-- Catalogo de ativos da B3 (acoes, FIIs, ETFs e BDRs) e historico diario de precos, copiados da brapi.
-- Sem dado de usuario: a aplicacao le, so o sistema grava. Ativo que sai da lista fica com active = false.

CREATE TABLE market_asset (
    code               varchar(12)                 NOT NULL,
    name               varchar(160)                NOT NULL,
    search_text        varchar(180)                NOT NULL,
    type               varchar(20)                 NOT NULL,
    sector             varchar(80),
    price              numeric(19, 6),
    change_percent     numeric(12, 4),
    active             boolean                     NOT NULL,
    synced_at          timestamp(6) with time zone NOT NULL,
    history_fetched_at timestamp(6) with time zone,
    CONSTRAINT pk_market_asset PRIMARY KEY (code),
    CONSTRAINT ck_market_asset_type CHECK (type IN ('STOCK', 'REAL_ESTATE_FUND', 'ETF', 'BDR')),
    CONSTRAINT ck_market_asset_price CHECK (price IS NULL OR price > 0)
);

GRANT SELECT ON market_asset TO financas_app;
GRANT SELECT, INSERT, UPDATE ON market_asset TO financas_system;
ALTER TABLE market_asset ENABLE ROW LEVEL SECURITY;
CREATE POLICY market_asset_read ON market_asset FOR SELECT TO financas_app USING (true);
CREATE POLICY market_asset_system ON market_asset TO financas_system USING (true) WITH CHECK (true);

-- Cada carga apaga e regrava os pontos do ativo; por isso o sistema tambem tem DELETE.
CREATE TABLE asset_price_history (
    asset_code varchar(12)    NOT NULL,
    trade_date date           NOT NULL,
    close      numeric(19, 6) NOT NULL,
    CONSTRAINT pk_asset_price_history PRIMARY KEY (asset_code, trade_date),
    CONSTRAINT fk_asset_price_history_asset_code FOREIGN KEY (asset_code) REFERENCES market_asset (code),
    CONSTRAINT ck_asset_price_history_close CHECK (close > 0)
);

GRANT SELECT ON asset_price_history TO financas_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON asset_price_history TO financas_system;
ALTER TABLE asset_price_history ENABLE ROW LEVEL SECURITY;
CREATE POLICY asset_price_history_read ON asset_price_history FOR SELECT TO financas_app USING (true);
CREATE POLICY asset_price_history_system ON asset_price_history TO financas_system USING (true) WITH CHECK (true);
