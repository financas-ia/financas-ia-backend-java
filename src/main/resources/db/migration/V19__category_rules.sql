-- Fase 3, A1 (#74), ADR-007: regras aprendidas de categorizacao (mesma descricao normalizada -> mesma categoria),
-- uma por usuario e descricao. RLS segue ADR-010 (padrao de forecast/tb_ia). Ao apagar uma categoria do usuario,
-- as regras dela somem junto (ON DELETE CASCADE): regra sem categoria nao tem utilidade.

CREATE TABLE category_rule (
    id              uuid                        NOT NULL,
    user_id         uuid                        NOT NULL,
    description_key varchar(200)                NOT NULL,
    category_id     uuid                        NOT NULL,
    hits            integer                     NOT NULL DEFAULT 1,
    created_at      timestamp(6) with time zone NOT NULL,
    updated_at      timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_category_rule PRIMARY KEY (id),
    CONSTRAINT fk_category_rule_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_category_rule_category_id FOREIGN KEY (category_id) REFERENCES category (id) ON DELETE CASCADE,
    CONSTRAINT uk_category_rule_user_description UNIQUE (user_id, description_key)
);

CREATE INDEX idx_category_rule_category_id ON category_rule (category_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON category_rule TO financas_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON category_rule TO financas_system;

ALTER TABLE category_rule ENABLE ROW LEVEL SECURITY;

CREATE POLICY category_rule_owner ON category_rule TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY category_rule_system ON category_rule TO financas_system USING (true) WITH CHECK (true);
