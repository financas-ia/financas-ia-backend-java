-- Ativos que podem ser recomendados, ultima cotacao de cada um e contador de uso da fonte (cota gratuita da brapi).
-- Sem dado de usuario: a aplicacao le, so o sistema grava. A lista e uma amostra para teste, nao uma selecao de bons
-- investimentos. min_profile e o menor perfil que pode receber o ativo. Para tirar um ativo: active = false.

CREATE TABLE investment_asset (
    code        varchar(12)  NOT NULL,
    name        varchar(120) NOT NULL,
    asset_class varchar(30)  NOT NULL,
    min_profile varchar(20)  NOT NULL,
    active      boolean      NOT NULL DEFAULT true,
    CONSTRAINT pk_investment_asset PRIMARY KEY (code)
);

INSERT INTO investment_asset (code, name, asset_class, min_profile) VALUES
    ('ITUB4', 'Itaú Unibanco', 'EQUITIES', 'MODERATE'),
    ('BBAS3', 'Banco do Brasil', 'EQUITIES', 'MODERATE'),
    ('VALE3', 'Vale', 'EQUITIES', 'AGGRESSIVE'),
    ('PETR4', 'Petrobras', 'EQUITIES', 'AGGRESSIVE'),
    ('WEGE3', 'WEG', 'EQUITIES', 'MODERATE'),
    ('ABEV3', 'Ambev', 'EQUITIES', 'MODERATE'),
    ('B3SA3', 'B3', 'EQUITIES', 'AGGRESSIVE'),
    ('EGIE3', 'Engie Brasil', 'EQUITIES', 'MODERATE'),
    ('RADL3', 'RD Saúde', 'EQUITIES', 'AGGRESSIVE'),
    ('SUZB3', 'Suzano', 'EQUITIES', 'AGGRESSIVE'),
    ('HGLG11', 'FII HGLG11 (logística)', 'REAL_ESTATE_FUNDS', 'MODERATE'),
    ('KNRI11', 'FII KNRI11 (lajes e logística)', 'REAL_ESTATE_FUNDS', 'MODERATE'),
    ('XPML11', 'FII XPML11 (shoppings)', 'REAL_ESTATE_FUNDS', 'MODERATE'),
    ('MXRF11', 'FII MXRF11 (recebíveis)', 'REAL_ESTATE_FUNDS', 'MODERATE'),
    ('KNCR11', 'FII KNCR11 (recebíveis)', 'REAL_ESTATE_FUNDS', 'MODERATE'),
    ('VISC11', 'FII VISC11 (shoppings)', 'REAL_ESTATE_FUNDS', 'MODERATE'),
    ('BOVA11', 'ETF BOVA11 (Ibovespa)', 'EQUITIES', 'MODERATE'),
    ('IVVB11', 'ETF IVVB11 (S&P 500)', 'EQUITIES', 'MODERATE'),
    ('SMAL11', 'ETF SMAL11 (small caps)', 'EQUITIES', 'AGGRESSIVE'),
    ('DIVO11', 'ETF DIVO11 (dividendos)', 'EQUITIES', 'MODERATE');

GRANT SELECT ON investment_asset TO financas_app;
GRANT SELECT, INSERT, UPDATE ON investment_asset TO financas_system;
ALTER TABLE investment_asset ENABLE ROW LEVEL SECURITY;
CREATE POLICY investment_asset_read ON investment_asset FOR SELECT TO financas_app USING (true);
CREATE POLICY investment_asset_system ON investment_asset TO financas_system USING (true) WITH CHECK (true);

CREATE TABLE asset_quote (
    asset_code varchar(12)                 NOT NULL,
    price      numeric(19, 6)              NOT NULL,
    quoted_at  date                        NOT NULL,
    source     varchar(60)                 NOT NULL,
    fetched_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_asset_quote PRIMARY KEY (asset_code),
    CONSTRAINT fk_asset_quote_asset_code FOREIGN KEY (asset_code) REFERENCES investment_asset (code),
    CONSTRAINT ck_asset_quote_price CHECK (price > 0)
);

GRANT SELECT ON asset_quote TO financas_app;
GRANT SELECT, INSERT, UPDATE ON asset_quote TO financas_system;
ALTER TABLE asset_quote ENABLE ROW LEVEL SECURITY;
CREATE POLICY asset_quote_read ON asset_quote FOR SELECT TO financas_app USING (true);
CREATE POLICY asset_quote_system ON asset_quote TO financas_system USING (true) WITH CHECK (true);

-- counter: "requests" (period = yyyy-MM) ou "on-demand" (period = yyyy-MM-dd).
CREATE TABLE market_data_usage (
    counter varchar(20) NOT NULL,
    period  varchar(10) NOT NULL,
    used    integer     NOT NULL,
    CONSTRAINT pk_market_data_usage PRIMARY KEY (counter, period)
);

GRANT SELECT, INSERT, UPDATE ON market_data_usage TO financas_system;
ALTER TABLE market_data_usage ENABLE ROW LEVEL SECURITY;
CREATE POLICY market_data_usage_system ON market_data_usage TO financas_system USING (true) WITH CHECK (true);
