-- Fechamento mensal salvo do relatorio de gastos e ganhos (docs/specs/relatorio-de-gastos.md, ADR-016).
-- Guarda os numeros do mes, sem copiar lancamentos. category_id nao tem FK para category: uma categoria sem
-- lancamentos pode ser apagada, e o fechamento mantem o nome da epoca.

CREATE TABLE expense_report (
    id                uuid                        NOT NULL,
    user_id           uuid                        NOT NULL,
    reference_month   date                        NOT NULL,
    total_expenses    numeric(19, 2)              NOT NULL,
    total_income      numeric(19, 2)              NOT NULL,
    transfers_total   numeric(19, 2)              NOT NULL,
    investments_total numeric(19, 2)              NOT NULL,
    month_budget      numeric(19, 2),
    rule_version      integer                     NOT NULL,
    generated_at      timestamp(6) with time zone NOT NULL,
    revised_at        timestamp(6) with time zone,
    created_at        timestamp(6) with time zone NOT NULL,
    updated_at        timestamp(6) with time zone NOT NULL,
    CONSTRAINT pk_expense_report PRIMARY KEY (id),
    CONSTRAINT uk_expense_report_user_month UNIQUE (user_id, reference_month),
    CONSTRAINT fk_expense_report_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_expense_report_first_day CHECK (EXTRACT(DAY FROM reference_month) = 1),
    CONSTRAINT ck_expense_report_totals CHECK (total_expenses >= 0 AND total_income >= 0
        AND transfers_total >= 0 AND investments_total >= 0),
    CONSTRAINT ck_expense_report_rule_version CHECK (rule_version >= 1)
);
-- A FK de user_id e coberta por uk_expense_report_user_month.

CREATE TABLE expense_report_category (
    id            uuid           NOT NULL,
    report_id     uuid           NOT NULL,
    user_id       uuid           NOT NULL,
    category_id   uuid           NOT NULL,
    category_name varchar(100)   NOT NULL,
    kind          varchar(10)    NOT NULL,
    total         numeric(19, 2) NOT NULL,
    CONSTRAINT pk_expense_report_category PRIMARY KEY (id),
    CONSTRAINT uk_expense_report_category UNIQUE (report_id, kind, category_id),
    CONSTRAINT fk_expense_report_category_report_id FOREIGN KEY (report_id) REFERENCES expense_report (id) ON DELETE CASCADE,
    CONSTRAINT fk_expense_report_category_user_id FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ck_expense_report_category_kind CHECK (kind IN ('EXPENSE', 'INCOME')),
    CONSTRAINT ck_expense_report_category_total CHECK (total > 0)
);
-- A FK de report_id e coberta por uk_expense_report_category.
CREATE INDEX idx_expense_report_category_user_id ON expense_report_category (user_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON expense_report, expense_report_category TO financas_app, financas_system;

ALTER TABLE expense_report ENABLE ROW LEVEL SECURITY;
CREATE POLICY expense_report_owner ON expense_report TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id()));
CREATE POLICY expense_report_system ON expense_report TO financas_system USING (true) WITH CHECK (true);

-- A categoria tambem exige que o fechamento referenciado seja do usuario.
ALTER TABLE expense_report_category ENABLE ROW LEVEL SECURITY;
CREATE POLICY expense_report_category_owner ON expense_report_category TO financas_app
    USING (user_id = (SELECT app.current_user_id()))
    WITH CHECK (user_id = (SELECT app.current_user_id())
        AND EXISTS (SELECT 1 FROM expense_report r
                    WHERE r.id = report_id AND r.user_id = (SELECT app.current_user_id())));
CREATE POLICY expense_report_category_system ON expense_report_category TO financas_system USING (true) WITH CHECK (true);
