# Relatório de gastos e ganhos

**Status:** Fases 1 e 2 implementadas
**Issue:** não aberta
**Depende de:** #190 (transferência entre contas próprias), a concluir antes da Tarefa 1

## Objetivo

Dar ao usuário um relatório mensal dos próprios gastos e ganhos, que ele possa ver na tela, baixar como planilha e consultar depois como histórico.

Hoje os dados existem, mas não há relatório, planilha nem fechamento mensal guardado. A entrega vai em fases:

| Fase | Entrega | Banco |
|---|---|---|
| 1 | Resumo mensal em JSON e planilha CSV, gerados na hora para qualquer mês com dados | Sem migration |
| 2 | Fechamento mensal salvo, com histórico e aviso quando o mês mudou depois | Migration nova |
| 3 (opcional) | XLSX, PDF ou envio por e-mail, se houver demanda | A definir |

## Contexto atual

### O que existe

Caminhos relativos a `src/main/java/com/example/financas/`.

| Recurso | Calculado na hora | Persistido |
|---|---|---|
| Lançamentos, `GET /transactions` (`pluggy/controller/TransactionsController.java:35`) | Filtros e paginação, até 100 por página | `tb_transactions`, em `pluggy/domain/entity/Transactions.java:22` |
| Soma e média por categoria, `GET /transactional/calculate` (`pluggy/controller/TransactionalController.java:68`, marcado como deprecated) | Tudo, em `pluggy/service/TransactionsService.java:76`. Exige informar as categorias | Nada |
| Orçamento, `/budget` (`pluggy/controller/BudgetController.java:34`, `:46`) | Nada na leitura | `budget`: um total de despesas por usuário e mês, sem categorias (`pluggy/domain/entity/Budget.java:37`). O job diário recalcula só o mês de ontem (`pluggy/service/BudgetService.java:178`) |
| Previsão, `GET /forecast` (`pluggy/controller/ForecastController.java:27`) | Só quando o mês não tem linha gravada (`pluggy/service/forecast/ForecastService.java:113`) | `forecast` (V17). É previsão, não gasto realizado |
| Insight, `/ia/insights` (`ia/controller/InsightController.java:32`, `:44`) | O resumo enviado ao modelo (`ia/service/FinancialContextBuilder.java:67`) | Só o texto, em `tb_ia`, um por usuário e mês (`ia/service/InsightService.java:162`). Os números usados não são guardados |
| `GET /admin/stats` (`admin/service/AdminStatsService.java:30`) | Contagem de usuários | Nada. Não agrega dado financeiro |
| Arquivos (`shared/storage/PhotoStorage.java:9`) | Não se aplica | Só fotos de perfil, usadas por `user/service/SavePhotoService.java:40` |

### O que não existe

- Exportação: o `pom.xml` não tem biblioteca de CSV, XLSX ou PDF e nenhum controller devolve arquivo. `docs/auditoria-escopo.md:110` lista a exportação como diferencial opcional.
- Resumo mensal com todas as categorias em uma chamada.
- Fechamento do mês guardado por categoria.

### Regras já prontas para reaproveitar

- `TransactionsRepository.COUNTS_AS_EXPENSE` (`pluggy/repository/TransactionsRepository.java:29`): o que conta como despesa (ADR-013 e `docs/specs/issues-181-182-183-fatura-estorno-type.md`).
- `sumMonthlyExpensesByCategory` (`:193`), `sumIncomeByUserAndPeriod` (`:139`) e `existsByUserAndPeriod` (`:151`).

## Histórias de usuário

- Como usuário, quero ver quanto gastei no mês e em quais categorias, para entender para onde foi o dinheiro.
- Como usuário, quero ver quanto ganhei no mês e de onde veio, para comparar com o que gastei.
- Como usuário, quero baixar os gastos e ganhos do mês em uma planilha, para filtrar e guardar por conta própria.
- Como usuário, quero consultar os fechamentos anteriores, para comparar meses sem que o passado mude sem aviso.
- Como titular dos dados, quero que os relatórios salvos sejam apagados com a minha conta.

## Escopo

### Entra

