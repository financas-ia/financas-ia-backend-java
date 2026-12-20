-- Issue #62: month_year das transacoes Pluggy refletia o mes da importacao.
-- Recalcula a partir da data da transacao (timestamptz) no fuso America/Sao_Paulo,
-- mantendo o formato MM/YYYY. Roda como dono do schema (fora do RLS).
UPDATE tb_transactions
   SET month_year = to_char(date AT TIME ZONE 'America/Sao_Paulo', 'MM/YYYY')
 WHERE month_year IS DISTINCT FROM to_char(date AT TIME ZONE 'America/Sao_Paulo', 'MM/YYYY');
