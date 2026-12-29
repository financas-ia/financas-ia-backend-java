# ADR-013: Modelo unificado de transações e categorias

## Status
Aceito (complementa ADR-006 e ADR-008; migration provisória V11, renumerar pela ordem de merge)

## Contexto
As transações só existiam como importação da Pluggy (conta obrigatória, id Pluggy obrigatório) e a categoria era o texto devolvido pela Pluggy. Não havia lançamento manual nem categorias do usuário, e o RLS de `tb_transactions` dependia de um join conta -> item.

## Decisão
1. `tb_transactions` é única, com `source` (`PLUGGY` ou `MANUAL`). `user_id` é o dono direto (NOT NULL); `account_id` e `pluggy_transactions_id` são nulos em lançamentos manuais (sem "contas manuais" nesta fase). CHECK: `PLUGGY` exige conta e id Pluggy. Unique parcial `(account_id, pluggy_transactions_id) WHERE source = 'PLUGGY'`.
2. Tabela `category`: `owner_id` nulo = padrão do sistema (seed na migration, só muda por migration), preenchido = do usuário. Nome único por dono, sem diferenciar maiúsculas, entre ativas. Categoria em uso é inativada, não apagada.
3. `pluggy_category_map`: nome da categoria Pluggy (minúsculo) -> categoria padrão; `PluggyCategoryResolver` (pacote `category`) resolve e cai em "Outros" quando não há correspondência. A trilha Pluggy chama o resolver; a persistência das importadas passa por `PluggyTransactionStore` (upsert por chave, respeita `category_overridden`).
4. RLS (ADR-010): `tb_transactions` por `user_id = app.current_user_id()`; o WITH CHECK ainda exige categoria visível ao usuário e, se houver conta, conta do próprio usuário. `category`: SELECT do padrão ou do dono, escrita só do dono. O mapa é só leitura para a aplicação. Nenhuma policy usa `app.is_admin()`.
5. Backfill na V11: `user_id` pela cadeia conta -> item; `category_id` pelo mapa a partir do texto antigo, "Outros" como fallback; a migration aborta se sobrar linha sem dono. A coluna texto `category` permanece (anulável) até uma migration posterior, permitindo rollback da aplicação; o contrato legado de `/transactional` continua devolvendo o nome da categoria.
6. Convenção de sinal inalterada: despesa negativa, receita positiva.
7. Cartão (conta `CREDIT`): a importação normaliza o sinal pelo `type` (compra `DEBIT` negativa, pagamento ou estorno `CREDIT` positivo) e os créditos do cartão não entram na receita (#175, V26). Exceção: o conector sandbox da Pluggy envia a compra com valor negativo e `type` `CREDIT`; em item com `tb_items.sandbox` (V38), todo lançamento do cartão é compra (`DEBIT` negativa), salvo `operationType` de estorno, pagamento ou cashback e a categoria `Credit card payment` (#212).
8. `card_movement` (anulável, V27) classifica na importação: `BILL_PAYMENT` (conta diferente de `CREDIT`, valor negativo, categoria Pluggy `Credit card payment`) e `REFUND` (conta `CREDIT`, valor positivo, `operationType = ESTORNO`). A despesa soma os valores negativos menos os `REFUND`; `BILL_PAYMENT` fica fora quando há ao menos uma compra (valor negativo, não removida) em conta `CREDIT` do mesmo usuário, ativa ou não, nos 40 dias até a data do pagamento, inclusive (o ciclo da fatura mais o prazo de vencimento). Sem compra no intervalo, o pagamento conta como despesa, por ser a única informação do gasto. Assim, desconectar o cartão não muda meses passados, e pagamentos anteriores à primeira compra importada continuam contando (#196). O total de cada agrupamento é limitado a zero (#181, #182).
9. `own_transfer` (V31) marca na importação a transferência entre contas da mesma pessoa, que não entra na despesa nem na receita. Decide pelos documentos completos de pagador e recebedor em `paymentData`; se faltar um deles, vale a categoria Pluggy `Same person transfer` (exceto `- Cash`, que pode ser saque). Não se aplica a conta `CREDIT` nem a pagamento de fatura, e os documentos não são gravados (#190).
10. `removed_at` (V34) marca o lançamento `PLUGGY` que a Pluggy informou em `transactions/deleted`, sem apagá-lo. A marca vale só para contas do item do evento, é aplicada como o dono, não sobrescreve a data já gravada e é desfeita se a Pluggy enviar o lançamento de novo. O lançamento marcado sai da listagem, do detalhe (404), da edição, dos totais, do relatório, da exportação e do contexto da IA. A importação (para não duplicar), a purga de conta e a checagem de categoria em uso continuam a vê-lo (#197).
11. `GET /transactions` devolve `countsAs` (`EXPENSE`, `INCOME` ou `NONE`) em cada lançamento, calculado com as mesmas condições dos totais. Quem soma lançamentos fora do backend usa esse campo, e não `type`: pagamento de fatura e transferência própria também são `DEBIT`, e estorno também é `CREDIT`. `EXPENSE` com valor positivo é estorno e abate a despesa.

## Consequências
- Consultas de budget e filtros usam `t.user` (sem join por conta), com índices `(user_id, date)` e `(user_id, category_id)`.
- Duplicata `(conta, id Pluggy)` já existente impede a V11 (unique): resolver à mão antes.
- Duas fontes de verdade de categoria (texto e `category_id`) até a migration de remoção.