- Fase 1: resumo mensal em JSON, com gastos e ganhos por categoria, e exportação CSV dos lançamentos que formam os dois totais.
- Fase 2: fechamento mensal no banco, com revisão automática, listagem do histórico, geração manual de meses passados e aviso de divergência.

### Fora

- XLSX, PDF, envio por e-mail e gráficos (Fase 3, se houver demanda).
- Guardar o arquivo gerado em MinIO ou Supabase.
- Relatório por conta, por período livre ou de vários meses em um arquivo.
- Relatório de investimentos e qualquer acesso de ADMIN a relatório de usuário.
- Exportação completa dos dados pessoais para portabilidade (LGPD).
- Tela no front-end, que fica no repositório próprio.
- Corrigir a dupla contagem de transferências entre contas próprias, tratada na #190.

## Decisão: gerar na hora ou salvar

| Opção | A favor | Contra |
|---|---|---|
| Gerar na hora | Sem migration, sempre atual, vale para meses antigos | O passado muda quando chegam lançamentos, há recategorização ou o cartão é desconectado |
| Fechamento no banco | Histórico estável, coberto por RLS e pela purga na mesma transação | Pode divergir dos lançamentos atuais; exige migration e job |
| Arquivo em storage | Guarda a planilha exata | Fora do RLS; o bucket do Supabase é público e `PhotoStorage` devolve URL pública, sem leitura autenticada; a limpeza ocorre fora da transação |

**Recomendação:** gerar na hora na Fase 1 e salvar o fechamento no banco na Fase 2. O arquivo é sempre gerado no momento do download e nunca é armazenado. Se o dono precisar guardar a planilha exata, isso exige um bucket privado e um serviço próprio, separado do de fotos.

## Regras de negócio

### Acesso

1. O dono é sempre o usuário autenticado. Nenhuma rota aceita `userId`, e ADMIN só vê os próprios dados.
2. Sem token: 401. Mês sem fechamento salvo do próprio usuário, na rota de fechamento: 404.

### Mês e fuso

3. O mês chega como `yyyy-MM`; ausente significa mês atual. O intervalo é `[dia 1 00:00, dia 1 do mês seguinte 00:00)` em `America/Sao_Paulo`, com o bean `Clock`.
4. Mês malformado, anterior a 2000-01 ou futuro: 400.
5. O mês atual sai com `status = PARTIAL`; meses passados, com `CLOSED`. O mês atual inclui lançamentos manuais com data futura dentro do mês.
6. Mês sem lançamentos: 200 com totais `0.00`, lista vazia e `hasData = false`. O CSV sai só com o cabeçalho.

### Cálculo

