-- Fase 3, F1 (#73), ADR-007: forecast por usuario e mes, no total (category_id NULL) e por categoria.
-- A tabela antiga (amarrada a budget) nunca teve escritor; e recriada. RLS segue ADR-010 (padrao de tb_ia).

DROP TABLE forecast;

CREATE TABLE forecast (
    id               uuid                     NOT NULL,
    user_id          uuid                     NOT NULL,
    category_id      uuid,
    month_year       varchar(20)              NOT NULL,
    predicted_amount numeric(38, 2)           NOT NULL,
    method           varchar(40)              NOT NULL,
    history_months   integer                  NOT NULL,
    created_at       timestamp(6) with time zone NOT NULL,
    updated_at       timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_forecast PRIMARY KEY (id),
    CONSTRAINT fk_forecast_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_forecast_category_id FOREIGN KEY (category_id) REFERENCES category (id)
);

CREATE INDEX idx_forecast_user_month ON forecast (user_id, month_year);
CREATE UNIQUE INDEX uk_forecast_user_month_total ON forecast (user_id, month_year) WHERE category_id IS NULL;
CREATE UNIQUE INDEX uk_forecast_user_month_category ON forecast (user_id, month_year, category_id) WHERE category_id IS NOT NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON forecast TO financas_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON forecast TO financas_system;

ALTER TABLE forecast ENABLE ROW LEVEL SECURITY;

CREATE POLICY forecast_owner ON forecast TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY forecast_system ON forecast TO financas_system USING (true) WITH CHECK (true);
