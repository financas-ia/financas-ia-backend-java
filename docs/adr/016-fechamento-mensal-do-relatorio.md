# ADR-016: Fechamento mensal do relatório salvo no banco, com revisão automática

## Status
Aceito

## Contexto
O relatório de gastos e ganhos (`docs/specs/relatorio-de-gastos.md`) é calculado na hora. Por isso o passado muda quando chegam lançamentos atrasados, a Pluggy remove algum ou há recategorização. O usuário precisa de um histórico que não mude sem aviso, mas que ainda receba os ajustes normais das primeiras semanas depois do fim do mês.

## Opções consideradas
- **Só gerar na hora:** sem migration e sempre atual, mas sem histórico estável.
- **Salvar os números no banco:** coberto por RLS e apagado na mesma transação da purga da conta; pode divergir dos lançamentos atuais.
- **Salvar o arquivo em storage:** guarda a planilha exata, mas fica fora do RLS, o armazenamento atual devolve URL pública e a limpeza ocorreria fora da transação.

## Decisão
1. Salvar no PostgreSQL os **números** do mês (totais, orçamento e categorias com o nome da época), em `expense_report` e `expense_report_category`. Lançamentos não são copiados e nenhum arquivo é armazenado.
2. Um job diário, às 05:00 de America/Sao_Paulo, fecha a partir do dia 5 o mês anterior de quem tem lançamentos.
3. O mesmo job **revisa** os fechamentos durante o período de ajuste (`financas.reports.closing.adjustment-days`, padrão 60, contado do fim do mês): se total, orçamento ou categoria mudou, atualiza os valores e grava a data da revisão. Depois do período, os valores salvos só mudam quando o usuário refaz o fechamento; a consulta compara na hora e devolve `outdated = true`.
4. O cálculo é o mesmo do resumo mensal; cada fechamento grava a versão da regra usada.

## Consequências
- O histórico fica estável depois do período de ajuste, sem esconder que os lançamentos mudaram.
- Dentro do período, uma mudança como recategorizar um lançamento altera o fechamento na revisão seguinte.
- A consulta individual recalcula o mês para preencher `outdated`; a listagem não compara.
- Sem trava de job entre instâncias: a unicidade por usuário e mês impede fechamento duplicado.
- Mudança na regra de cálculo aparece como diferença nos fechamentos antigos; `rule_version` permite identificar a origem.
