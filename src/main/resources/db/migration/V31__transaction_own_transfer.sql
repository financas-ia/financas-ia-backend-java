-- Transferencia entre contas da mesma pessoa: nao e despesa nem receita. Linhas existentes ficam false (contam como
-- hoje) ate a sincronizacao traze-las de novo. So coluna: RLS e grants da tabela nao mudam.
ALTER TABLE tb_transactions
    ADD COLUMN own_transfer boolean NOT NULL DEFAULT false;

-- Nomes usados pela Pluggy que faltavam no mapa da V11 e caiam em "Outros".
INSERT INTO pluggy_category_map (id, pluggy_category, category_id)
SELECT gen_random_uuid(), v.name, c.id
  FROM (VALUES ('same person transfer - pix'), ('same person transfer - ted')) AS v(name)
  JOIN category c ON c.owner_id IS NULL AND c.name = 'Transferências';
