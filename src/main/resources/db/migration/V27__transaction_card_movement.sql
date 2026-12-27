-- #181/#182: classificacao do lancamento ligado ao cartao (pagamento de fatura pela conta ou estorno no cartao).
-- Anulavel e sem default: linhas existentes continuam como hoje. So coluna: RLS e grants nao mudam.
ALTER TABLE tb_transactions
    ADD COLUMN card_movement VARCHAR(20)
        CONSTRAINT ck_tb_transactions_card_movement CHECK (card_movement IN ('BILL_PAYMENT', 'REFUND'));
