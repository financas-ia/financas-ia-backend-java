-- Carteira de investimentos importada da Pluggy (ADR-015, docs/specs/agente-de-investimentos.md).
-- Soft delete sempre: nenhuma linha e apagada. Na purga da conta, a linha fica sem vinculo com a pessoa (user_id, item_id e
-- pluggy_investment_id nulos). item_id usa SET NULL porque a purga apaga os itens e a ordem entre os erasers nao e garantida.

CREATE TABLE investment_position (
    id                   uuid                        NOT NULL,
    user_id              uuid,
    item_id              uuid,
    pluggy_investment_id varchar(64),
    type                 varchar(40)                 NOT NULL,
    subtype              varchar(40),
    code                 varchar(60),
    isin                 varchar(20),
    name                 varchar(255)                NOT NULL,
    issuer               varchar(255),
    balance              numeric(19, 2)              NOT NULL,
    amount_original      numeric(19, 2),
    amount_profit        numeric(19, 2),
    quantity             numeric(28, 8),
    unit_value           numeric(28, 8),
    rate                 numeric(19, 6),
    rate_type            varchar(40),
    fixed_annual_rate    numeric(19, 6),
    due_date             date,
    reference_date       date,
    status               varchar(30),
    synced_at            timestamp(6) with time zone NOT NULL,
    deleted_at           timestamp(6) with time zone,
    created_at           timestamp(6) with time zone NOT NULL,
    updated_at           timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_investment_position PRIMARY KEY (id),
    CONSTRAINT uk_investment_position_pluggy_id UNIQUE (pluggy_investment_id),
    CONSTRAINT fk_investment_position_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_investment_position_item_id FOREIGN KEY (item_id) REFERENCES tb_items (id) ON DELETE SET NULL,
    CONSTRAINT ck_investment_position_owner CHECK (user_id IS NOT NULL OR deleted_at IS NOT NULL)
);

CREATE INDEX idx_investment_position_user_active ON investment_position (user_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_investment_position_item_id ON investment_position (item_id);

GRANT SELECT, INSERT, UPDATE ON investment_position TO financas_app, financas_system;

ALTER TABLE investment_position ENABLE ROW LEVEL SECURITY;

-- O dono tambem precisa ser dono do item referenciado.
CREATE POLICY investment_position_owner ON investment_position TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id())
        AND (item_id IS NULL OR EXISTS (
            SELECT 1 FROM tb_items i WHERE i.id = item_id AND i.users_id = (SELECT app.current_user_id()))));
CREATE POLICY investment_position_system ON investment_position TO financas_system USING (true) WITH CHECK (true);
