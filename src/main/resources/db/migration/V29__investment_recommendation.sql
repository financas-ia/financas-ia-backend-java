-- Perfil de risco, indicadores do Banco Central e recomendacoes registradas (docs/specs/agente-de-investimentos.md).
-- Dados de usuario: soft delete sempre, com user_id nulo so depois da purga. market_indicator nao tem dado de usuario.

CREATE TABLE investor_profile (
    id                uuid                        NOT NULL,
    user_id           uuid,
    objective         varchar(20),
    horizon           varchar(20),
    loss_reaction     varchar(20),
    experience        varchar(20),
    capacity          varchar(20),
    emergency_reserve boolean,
    profile           varchar(20)                 NOT NULL,
    valid_until       date                        NOT NULL,
    deleted_at        timestamp(6) with time zone,
    created_at        timestamp(6) with time zone NOT NULL,
    updated_at        timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_investor_profile PRIMARY KEY (id),
    CONSTRAINT fk_investor_profile_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_investor_profile_owner CHECK (user_id IS NOT NULL OR deleted_at IS NOT NULL)
);
-- Um perfil vigente por usuario.
CREATE UNIQUE INDEX uk_investor_profile_user_active ON investor_profile (user_id) WHERE deleted_at IS NULL;

GRANT SELECT, INSERT, UPDATE ON investor_profile TO financas_app, financas_system;
ALTER TABLE investor_profile ENABLE ROW LEVEL SECURITY;
CREATE POLICY investor_profile_owner ON investor_profile TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY investor_profile_system ON investor_profile TO financas_system USING (true) WITH CHECK (true);

CREATE TABLE market_indicator (
    code           varchar(30)                 NOT NULL,
    series         integer                     NOT NULL,
    value          numeric(19, 6)              NOT NULL,
    reference_date date                        NOT NULL,
    fetched_at     timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_market_indicator PRIMARY KEY (code)
);

GRANT SELECT ON market_indicator TO financas_app;
GRANT SELECT, INSERT, UPDATE ON market_indicator TO financas_system;
ALTER TABLE market_indicator ENABLE ROW LEVEL SECURITY;
CREATE POLICY market_indicator_read ON market_indicator FOR SELECT TO financas_app USING (true);
CREATE POLICY market_indicator_system ON market_indicator TO financas_system USING (true) WITH CHECK (true);

-- A aplicacao so insere e le: o registro nao e editavel. So o sistema altera (purga).
CREATE TABLE investment_recommendation (
    id                 uuid                        NOT NULL,
    user_id            uuid,
    profile            varchar(20)                 NOT NULL,
    portfolio_total    numeric(19, 2)              NOT NULL,
    balanced           boolean                     NOT NULL,
    assets_status      varchar(30)                 NOT NULL,
    model              varchar(100),
    prompt_version     varchar(30)                 NOT NULL,
    disclaimer_version varchar(30)                 NOT NULL,
    deleted_at         timestamp(6) with time zone,
    created_at         timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_investment_recommendation PRIMARY KEY (id),
    CONSTRAINT fk_investment_recommendation_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_investment_recommendation_owner CHECK (user_id IS NOT NULL OR deleted_at IS NOT NULL)
);
CREATE INDEX idx_investment_recommendation_user ON investment_recommendation (user_id, created_at DESC) WHERE deleted_at IS NULL;

GRANT SELECT, INSERT ON investment_recommendation TO financas_app;
GRANT SELECT, INSERT, UPDATE ON investment_recommendation TO financas_system;
ALTER TABLE investment_recommendation ENABLE ROW LEVEL SECURITY;
CREATE POLICY investment_recommendation_owner ON investment_recommendation TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY investment_recommendation_system ON investment_recommendation TO financas_system USING (true) WITH CHECK (true);

CREATE TABLE investment_recommendation_item (
    id                uuid                        NOT NULL,
    recommendation_id uuid                        NOT NULL,
    user_id           uuid,
    position          integer                     NOT NULL,
    kind              varchar(20)                 NOT NULL,
    code              varchar(30)                 NOT NULL,
    label             varchar(120)                NOT NULL,
    asset_class       varchar(30),
    recommended       boolean                     NOT NULL,
    allocation_status varchar(20),
    current_percent   numeric(7, 2),
    min_percent       numeric(7, 2),
    max_percent       numeric(7, 2),
    amount            numeric(19, 6),
    reference_date    date,
    source            varchar(60),
    rationale         varchar(1000),
    risks             varchar(1000),
    deleted_at        timestamp(6) with time zone,
    created_at        timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_investment_recommendation_item PRIMARY KEY (id),
    CONSTRAINT fk_investment_recommendation_item_recommendation FOREIGN KEY (recommendation_id) REFERENCES investment_recommendation (id),
    CONSTRAINT fk_investment_recommendation_item_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_investment_recommendation_item_owner CHECK (user_id IS NOT NULL OR deleted_at IS NOT NULL)
);
CREATE INDEX idx_investment_recommendation_item_recommendation ON investment_recommendation_item (recommendation_id);
CREATE INDEX idx_investment_recommendation_item_user ON investment_recommendation_item (user_id);

GRANT SELECT, INSERT ON investment_recommendation_item TO financas_app;
GRANT SELECT, INSERT, UPDATE ON investment_recommendation_item TO financas_system;
ALTER TABLE investment_recommendation_item ENABLE ROW LEVEL SECURITY;
CREATE POLICY investment_recommendation_item_owner ON investment_recommendation_item TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id())
        AND EXISTS (SELECT 1 FROM investment_recommendation r
                    WHERE r.id = recommendation_id AND r.user_id = (SELECT app.current_user_id())));
CREATE POLICY investment_recommendation_item_system ON investment_recommendation_item TO financas_system USING (true) WITH CHECK (true);
