-- Organizar "Outros", bloco 1B: regra automatica autorizada pelo usuario (ADR-007, adendo).
-- auto_type nulo = so sugestao (as regras existentes ficam assim); conflict_at preenchido = o usuario divergiu.
-- Sem tabela nova: os grants e as policies atuais de category_rule e tb_transactions cobrem as colunas.

ALTER TABLE category_rule
    ADD COLUMN auto_type   varchar(10),
    ADD COLUMN conflict_at timestamp(6) with time zone,
    ADD CONSTRAINT ck_category_rule_auto_type CHECK (auto_type IN ('DEBIT', 'CREDIT'));

ALTER TABLE tb_transactions
    ADD COLUMN category_by_rule boolean NOT NULL DEFAULT false;