7. A despesa usa `COUNTS_AS_EXPENSE`, sem uma segunda versão da regra: valores negativos menos estornos do cartão, com pagamento de fatura fora quando há cartão ativo.
8. O total é a soma líquida das categorias, limitada a zero **depois** de somar. A lista traz só categorias com valor líquido positivo.
9. `refundAdjustment` é o total menos a soma das categorias listadas (zero ou negativo). Ele cobre o estorno que caiu em categoria diferente da compra e faz a tela fechar com o total.
10. Receita é a soma dos ganhos por categoria, com a regra de receita `COUNTS_AS_INCOME` (#190), e o saldo é receita menos despesa.
11. Transferência entre contas próprias (`own_transfer`, #190) fica fora da despesa e da receita. Transferências para terceiros e Investimentos continuam no total. O resumo mostra os dois subtotais de despesa à parte (`transfersTotal`, `investmentsTotal`), identificados pelo id das categorias padrão.
12. Contas desconectadas ou inativas entram: o histórico delas é mantido.
13. `category_id` é obrigatório no banco, então não há lançamento sem categoria. O que não foi reconhecido aparece como "Outros". Categoria inativa aparece com o nome atual.
14. Dinheiro em `BigDecimal`, escala 2, via `MoneyUtil`. Percentual sobre a soma das categorias listadas, para nunca passar de 100 quando há estorno em outra categoria, com escala 2 e `HALF_UP`. A soma dos percentuais pode não dar exatamente 100.

### CSV

15. Uma linha por lançamento que compõe a despesa ou a receita. Colunas: Data, Tipo (Gasto ou Ganho), Descrição, Categoria, Conta, Instituição, Origem, Valor. Lançamento manual deixa Conta e Instituição vazias. Número da conta, CPF e ids não saem.
16. Gasto sai negativo e ganho positivo; o estorno de cartão tem Tipo Gasto e valor positivo, porque abate a despesa. A soma da coluna Valor é o saldo do mês, antes do limite de zero da despesa.
17. Formato para Excel em português: UTF-8 com BOM, separador `;`, vírgula decimal sem separador de milhar, data `dd/MM/yyyy` em São Paulo, fim de linha CRLF.
18. **Injeção de fórmula:** toda célula de texto (descrição, categoria, conta, instituição) sai entre aspas, com aspas internas duplicadas. Se o texto começar, mesmo após espaços, por `=`, `+`, `-`, `@`, tabulação, CR ou LF, ou pelas versões de largura total desses sinais, recebe um apóstrofo na frente. A coluna Valor é gerada pelo servidor e não recebe apóstrofo.
19. **Volume:** um mês por arquivo, até 10.000 linhas (`financas.reports.export.max-rows`). Acima disso, 400 com mensagem clara; o arquivo nunca é cortado em silêncio.
20. O conteúdo é montado dentro da transação e devolvido completo. Não usar `StreamingResponseBody`: a escrita ocorre em outra thread, sem o contexto do usuário, e o RLS devolveria zero linhas sem erro.
21. O arquivo se chama `gastos-e-ganhos-yyyy-MM.csv`. Logs registram só o mês e a quantidade de linhas.

### Fechamento salvo (Fase 2)

22. Um fechamento por usuário e mês. Guarda totais, orçamento do mês, categorias de gasto e de ganho com o **nome da época**, data de geração, data da última revisão (nula se nunca mudou) e versão da regra de cálculo. Não copia lançamentos.
23. O job roda todo dia às 05:00. A partir do dia 5, fecha o mês anterior de quem tem lançamentos e ainda não tem fechamento. Rodar todo dia recupera falhas.
24. O usuário pode gerar ou refazer o fechamento de um mês passado a qualquer momento. Refazer substitui os valores e limpa a divergência. Mês atual: 400. Mês sem lançamentos: 409.
25. **Revisão:** o mesmo job compara cada fechamento com o cálculo atual. O período de ajuste vai até 60 dias depois do fim do mês fechado (`financas.reports.closing.adjustment-days`). Dentro dele, o job atualiza sozinho os valores que mudaram e grava a data da revisão. Depois dele, os valores salvos não mudam sozinhos: a consulta individual compara na hora e devolve `outdated = true` com os totais atuais. Para não recalcular todo o histórico todo dia, o job só revisa meses dentro do período de ajuste. Mudança só no nome da categoria não conta como diferença.
26. O CSV sai sempre dos lançamentos atuais. Com `outdated = true`, pode não bater com o fechamento, e a descrição da rota no Swagger avisa isso.

### Exclusão de conta e LGPD

27. Os fechamentos seguem a carência de 30 dias e são apagados na purga por um `UserDataEraser`. O job ignora contas com exclusão pedida, porque `findAllIds` já as filtra.
28. O CSV traz descrições que podem conter nomes de terceiros (Pix). Só o dono baixa, e nada fica no servidor. A cópia baixada passa a ser responsabilidade do usuário.

## Plano de tarefas

### Tarefa 1 — Resumo mensal em JSON (Fase 1)

`GET /reports/expenses?month=yyyy-MM`

- Arquivos/camadas prováveis: pacote novo `report/` com `ExpenseReportController`, `ExpenseReportService` e DTOs. Reaproveita `TransactionsRepository`, `CategoryRepository` e `BudgetRepository`, com uma consulta nova: receita por categoria, usando `COUNTS_AS_INCOME`.
- Critérios de aceite:
  - Dado gastos em duas categorias, quando consulto o mês, então recebo total, receita, saldo, orçamento e categorias da maior para a menor.
  - Dado ganhos em Salário e em Outras receitas, então recebo os ganhos por categoria e a soma é igual à receita.
  - Dado transferência entre contas próprias, então gastos e ganhos não mudam.
  - Dado cartão ativo, compra de 100,00 e pagamento de fatura de 100,00, então a despesa é 100,00.
  - Dado compra de 100,00 em Compras e estorno de 30,00 em Outros, então o total é 70,00, Compras mostra 100,00 e `refundAdjustment` é -30,00.
  - Dado estornos maiores que as compras, então o total é `0.00`.
  - Dado um lançamento em `2026-12-01T02:59:59Z`, então ele entra em 2026-11; em `2026-12-01T03:00:00Z`, entra em 2026-12.
  - Dado gastos em conta desconectada, então eles entram.
  - Dado mês sem lançamentos, então recebo 200 com `hasData = false`.
  - Dado `month=2026-13` ou mês futuro, então recebo 400.
  - Dado lançamentos de outro usuário, então eles nunca entram, inclusive para ADMIN.

### Tarefa 2 — Exportação CSV (Fase 1)

`GET /reports/expenses/export?month=yyyy-MM`

- Arquivos/camadas prováveis: consulta nova em `TransactionsRepository` com `COUNTS_AS_EXPENSE` ou `COUNTS_AS_INCOME`, projeção em DTO, `LEFT JOIN` de conta e item, ordem por data e id e limite de `max-rows + 1`; `CsvWriter` em `shared/csv/`, sem dependência nova; `application.properties`; `Content-Disposition` nos cabeçalhos expostos em `config/security/CorsConfig.java:33`.
- Critérios de aceite:
  - Dado um mês com gastos, quando exporto, então recebo `text/csv` com `Content-Disposition: attachment; filename="gastos-e-ganhos-2026-11.csv"`, BOM e cabeçalho.
  - Dado gastos, estornos e ganhos, então a soma da coluna Valor é igual ao saldo do resumo quando a despesa é positiva.
  - Dado a descrição `=HYPERLINK("http://x")`, então a célula sai como `"'=HYPERLINK(""http://x"")"`.
  - Dado descrições com `;`, aspas ou quebra de linha, então o arquivo mantém o número certo de colunas e registros.
  - Dado um gasto de 10,00, então o valor sai `-10,00`, sem apóstrofo; dado um estorno de 10,00, sai `10,00` com Tipo Gasto.
  - Dado um lançamento manual, então ele aparece com Conta e Instituição vazias.
  - Dado mais linhas que o limite, então recebo 400 e nenhum arquivo parcial.
  - A consulta nova tem teste em H2 e em PostgreSQL, como as demais de despesa.

### Tarefa 3 — Tabelas, entidades e purga do fechamento (Fase 2)

- Arquivos/camadas prováveis: migration `V<N>__expense_report.sql`. A última hoje é a V30; o número definitivo segue a ordem de merge.
  - `expense_report`: `user_id`, `reference_month date` (primeiro dia do mês, para ordenar corretamente), totais `numeric(19,2)`, `month_budget` anulável, `rule_version`, `generated_at`, `revised_at` anulável, timestamps e unicidade em `(user_id, reference_month)`.
  - `expense_report_category`: `report_id`, `user_id`, `category_id`, `category_name`, `kind` (gasto ou ganho) e `total`. Sem FK para `category`, porque uma categoria sem lançamentos pode ser apagada (`category/service/CategoryService.java:95`).
  - RLS, policies de dono e de sistema e grants na mesma migration (ADR-010). A policy da tabela filha também exige que o relatório seja do usuário.
  - `ExpenseReportUserDataEraser`.
- Critérios de aceite:
  - Dado o usuário A, quando consulta ou grava fechamento do usuário B direto no banco como `financas_app`, então o RLS bloqueia (`*IT`).
  - Dado uma conta com carência vencida, quando a purga roda, então os fechamentos somem; rodar de novo não falha.
  - Dado um segundo fechamento do mesmo usuário e mês, então a unicidade do banco recusa.

### Tarefa 4 — Gerar, listar e consultar fechamentos (Fase 2)

`POST /reports/expenses/{month}/closing`, `GET /reports/expenses/closings` (paginado, mês mais recente primeiro) e `GET /reports/expenses/{month}/closing`

- Arquivos/camadas prováveis: `ExpenseReportClosingService`, repositórios, controller e DTOs. O cálculo é o mesmo serviço da Tarefa 1.
- Critérios de aceite:
  - Dado mês passado com lançamentos e sem fechamento, quando gero, então recebo 201; ao refazer, 200 com valores e data de geração atualizados, e a data de revisão volta a nula.
  - Dado o mês atual, então recebo 400; dado mês sem lançamentos, 409.
  - Dado um fechamento salvo e um lançamento editado depois, então a consulta mantém os valores salvos e devolve `outdated = true` e o total atual.
  - Dado uma categoria renomeada, então o fechamento mostra o nome antigo e `outdated` continua `false`.
  - Dado todos os cartões desconectados após o fechamento, então os valores salvos não mudam.
  - Dado mês sem fechamento, ou com fechamento só de outro usuário, então recebo 404.
  - Dado duas gerações simultâneas, então existe um só fechamento e nenhuma resposta 500.

### Tarefa 5 — Job de fechamento e revisão (Fase 2)

- Arquivos/camadas prováveis: `report/job/ExpenseReportJob`, no padrão de `ia/job/InsightJob.java:40`: `SystemContext`, usuários em lotes, uma transação por usuário aberta dentro do bloco, e `JobMetrics`.
- Critérios de aceite:
  - Dado usuário com lançamentos no mês anterior e sem fechamento, quando o job roda, então o fechamento é criado.
  - Dado um fechamento igual ao cálculo atual, então o job não grava nada.
  - Dado um lançamento editado dentro do período de ajuste, então o job atualiza os valores e grava a data da revisão.
  - Dado um lançamento editado depois do período de ajuste, então o job não altera o fechamento e a consulta devolve `outdated = true`.
  - Dado o dia 4, então o mês anterior ainda não é fechado; dado o dia 5, é fechado.
  - Dado um mês que ficou sem lançamentos dentro do período de ajuste, então o fechamento passa a ter totais zerados e não é apagado.
  - Dado erro em um usuário, então os demais são processados e o log traz só o id.
  - Dado usuário sem lançamentos ou com exclusão pedida, então nada é criado.

Atualizar o ADR-013, ou abrir um novo, com a decisão de salvar o fechamento no banco.

## Riscos e perguntas em aberto

### Riscos

- **Transferência não identificada:** depois da #190, ainda conta em dobro a transferência sem documentos em `paymentData` e sem categoria da Pluggy, e a importada antes da correção até uma carga completa.
- **Pagamento de fatura:** a classificação depende da categoria da Pluggy (plano Pro). Sem ela, a fatura e as compras contam em dobro.
- **Pagamento de fatura sem compra importada:** conta como gasto quando não há compra em cartão nos 40 dias anteriores (#196). Com vários cartões e só um conectado, o pagamento dos demais fica fora.
- **Lançamento removido na Pluggy:** sai dos totais quando chega o aviso (#197). Em item desconectado o aviso é ignorado.
- **Diferença para `/budget`:** o orçamento para de ser recalculado no dia 1, às 01:00, e no mês atual só vai até ontem. O relatório pode mostrar outro valor.
- **Primeira conexão:** o job fecha só o mês anterior. Meses mais antigos ficam disponíveis na hora e podem ser fechados manualmente.
- **Várias instâncias:** o projeto não tem trava de job. A unicidade no banco evita duplicidade.

### Decisões do dono do produto (2026-12-27)

1. A planilha é só CSV por enquanto.
2. Ficam salvos os números do mês, no banco; o arquivo não é guardado.
3. O relatório e a planilha trazem também os ganhos.
4. A transferência entre contas próprias é corrigida antes deste plano, na #190.
5. Um job revisa os fechamentos. O prazo de 60 dias é a recomendação adotada para seguir o trabalho e pode ser mudado por configuração.

### Perguntas em aberto

1. **Por quanto tempo guardar os fechamentos?** Recomendo enquanto a conta existir. Não bloqueia.
