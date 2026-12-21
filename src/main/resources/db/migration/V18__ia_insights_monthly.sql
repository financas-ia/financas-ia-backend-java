-- Fase 3 / I1 (#72): tb_ia passa a guardar insights mensais (texto longo, mes de referencia e origem).
-- Tabela existente: policies (tb_ia_owner, tb_ia_system) e grants da V2/V5 continuam valendo e nao sao alterados.

-- Insight com texto longo (era varchar(255)); conversao varchar -> text nao perde dados.
ALTER TABLE tb_ia ALTER COLUMN insight TYPE text;

-- Mes de referencia no formato do projeto ("MM/yyyy"); nasce anulavel para preencher as linhas antigas.
ALTER TABLE tb_ia ADD COLUMN month_year varchar(7);

-- Origem do insight: gerado pelo job mensal ou sob demanda.
ALTER TABLE tb_ia ADD COLUMN source varchar(20) NOT NULL DEFAULT 'SCHEDULED';
ALTER TABLE tb_ia ADD CONSTRAINT ck_tb_ia_source CHECK (source IN ('SCHEDULED', 'ON_DEMAND'));

-- Linhas antigas: mes derivado de created_at no fuso de Sao Paulo.
UPDATE tb_ia SET month_year = to_char(created_at AT TIME ZONE 'America/Sao_Paulo', 'MM/YYYY')
 WHERE month_year IS NULL;

-- Antes da unicidade: se houver mais de um insight antigo no mesmo usuario/mes, mantem so o mais recente
-- (created_at, desempate por id); sem isso o indice unico abortaria a migration.
DELETE FROM tb_ia t
 USING (SELECT id,
               row_number() OVER (PARTITION BY user_id, month_year ORDER BY created_at DESC, id DESC) AS rn
          FROM tb_ia) d
 WHERE t.id = d.id AND d.rn > 1;

ALTER TABLE tb_ia ALTER COLUMN month_year SET NOT NULL;

CREATE UNIQUE INDEX uk_tb_ia_user_month ON tb_ia (user_id, month_year);
