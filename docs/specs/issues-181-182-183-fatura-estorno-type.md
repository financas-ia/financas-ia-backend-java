# Pagamento de fatura, estorno e lançamento sem type

**Status:** Implementado
**Issues:** #181, #182, #183

## Objetivo

Fazer com que as despesas somem cada gasto uma única vez, descontem estornos do cartão e que um lançamento incompleto da Pluggy não interrompa a sincronização.

## Contexto atual

- `PluggyTransactionMapper` normaliza o sinal em conta `CREDIT` (#175), mas não lê `operationType` nem guarda a categoria original da Pluggy.
- As consultas de despesa de `TransactionsRepository` somam todo `amount < 0`.
- `tb_transactions.type` e `description` são `NOT NULL`.
- Pluggy: `operationType` em lançamentos de cartão inclui `ESTORNO` e `PAGAMENTO_FATURA`; em conta bancária, o pagamento da fatura vem com a categoria `Credit card payment` (https://docs.pluggy.ai/en/docs/products/transactions.md e https://docs.pluggy.ai/en/docs/products/transaction-categorization.md).

## Regras de negócio

1. Nova coluna anulável `tb_transactions.card_movement`, com `CHECK` em `BILL_PAYMENT` e `REFUND`. Nulo significa sem classificação e mantém o comportamento atual.
2. Classificação na importação:
   - conta diferente de `CREDIT`, valor negativo e categoria `Credit card payment` (sem diferenciar maiúsculas nem espaços nas pontas): `BILL_PAYMENT`;
   - conta `CREDIT`, valor positivo depois da normalização e `operationType = ESTORNO`: `REFUND`;
   - demais casos: nulo.
3. A classificação vem sempre do payload, também na atualização de um lançamento existente. Não depende da categoria escolhida pelo usuário.
4. Despesa do período: soma dos valores negativos, menos os `REFUND`.
   - `BILL_PAYMENT` fica fora quando o usuário tem ao menos uma conta `CREDIT` ativa; sem cartão ativo, conta como despesa.
   - O total nunca é negativo: se os estornos superam as compras do grupo, o resultado é zero. Em `calculateAVGAndSUM`, que devolve valor com sinal, o limite é zero pelo outro lado.
   - `topExpenseCategories` não lista categoria com total zero.
   - Na previsão, o limite vale depois de somar as categorias do mês, porque o estorno pode cair em categoria diferente da compra.
5. Receita não muda: créditos de cartão continuam fora.
6. `type` ausente: derivado do sinal já normalizado (negativo `DEBIT`, positivo ou zero `CREDIT`). `type` presente não muda.
7. `description` ausente ou em branco: "Sem descrição".

## Plano de tarefas

### Tarefa 1 — Lançamento sem type ou descrição (#183)
- `PluggyTransactionMapper` e testes.

### Tarefa 2 — Classificar e gravar (#181, #182)
- Migration `V27__transaction_card_movement.sql`, `Transactions`, `PluggyTransactionMapper`, `PluggyTransactionStoreImpl` e testes. ADR-013 com a regra.

### Tarefa 3 — Consultas de despesa (#181, #182)
- As seis consultas de despesa de `TransactionsRepository`, com testes em H2 e PostgreSQL.

Critérios de aceite: os das issues #181, #182 e #183.

## Fora

- Reclassificar lançamentos antigos. Eles são classificados quando a sincronização os traz de novo.
- Expor `card_movement` nas respostas da API.
- Recalcular orçamentos de meses fechados.

## Riscos

- A categoria da Pluggy exige o plano Pro. Sem ela, o pagamento da fatura continua contando como hoje.
- Com vários cartões e só um conectado, o pagamento dos demais também fica fora. O dado disponível não liga o pagamento a um cartão.
- Desconectar todos os cartões faz pagamentos anteriores voltarem a contar em consultas de períodos passados.
- A numeração V27 depende da ordem de merge.
