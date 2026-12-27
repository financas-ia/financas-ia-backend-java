-- #175: corrige o sinal dos lancamentos de cartao ja importados. A Pluggy envia compra positiva e pagamento
-- negativo em conta CREDIT; a convencao do sistema e despesa negativa. O sinal vem do type (nao e uma
-- multiplicacao por -1), entao rodar de novo nao altera nada. So dados: schema, RLS e grants nao mudam.
UPDATE tb_transactions t
   SET amount = CASE WHEN t.type = 'DEBIT' THEN -abs(t.amount) ELSE abs(t.amount) END
  FROM account a
 WHERE a.id = t.account_id
   AND upper(a.type) = 'CREDIT'
   AND t.source = 'PLUGGY'
   AND t.type IN ('DEBIT', 'CREDIT')
   AND t.amount <> CASE WHEN t.type = 'DEBIT' THEN -abs(t.amount) ELSE abs(t.amount) END;
