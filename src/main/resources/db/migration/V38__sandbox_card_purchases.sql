-- #212: o conector sandbox da Pluggy envia compra de cartao com valor negativo e type CREDIT, o contrario da convencao
-- dela para contas CREDIT. Pelo type, a compra foi gravada como credito positivo.
-- Coluna nova: RLS e grants de tb_items nao mudam.
ALTER TABLE tb_items
    ADD COLUMN sandbox boolean NOT NULL DEFAULT false;

-- Itens existentes nao guardam o tipo do conector: vale o nome dos conectores de teste ("Pluggy Bank" e variacoes).
-- A carga completa na proxima sincronizacao reclassifica tudo a partir do payload.
UPDATE tb_items
   SET sandbox = true,
       full_sync_required = true
 WHERE institution_name ILIKE 'Pluggy Bank%';

-- No cartao do sandbox todos os lancamentos sao compras; o estorno ja classificado fica como esta.
UPDATE tb_transactions t
   SET amount = -abs(t.amount),
       type = 'DEBIT'
  FROM account a
  JOIN tb_items i ON i.id = a.item_id
 WHERE a.id = t.account_id
   AND i.sandbox
   AND upper(a.type) = 'CREDIT'
   AND t.source = 'PLUGGY'
   AND t.type = 'CREDIT'
   AND t.card_movement IS NULL;
