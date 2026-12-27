-- Lancamento que a Pluggy avisou ter removido: fica gravado, mas sai das listagens e dos totais. Nulo = ativo.
-- So coluna: RLS e grants da tabela nao mudam.
ALTER TABLE tb_transactions
    ADD COLUMN removed_at timestamp(6) with time zone;
