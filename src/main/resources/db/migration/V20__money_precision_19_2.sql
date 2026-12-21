-- Fase 4, M3 (#78): colunas monetarias passam de numeric(38, 2) para numeric(19, 2) (teto de 10^17 em modulo).
-- Sem tabela nova: RLS, policies, grants e indices permanecem como estao (ALTER COLUMN TYPE nao os recria).
-- Nenhuma view ou funcao depende dessas colunas (V3/V5/V6 so definem helpers app.* e policies por usuario).
--
-- ATENCAO (lock): reduzir a precisao de numeric exige reescrita da tabela e ACCESS EXCLUSIVE lock em cada tabela
-- alterada, bloqueando leituras e escritas ate terminar. O tamanho de tb_transactions em producao e desconhecido:
-- aplicar em janela de baixo trafego. Tudo roda na transacao do Flyway: se algo falhar, nada e alterado.

DO $$
DECLARE
    offenders bigint;
BEGIN
    SELECT (SELECT count(*) FROM account WHERE abs(balance) >= 100000000000000000)
         + (SELECT count(*) FROM tb_transactions WHERE abs(amount) >= 100000000000000000)
         + (SELECT count(*) FROM budget WHERE abs(month_budget) >= 100000000000000000
                                           OR abs(month_forecast) >= 100000000000000000
                                           OR abs(month_expenses) >= 100000000000000000
                                           OR abs(expected_returns) >= 100000000000000000)
         + (SELECT count(*) FROM forecast WHERE abs(predicted_amount) >= 100000000000000000)
    INTO offenders;

    IF offenders > 0 THEN
        RAISE EXCEPTION 'V20 abortada: % linha(s) com valor monetario >= 10^17 nao cabem em numeric(19, 2). Corrija os dados e rode de novo.', offenders;
    END IF;
END $$;

ALTER TABLE account ALTER COLUMN balance TYPE numeric(19, 2);
ALTER TABLE tb_transactions ALTER COLUMN amount TYPE numeric(19, 2);
ALTER TABLE budget ALTER COLUMN month_budget TYPE numeric(19, 2);
ALTER TABLE budget ALTER COLUMN month_forecast TYPE numeric(19, 2);
ALTER TABLE budget ALTER COLUMN month_expenses TYPE numeric(19, 2);
ALTER TABLE budget ALTER COLUMN expected_returns TYPE numeric(19, 2);
ALTER TABLE forecast ALTER COLUMN predicted_amount TYPE numeric(19, 2);
