# Sinal dos lançamentos de cartão de crédito

**Status:** Implementado
**Issue:** #175
**Viabilidade:** viável com ressalvas

## Objetivo

Fazer com que compras no cartão importadas da Pluggy contem como despesa em todos os totais, sem que pagamento de fatura ou estorno no cartão contem como despesa nem inflem a receita, e corrigir os lançamentos já gravados.

## Contexto atual

Convenção do sistema (ADR-013, item 6): despesa negativa, receita positiva.

Convenção da Pluggy em conta `CREDIT` (https://docs.pluggy.ai/docs/transactions): compra vem positiva (`DEBIT`) e pagamento da fatura vem negativo (`CREDIT`). A página não define explicitamente o sinal do estorno.

- `PluggyTransactionMapper.toEntity` (linha 42) grava o valor sem ajuste e (linha 45) o `type` original. É o único ponto de conversão, chamado só em `WebhookService.saveTransactions` (linha 260).
- `PluggyTransactionStoreImpl.upsert` (linhas 67 e 70) substitui `amount` e `type` pelos valores do payload. Não acumula nem inverte o valor gravado.
- `account.type` e `tb_transactions.type` são gravados sem alteração e são `NOT NULL` (V1). Isso basta para identificar as linhas a corrigir.
- Lançamento `MANUAL` não tem conta e já é gravado com o sinal certo (`TransactionCrudService.apply`, linha 253).

### Consumidores do sinal

| Consumidor | Onde | Efeito da correção |
|---|---|---|
| Despesas: `sumExpensesByUser`, `sumExpensesByUserAndPeriod`, `calculateAVGAndSUM`, `topExpenseCategories`, `sumMonthlyExpensesByCategory` | `TransactionsRepository` | Corrigidas pelo dado; consultas não mudam |
| Receitas: `calculateMedia` (receita prevista) e `sumIncomeByUserAndPeriod` | `TransactionsRepository` linhas 41 e 118 | Precisam excluir créditos de cartão (ver regra 3) |
| Orçamento: jobs diário e mensal | `BudgetService` linhas 114 e 209 | Usa as consultas acima |
| Previsão | `ForecastService` linha 84 | Usa `sumMonthlyExpensesByCategory` |
| Chat e insights | `FinancialContextBuilder` linhas 70, 72 e 119 | Usa as consultas acima |
| Listagem `/transactions` | `TransactionSpec.hasAbsAmount*` e `type` | Filtro não muda; `amount` da resposta passa a negativo nas compras |
| Listagem legada `/transactional` | `TransactionSpec.hasMinAmount` e `hasMaxAmount` | Filtro usa o valor com sinal; compras passam a exigir faixa negativa, como nas contas bancárias |
| Troca de categoria | `TransactionCrudService.typeOf`, linha 260 | Sem mudança: compra já era tratada como `DEBIT` pelo `type` |

## Histórias de usuário

- Como usuário com cartão conectado, quero que minhas compras contem como despesa para confiar no orçamento, na previsão e nos insights.
- Como usuário, não quero que pagar a fatura apareça como receita ou despesa do cartão.

## Escopo

### Entra
- Normalização do sinal na importação de contas `CREDIT`.
- Exclusão dos créditos de cartão das somas de receita.
- Migration para corrigir os lançamentos existentes.
- Testes com payload de conta `CREDIT`.

### Fora
- Débito do pagamento da fatura na conta bancária (ver Riscos).
- Abater estorno do total de despesas ou da categoria.
- Recalcular orçamentos de meses fechados, previsões e textos de insights já gravados.
- Mudanças em contas `BANK`, lançamentos `MANUAL`, DTOs ou front-end.

## Regras de negócio

1. **Importação, conta `CREDIT`** (comparar `account.type`, sem diferenciar maiúsculas):
   - `type = DEBIT`: grava `-abs(amount)`.
   - `type = CREDIT`: grava `+abs(amount)`.
   - `type` nulo: grava o valor da Pluggy com sinal invertido; não inventar `type`.
   - Outro tipo de conta, ou `account.type` nulo: valor sem alteração.
2. O cálculo parte sempre do payload, nunca do valor gravado. Reimportar resulta no mesmo valor.
3. **Receita:** `calculateMedia` e `sumIncomeByUserAndPeriod` ignoram valores positivos de conta `CREDIT`. Sem isso, o pagamento de uma fatura de R$ 1.000 passaria a contar como R$ 1.000 de receita, mantendo o sintoma da issue. Usar `LEFT JOIN` com a conta: lançamento `MANUAL` não tem conta e deve continuar somando.
4. **Correção dos dados:** o sinal é definido pelo `type`, e não multiplicado por -1. A operação pode rodar mais de uma vez, inclusive após reimportação com o código novo.
5. Valores em `BigDecimal`, via `MoneyUtil`.

## Plano de tarefas

### Tarefa 1 — Normalizar na importação
- Arquivos: `pluggy/service/PluggyTransactionMapper.java`; testes `PluggyTransactionMapperTest`, `WebhookServiceTest` e `PluggySyncIdempotencyIT`.
- Critérios de aceite:
  - Dado um payload de conta `CREDIT` com `amount = 100` e `type = DEBIT`, quando importado, então grava `-100.00` e `type = DEBIT`.
  - Dado conta `CREDIT` com `amount = -100` e `type = CREDIT`, quando importado, então grava `100.00`.
  - Dado conta `CREDIT` com `type` nulo e `amount = 100`, quando convertido, então o valor é `-100.00` e o `type` segue nulo.
  - Dado conta `BANK` com `-50` ou `50`, quando importado, então o valor não muda.
  - Dado o mesmo payload de cartão importado duas vezes, então há uma única linha, com `-100.00`.

### Tarefa 2 — Excluir créditos de cartão da receita
- Arquivos: `pluggy/repository/TransactionsRepository.java` (`calculateMedia` e `sumIncomeByUserAndPeriod`); teste `TransactionsRepositoryIT`.
- Critérios de aceite:
  - Dado compra de `-100` e crédito de `+100` no cartão, quando os totais são calculados, então despesa é 100 e receita é 0.
  - Dado crédito de `+200` em conta `BANK` e receita `MANUAL` de `+50`, quando a receita é calculada, então o total é 250.
  - Dado os dados acima, quando `calculateMedia` roda em contexto de sistema, então aplica a mesma regra de receita.

### Tarefa 3 — Corrigir lançamentos existentes
- Arquivos: `db/migration/V26__normalize_credit_card_amount_sign.sql` (renumerar se a V26 for ocupada antes do merge); novo `CreditCardSignMigrationIT`, no modelo de `MoneyPrecisionMigrationIT` (migrar até a V25, inserir os dados e aplicar a V26); uma linha no ADR-013 com a regra do cartão.
- Referência:

```sql
UPDATE tb_transactions t
   SET amount = CASE WHEN t.type = 'DEBIT' THEN -abs(t.amount) ELSE abs(t.amount) END
  FROM account a
 WHERE a.id = t.account_id
   AND upper(a.type) = 'CREDIT'
   AND t.source = 'PLUGGY'
   AND t.type IN ('DEBIT', 'CREDIT')
   AND t.amount <> CASE WHEN t.type = 'DEBIT' THEN -abs(t.amount) ELSE abs(t.amount) END;
```

- Sem mudança de schema, policy ou grant. O Flyway roda como dono das tabelas, fora do RLS (não há `FORCE`).
- Critérios de aceite:
  - Dado compra de cartão gravada como `+100`, quando a V26 roda, então vira `-100`.
  - Dado pagamento de cartão gravado como `-100`, quando a V26 roda, então vira `+100`.
  - Dado linhas já corretas, linhas de conta `BANK` e linhas `MANUAL`, quando a V26 roda, então não mudam.
  - Dado a V26 aplicada, quando o mesmo `UPDATE` é executado de novo, então altera zero linhas.

Entregar as três tarefas na mesma PR: só a correção dos dados, sem a regra de receita, faria os pagamentos virarem receita.

## Riscos e perguntas em aberto

### Bloqueiam
Nenhuma.

### Não bloqueiam

1. **Pagamento da fatura visto pela conta bancária.** Se o usuário conecta banco e cartão, as compras e o débito do pagamento no banco contam como despesa. A duplicidade já existe hoje (pagamento contado no cartão e no banco) e a troca não aumenta o total quando a fatura equivale às compras. Não há dado persistido que identifique esse débito com segurança: a categoria original da Pluggy não é gravada. Recomendação: abrir issue própria.
2. **Pagamento e estorno fora da receita.** O critério da issue só exige que não sejam despesa. Recomendação: tratá-los como neutros (regra 3). O front, se somar receita apenas por `type = CREDIT`, continuará divergindo e precisa do mesmo ajuste.
3. **Estorno não abate a despesa.** A despesa fica maior que o gasto líquido. Recomendação: aceitar agora e tratar em issue própria.
4. **Valores agregados já gravados.** `budget.month_expenses` do mês corrente se corrige no job diário. Meses fechados não são recalculados. `expected_returns`, `month_forecast` e a previsão do mês corrente só mudam no job do mês seguinte, e insights antigos permanecem. Recomendação: não recalcular nesta entrega; se for desejado, issue própria.
5. **Sem validação com dados reais.** A issue vem de análise de código. Antes do deploy, contar em produção as linhas de conta `CREDIT` por `type` e sinal, sem expor dados pessoais. Se houver compras `DEBIT` já negativas, a regra continua correta.
6. **`type` nulo.** A coluna é `NOT NULL`, então um lançamento sem `type` falha ao gravar e reverte a sincronização. Problema anterior a esta issue; não há linhas nulas a migrar. Recomendação: issue própria.
7. **Janela de deploy.** Se a versão antiga importar depois da V26, grava o sinal invertido. A sincronização seguinte corrige os últimos 30 dias; compras mais antigas exigiriam reexecutar o `UPDATE`. Recomendação: não manter as duas versões no ar ao mesmo tempo.
8. **Contrato.** O `amount` das compras de cartão passa a negativo nas respostas, como já ocorre nas contas bancárias. Avisar o front.
