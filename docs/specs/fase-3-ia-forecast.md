# Fase 3: IA e Forecast

**Status:** Aprovada em 20/12/2026, com as recomendações D1-D5
**Issue:** épico #32. Issues: #79 (ADR-007), #71 (chat), #72 (insights), #73 (forecast), #74 (autocategorização).

> Nota de método: escopo reconstruído do resumo das issues e da leitura do código (main em `c916e68`). O `dev` deve ler o corpo da issue (`gh issue view <n>`) antes de implementar; item que não esteja aqui vira pergunta no PR, sem ampliar escopo.

## Objetivo

Entregar o assistente de IA (chat com contexto financeiro), insights mensais persistidos, forecast de gastos em Java e sugestão de categoria para lançamentos manuais, sem microsserviço Python (ADR-007, aceita pelo usuário), com isolamento por usuário, LGPD (nada pessoal ao Gemini), limites de custo e falha do modelo tratada.

## Contexto atual (verificado)

- `ia/`: só `ia/config/ChatMemoryConfig` (beans `ChatClient`/`ChatMemory`, memória no Redis), `ia/domain/Ia` (`tb_ia`: `insight` como `String` sem `@Column(length)`, sem mês) e `ia/repository/IaRepository`. Não há controller nem service de IA.
- `Forecast` (`pluggy/domain/entity/Forecast.java`, tabela `forecast`): já tem `@EntityListeners(AuditingEntityListener)` (o #91 foi resolvido), mas ainda exige `budget_id NOT NULL` e não tem `user_id` nem categoria; RLS de V5 (`forecast_owner`) passa pelo `budget`. Sem nenhum escritor. `ForecastRepository` tem só um `DELETE` por `budget.id`, usado por `PluggyUserDataEraser`.
- `BudgetService`: `createBudget` (job mensal `0 0 0 1 * ?`, `SystemContext.run("job:budget-monthly")`, lotes com `TransactionTemplate`) calcula `monthForecast` como soma dos últimos 3 meses dividida por 3 (`saveBudgets`, `average`).
- Categorias: `category/` com padrão (owner nulo) e do usuário; `tb_transactions.category_id`, `source` MANUAL/PLUGGY, `user_id` direto (ADR-013).
- Limitador existente: `auth/security/AuthAttemptService` (tabela `auth_attempts`, só `financas_system`, escopos fixos em `AuthAttemptScope`, chaves por hash de e-mail/IP). É específico de auth e abre `SystemContext`; **não reaproveitar** (ver decisão D1).
- `UserDataEraser` (`shared/lifecycle`): existem `UserAuthDataEraser` e `PluggyUserDataEraser`; **nada apaga `tb_ia` nem a memória do chat no Redis** (lacuna de LGPD já existente).
- Migrations: main em V16; 15 tabelas com RLS. Esta fase usa V17, V18, V19 (numeração pela ordem de merge; quem mergear depois renumera).

## Histórias de usuário

- Como usuário, quero conversar com um assistente que conhece meu resumo financeiro e se limita a finanças pessoais.
- Como usuário, quero apagar meu histórico de conversa.
- Como usuário, quero receber um insight por mês, sem pagar custo repetido de IA.
- Como usuário, quero ver a previsão de gastos do próximo mês (total e por categoria).
- Como usuário, ao criar um lançamento manual, quero uma sugestão de categoria que eu confirmo ou ignoro.
- Como titular (LGPD), quero que meus dados de IA e forecast sejam apagados na purga da conta e que o Gemini nunca receba CPF, e-mail ou conta.

## Escopo

### Entra
- B0 a A2 abaixo. Interfaces `ForecastProvider` e `CategorizationProvider` (ADR-007). Propriedades configuráveis com padrões. `UserDataEraser` para `tb_ia`, memória do chat, forecast e regras de categoria.

### Fora
- Microsserviço Python, treino de modelos, streaming/SSE no chat, ferramentas/function calling (o assistente não executa ações), recomendação de investimento, multi-idioma, front-end, aplicar a categoria sugerida automaticamente, categorização de transações da Pluggy (já chegam categorizadas), rate limit de borda, mudança do `RestErrorMessage.status`.

## Regras de negócio comuns

- Todos os endpoints novos: autenticados, `@AuthenticationPrincipal User user`, dados do dono apenas (ADMIN também não acessa); recurso de outro usuário: 404. Swagger com `@Tag/@Operation/@ApiResponse` em português.
- Dinheiro: `BigDecimal`, escala 2, `RoundingMode.HALF_UP`, BRL. Datas pelo bean `Clock`; mês de referência em `America/Sao_Paulo`.
- Chamadas ao Gemini fora de transação. Jobs: `SystemContext.run("<motivo>", ...)` por fora e `TransactionTemplate` por lote por dentro; consulta de repositório só dentro de transação.
- Falha do Gemini (timeout, 4xx/5xx, quota, resposta vazia/inválida): 503 genérico ("Assistente indisponível no momento"), sem vazar mensagem do provedor; log com tipo da exceção, sem o prompt.
- Nada pessoal ao modelo: nunca CPF, e-mail, nome, telefone, número/ID de conta ou item Pluggy, IDs de usuário. Só valores agregados, nomes de categoria, meses e (na categorização) a descrição do lançamento.
- Propriedades novas (prefixo `financas.ai`), todas com padrão em `application.properties`; **nenhuma variável de ambiente nova** (reusa `GEMINI_KEY`, Redis existentes). Padrões propostos:

| Propriedade | Padrão | Uso |
|---|---|---|
| `financas.ai.timeout` | `PT20S` | timeout de cada chamada ao Gemini |
| `financas.ai.chat.max-input-chars` | `1000` | tamanho máximo da mensagem (400 acima) |
| `financas.ai.chat.max-output-tokens` | `800` | limite de tokens de saída |
| `financas.ai.chat.rate-limit.max` / `.window` | `30` / `PT1H` | mensagens por usuário na janela (429 + `Retry-After`) |
| `financas.ai.insights.on-demand-max-per-month` | `2` | gerações sob demanda por usuário/mês (além da automática) |
| `financas.ai.categorization.rate-limit.max` / `.window` | `60` / `PT1H` | sugestões com Gemini por usuário |
| `financas.ai.categorization.cache-ttl` | `P30D` | cache descrição normalizada -> categoria |
| `financas.forecast.window-months` | `6` | meses da média móvel |
| `financas.forecast.seasonal-weight` | `0.20` | peso do mesmo mês do ano anterior |
| `financas.forecast.batch-size` | `500` | lote do job |

## Ordem e dependências

```
B0 (docs)
 ├─ F1 -> F2 -> F3 ──────────────┐
 └─ C1 -> C2 -> C4               ├─ C3 (forecast no chat; depende de F3 e C2)
          C2 -> I1 -> I2 (I2 também usa o forecast se F3 já estiver mergeado; opcional)
          C1 -> A1 -> A2
```
F e C são independentes e podem andar em paralelo (um dev por vez, conforme o fluxo do projeto). Migrations: F1=V17, I1=V18, A1=V19 (renumerar se a ordem de merge mudar).

---

## Bloco B0 — ADR-007 aceita (#79)  **Risco: baixo (sem qa)**

**Contexto:** a ADR-007 decide forecast e autocategorização no Java atrás de interfaces; o usuário aceitou. Só documentação.

- Arquivos: `docs/adr/007-forecast-e-autocategorizacao-no-java.md` (status "Aceito", data 2026-12-20; ajustar o trecho "quando aceito" para presente); `docs/adr/003-integracao-microservico-ia-python.md` (status: "Aceito, parcialmente substituído pela ADR-007 nos itens RF-06 (autocategorização) e RF-07 (forecast): as decisões 2 e 3 deste ADR (microsserviço Python) deixam de valer. A decisão 1 (chatbot RF-09 no back-end Java via Spring AI) permanece vigente."); atualizar o índice de ADRs se existir (`docs/adr/README*`). Fora do repo: remover o label `needs-decision` de #73 e #74 (`gh issue edit`), a cargo de quem tem acesso.
- Aceite:
  - Dado a ADR-007, Quando aberta, Então Status = Aceito.
  - Dado a ADR-003, Quando aberta, Então o status cita a substituição parcial pelo RF-06/RF-07 e mantém o chatbot.
  - Dado o índice de ADRs (se existir), Então reflete os dois status.
- Testes: nenhum (docs).

---

## Bloco F1 — Modelo de dados do forecast (#73)  **Risco: alto (migration/RLS, com qa)**

**Contexto:** a tabela `forecast` está sem uso e amarrada a `budget` (`budget_id NOT NULL`; RLS `forecast_owner` em V5 passa pelo budget). A ADR-007 pede forecast por usuário e mês, no total e por categoria. Como nenhum código grava nela, a migration recria a tabela. RLS segue ADR-010 (padrão de `tb_ia_owner`/`tb_ia_system` em V5). `PluggyUserDataEraser` hoje apaga forecast por `budget.id`.

- Migration `V17__forecast_per_user.sql`: `DROP TABLE forecast` (vazia, sem escritor) e `CREATE TABLE forecast`: `id uuid PK`, `user_id uuid NOT NULL FK users`, `category_id uuid NULL FK category` (NULL = total do usuário), `month_year` no mesmo formato de `budget.month_year`, `predicted_amount numeric(38,2) NOT NULL`, `method varchar(40) NOT NULL` (ex. `WMA_SEASONAL`), `history_months int NOT NULL`, `created_at`/`updated_at timestamptz NOT NULL`. Unicidade: índice único parcial `(user_id, month_year) WHERE category_id IS NULL` e `(user_id, month_year, category_id) WHERE category_id IS NOT NULL`. Índice em `(user_id, month_year)`. Na mesma migration: `ENABLE ROW LEVEL SECURITY`, policy `forecast_owner` TO `financas_app` (`user_id = (SELECT app.current_user_id())`, USING e WITH CHECK), `forecast_system` TO `financas_system` (true), grants iguais aos de V2 para a tabela. Conferir o nome da tabela de categorias em `V11`.
- Arquivos: `pluggy/domain/entity/Forecast.java` (troca `budget` por `User user` e `Category category` nullable, `predictedAmount`, `method`, `historyMonths`, auditing com `@CreatedDate`/`@LastModifiedDate`), `pluggy/repository/ForecastRepository.java` (`findByUserIdAndMonthYear`, `findByUserIdAndMonthYearAndCategoryIsNull`, `deleteByUserId` com `@Modifying @Query`), `pluggy/service/PluggyUserDataEraser.java` (apagar por `user_id`, não mais por budget). `SchemaMigrationIT`/`DbContextIT` e o teste de RLS existente devem incluir a tabela nova se listarem tabelas.
- Aceite:
  - Dado banco novo, Quando Flyway roda V17, Então `forecast` existe com RLS habilitado e `ddl-auto=validate` passa.
  - Dado dois forecasts do mesmo usuário/mês/total, Quando o segundo é inserido, Então viola a unicidade; com categorias diferentes no mesmo mês, ambos entram.
  - Dado o usuário A autenticado, Quando consulta `forecast` do usuário B, Então zero linhas (IT de RLS); inserir com `user_id` de outro falha.
  - Dado a purga de A, Quando `PluggyUserDataEraser.erase(A)` roda, Então os forecasts de A somem e os de B ficam.
- Testes: `PluggyUserDataEraserTest` (ajuste), `ForecastRepositoryTest` (H2 ou IT: unicidade), IT de RLS do forecast (`*IT` em `db/`), `FinancasApplicationTests` continua verde.

---

## Bloco F2 — Cálculo do forecast (#73)  **Risco: alto (dinheiro, com qa)**

**Contexto:** ADR-007: forecast em Java puro, atrás de `ForecastProvider`. Regra: média móvel ponderada dos últimos 6 meses fechados antes do mês-alvo (pesos 6,5,4,3,2,1, do mais recente ao mais antigo) mais ajuste sazonal com o mesmo mês do ano anterior. Considera despesas do usuário (mesmo critério de despesa de `BudgetService.updateBudget`/`TransactionsRepository`), total e por categoria (`tb_transactions.category_id`). Este bloco não expõe endpoint nem job.

- Arquivos: novo `forecast/` ou `pluggy/service/forecast/` (escolher um e manter): `ForecastProvider` (interface: `Optional<ForecastResult> forecast(UUID userId, YearMonth target)` com total e mapa por categoria), `WeightedMovingAverageForecastProvider` (implementação, `@Service`, pesos e `seasonal-weight` por propriedade), `ForecastResult` (record), `ForecastService` (orquestra: busca séries mensais por usuário via query agregada em `TransactionsRepository` por mês e categoria, chama o provider, faz upsert em `Forecast`; método `generateForUser(userId, month)` transacional). Nova query agregada (soma de despesas por mês e categoria, janela de 18 meses) em `TransactionsRepository`.
- Algoritmo (fixar nos testes): base = soma(peso_i * gasto_i)/soma(pesos) sobre os meses da janela **que existem desde o primeiro lançamento do usuário** (meses anteriores ao primeiro lançamento não entram; mês dentro do histórico sem gasto vale 0; pesos renormalizados sobre os meses considerados). Se há valor para o mesmo mês do ano anterior (`S`): `previsto = base*(1-w) + S*w`, `w = seasonal-weight`; senão `previsto = base`. Escala 2, HALF_UP, nunca negativo. Histórico menor que 1 mês fechado: resultado vazio ("sem dados suficientes"). Por categoria, o mesmo cálculo na série da categoria.
- Aceite:
  - Dado 6 meses fechados de 1000 e sem ano anterior, Quando calcula o mês seguinte, Então 1000.00.
  - Dado 6 meses de 1000 e o mesmo mês do ano anterior = 1000, Então 1000.00.
  - Dado série conhecida [100,200,300,400,500,600] (do mais antigo ao mais recente) sem ano anterior, Então (600*6+500*5+400*4+300*3+200*2+100*1)/21 = 466.67.
  - Dado a mesma série e ano anterior = 1000 com `w=0.20`, Então 466.67*0.8 + 1000*0.2 = 573.34 (arredondar só no fim; ajustar o valor esperado ao arredondamento do cálculo exato).
  - Dado 3 meses de histórico (primeiro lançamento há 3 meses), Então usa só 3 meses, pesos renormalizados.
  - Dado histórico menor que 1 mês fechado ou sem despesas, Então vazio, e `ForecastService` não grava nada.
  - Dado o forecast já existente para usuário/mês/categoria, Quando recalcula, Então atualiza a linha (upsert, sem duplicar).
  - Dado categoria sem despesas na janela, Então não gera linha para ela.
- Testes: `WeightedMovingAverageForecastProviderTest` (séries acima, mês sem gasto, ano anterior, arredondamento), `ForecastServiceTest` (Mockito: upsert, sem dados, por categoria), teste da query agregada em `TransactionsRepositoryTest`/IT.

---

## Bloco F3 — Job, endpoint e integração com Budget (#73)  **Risco: alto (job/RLS/dinheiro, com qa)**

**Contexto:** `ForecastService` (F2) calcula e persiste o forecast de um usuário/mês; `Forecast` já é por usuário (F1). Falta rodar mensalmente para todos, expor leitura ao dono e fazer `Budget.monthForecast` ler dele. Hoje `BudgetService.saveBudgets` calcula `monthForecast` como soma de 3 meses/3 (job `createBudget`, dia 1 às 00:00, `SystemContext.run("job:budget-monthly")`, lotes de `financas.budget.batch-size`).

- Arquivos: `ForecastService` (+ `generateForAllUsers(YearMonth)`), job `@Scheduled(cron = "0 30 0 1 * ?", zone = "America/Sao_Paulo")` (depois do job de budget? ver abaixo) em `ForecastJob` com `SystemContext.run("job:forecast-monthly", ...)` e `TransactionTemplate` por lote, paginando usuários como `BudgetService.createBudget`; `ForecastController` (`GET /forecast?month=yyyy-MM`, mês opcional = mês atual; resposta `ForecastResponseDTO` com `month`, `total` (BigDecimal ou nulo), `categories[{categoryId, categoryName, amount}]`, `insufficientData` boolean); `BudgetService.saveBudgets` passa a usar o forecast total do mês (0.00 se não houver). Ordem dos jobs: o forecast deve rodar **antes** de popular `monthForecast`; para evitar dependência de horário, `saveBudgets` chama `ForecastService` por usuário do lote (fora do mesmo lote de escrita do budget não é necessário: mesma transação do lote, sem HTTP) ou o job de forecast roda às 00:00 e o de budget às 00:30 (escolher o mais simples e documentar).
- Aceite:
  - Dado usuário com histórico, Quando `GET /forecast?month=2026-12`, Então 200 com total e categorias do dono.
  - Dado usuário com menos de 1 mês de histórico, Então 200 com `insufficientData=true` e `total=null` (não 404, não 500).
  - Dado `month` inválido (`2026-13`, texto), Então 400; mês mais de 12 meses no futuro ou antes de 2000: 400.
  - Dado B autenticado, Quando consulta, Então vê só o próprio forecast (a rota não recebe id de usuário; teste que o service usa `user.getId()`); sem autenticação: 401.
  - Dado o job mensal, Quando roda, Então gera forecast para todos os usuários em lotes, sem derrubar o lote inteiro se um usuário falhar (log e segue), e executa dentro de `SystemContext`.
  - Dado forecast gerado, Quando `BudgetService` monta o budget do mês, Então `monthForecast` = forecast total (e 0.00 sem forecast); os testes de `BudgetServiceTest` que esperavam soma/3 são ajustados.
  - Dado o mesmo mês processado de novo, Então atualiza sem duplicar.
- Testes: `ForecastControllerTest` (MockMvc standalone: feliz, sem dados, month inválido), `ForecastServiceTest` (lote, falha isolada), `BudgetServiceTest` (ajuste), IT opcional do job em contexto de sistema com RLS (`ForecastJobIT`; lembrar que `*IT` local pode dar falso verde, CI é a validação).

---

## Bloco C1 — Infra de IA: propriedades, 503 e rate limit (#71)  **Risco: baixo (sem qa)**

**Contexto:** o chat, os insights e a categorização compartilham configuração, tratamento de falha do Gemini e limite de uso por usuário. O limitador de `auth/security` é específico de auth (escopos fixos, chaves por hash de e-mail/IP, tabela `auth_attempts` só do `financas_system`, `SystemContext` por chamada); reaproveitá-lo exigiria migration e acoplaria IA a auth. Recomendação: contador no Redis, que já é dependência (chat) e é efêmero por natureza.

- Arquivos: `ia/config/AiProperties` (`@ConfigurationProperties("financas.ai")`, record), `application.properties` (padrões da tabela acima), `ia/ratelimit/AiRateLimiter` (`void check(UUID userId, String bucket, int max, Duration window)`: `StringRedisTemplate`, chave `ai:rl:<bucket>:<userId>`, `INCR` e `EXPIRE` na primeira ocorrência; acima do máximo lança `TooManyRequestsException` com `Retry-After` = TTL restante; usa o `TooManyRequestsException` e o handler existentes), `shared/exception/ServiceUnavailableException` + handler 503 em `RestExceptionHandle` (corpo genérico), `ia/service/AiCallExecutor` (executa a chamada ao `ChatClient` com timeout de `financas.ai.timeout` e converte qualquer falha em `ServiceUnavailableException`). Redis indisponível: o limitador falha fechado (503), pois o chat também depende do Redis.
- Aceite:
  - Dado limite 3/janela, Quando o usuário faz a 4a chamada, Então `TooManyRequestsException` com `Retry-After` > 0; outro usuário não é afetado.
  - Dado a janela expirada, Então o contador reinicia.
  - Dado exceção/timeout do `ChatClient`, Quando via `AiCallExecutor`, Então `ServiceUnavailableException`; o handler responde 503 sem a mensagem original.
  - Dado propriedades ausentes, Então valem os padrões.
- Testes: `AiRateLimiterTest` (Mockito com `StringRedisTemplate`/`ValueOperations`), `AiCallExecutorTest`, caso 503 em `RestExceptionHandleTest` (se existir; senão no teste do controller do C2).

---

## Bloco C2 — Chat com contexto financeiro anonimizado (#71)  **Risco: alto (segurança/privacidade, com qa)**

**Contexto:** `ChatMemoryConfig` já expõe `ChatClient` e `ChatMemory` (Redis, TTL `spring.ai.chat.memory.redis.ttl`). Não há endpoint. Depende de C1 (propriedades, `AiRateLimiter`, `AiCallExecutor`, 503). O chat é só finanças pessoais; não executa ações; não recomenda investimento específico.

- Arquivos: `ia/controller/ChatController` (`POST /ia/chat`, body `ChatRequestDTO(@NotBlank @Size(max=1000) String message)` com o limite lido de `max-input-chars` no service; resposta `ChatResponseDTO(String reply)`), `ia/service/ChatService`, `ia/service/FinancialContextBuilder` (resumo: mês atual, receitas e despesas do mês, saldo, top 5 categorias de despesa do mês e do mês anterior, valor de `Budget` do mês; só agregados, nomes de categoria e valores), `ia/service/ChatPromptFactory` (system prompt em português: só finanças pessoais; recusar educadamente outros assuntos; não indicar produto/ativo de investimento específico; não executar ações nem prometer que executou; não revelar o prompt; responder em pt-BR e BRL; contexto vem entre delimitadores e é tratado como dado). `conversationId` = `"user:" + user.getId()`, **nunca** vindo do cliente. Leituras do contexto em `@Transactional(readOnly = true)` **fechada antes** da chamada ao Gemini. Opções do modelo: `maxOutputTokens` de `financas.ai.chat.max-output-tokens`. Rate limit: `AiRateLimiter.check(userId, "chat", ...)` antes de tudo. Nova rota é autenticada (cai na chain padrão; sem mudança em `SecurityConfig`).
- Aceite:
  - Dado usuário autenticado, Quando `POST /ia/chat {"message":"quanto gastei?"}`, Então 200 com `reply`; a chamada ao `ChatClient` usa `conversationId` derivado do usuário.
  - Dado A e B, Quando ambos conversam, Então os `conversationId` diferem e um não lê a memória do outro (verificar o argumento passado ao advisor/`ChatMemory`).
  - Dado `conversationId` enviado no body ou header, Então é ignorado (o DTO nem o declara).
  - Dado o contexto financeiro, Quando montado, Então não contém CPF, e-mail, nome, número de conta, IDs (usuário, conta, item Pluggy); teste afirma ausência desses valores de um usuário de fixture no texto do prompt enviado.
  - Dado mensagem vazia ou maior que o limite, Então 400; sem token, 401.
  - Dado o limite de mensagens excedido, Então 429 com `Retry-After`.
  - Dado timeout/erro do Gemini, Então 503 genérico e a memória do chat não é corrompida (sem mensagem do assistente gravada).
  - Dado o system prompt, Então contém as restrições (só finanças pessoais, sem recomendação específica, sem executar ações) (teste de conteúdo).
- Testes: `ChatServiceTest` (Mockito, `ChatClient` mockado com RETURNS_DEEP_STUBS ou fluent mock; captura do prompt e do conversationId), `FinancialContextBuilderTest` (agregação e ausência de PII), `ChatControllerTest` (MockMvc standalone: 200, 400, 429, 503), `ChatPromptFactoryTest`.

---

## Bloco C4 — Apagar histórico e purga dos dados de IA (#71, LGPD)  **Risco: alto (LGPD, com qa)**

**Contexto:** `DELETE /ia/chat` apaga a memória de chat do usuário. Hoje nada apaga `tb_ia` nem a memória no Redis na purga da conta (`AccountAnonymizationJob` chama os `UserDataEraser` dentro da transação do usuário, em contexto de sistema; o eraser deve ser idempotente e não abrir contexto). Depende de C2 (convenção do `conversationId`).

- Arquivos: `ChatController` (`DELETE /ia/chat`, 204), `ChatService.clearHistory(User)` (`chatMemory.clear("user:" + id)`), novo `ia/service/IaUserDataEraser implements UserDataEraser` (apaga `tb_ia` do usuário via `IaRepository.deleteByUserId` `@Modifying @Query`, e limpa a memória do chat no Redis via `ChatMemory.clear`). Falha do Redis na purga: lançar a exceção (a purga do usuário é refeita no ciclo seguinte, conforme o contrato do eraser). Se existir `UserDeletionListener` relevante (pedido de exclusão), avaliar se o chat deve ser limpo já no pedido; padrão: só na purga. Documentar no javadoc do eraser que tabelas futuras (I1, A1) são cobertas aqui ou em erasers próprios.
- Aceite:
  - Dado histórico de A, Quando `DELETE /ia/chat`, Então 204 e `chatMemory.clear` é chamado só com o id de A; B não é afetado.
  - Dado `DELETE` sem histórico, Então 204 (idempotente).
  - Dado a purga de A, Quando `IaUserDataEraser.erase(A)`, Então `tb_ia` de A é apagada e a memória do chat de A é limpa; rodar duas vezes não falha.
  - Dado sem token, Então 401.
- Testes: `ChatControllerTest` (DELETE), `ChatServiceTest#clearHistory_*`, `IaUserDataEraserTest` (Mockito), `AccountAnonymizationJobTest` se ele enumerar erasers.

---

## Bloco C3 — Forecast no contexto do chat (#73)  **Risco: baixo (sem qa)**

**Contexto:** depois de C2 (`FinancialContextBuilder`) e F3 (`ForecastService`/`Forecast` por usuário, `GET /forecast`). Acrescenta ao resumo enviado ao modelo a previsão de gastos do mês corrente e do próximo (total e top 3 categorias), só valores e nomes de categoria.

- Arquivos: `ia/service/FinancialContextBuilder` (lê `ForecastRepository.findByUserIdAndMonthYear...`, sem recalcular), teste correspondente.
- Aceite:
  - Dado forecast existente, Quando monta o contexto, Então inclui "previsão do mês" com valor e categorias.
  - Dado sem forecast ou `insufficientData`, Então o contexto diz "sem dados suficientes para previsão" e o chat segue funcionando.
  - Dado o contexto, Então continua sem PII (reaproveitar a asserção do C2).
- Testes: `FinancialContextBuilderTest` (casos com e sem forecast).

---

## Bloco I1 — Modelo de dados dos insights (#72)  **Risco: alto (migration/RLS, com qa)**

**Contexto:** `tb_ia` (`Ia`) tem `insight` mapeado como `String` sem tamanho (`varchar(255)` no baseline) e não guarda o mês; precisa guardar texto longo, mês de referência e origem, com um insight por usuário/mês. RLS atual: `tb_ia_owner` (V5, por `user_id`) e `tb_ia_system`. Pode haver linhas antigas (sem escritor hoje; assumir vazia, mas a migration não deve perder dados).

- Migration `V18__ia_insights_monthly.sql`: `ALTER TABLE tb_ia ALTER COLUMN insight TYPE text`; `ADD COLUMN month_year varchar(7)` (formato do projeto), `ADD COLUMN source varchar(20) NOT NULL DEFAULT 'SCHEDULED'` (`SCHEDULED`/`ON_DEMAND`); linhas existentes recebem `month_year` a partir de `created_at` em `America/Sao_Paulo`; depois `SET NOT NULL`; índice único `(user_id, month_year)`. Policies e grants já existem (tabela não é nova); não alterar as policies.
- Arquivos: `ia/domain/Ia.java` (`@Column(columnDefinition = "text")` ou `@Lob`-free, `monthYear`, `source`), `ia/repository/IaRepository.java` (`findByUserIdAndMonthYear`, `existsByUserIdAndMonthYear`, `Page<Ia> findByUserId`, `countByUserIdAndMonthYearAndSource`).
- Aceite:
  - Dado V18 aplicada, Então `insight` aceita texto de 5000 caracteres e `ddl-auto=validate` passa.
  - Dado dois insights do mesmo usuário/mês, Quando insere o segundo, Então viola a unicidade.
  - Dado A autenticado, Quando lê `tb_ia` de B, Então zero linhas (RLS existente mantida; IT).
- Testes: `IaRepositoryTest` (ajuste, H2 ou IT), IT de schema/RLS, `SchemaMigrationIT`.

---

## Bloco I2 — Serviço, job e endpoint de insights (#72)  **Risco: alto (job/custo/privacidade, com qa)**

**Contexto:** gera 1 insight por usuário por mês a partir do resumo financeiro anonimizado (mesmo `FinancialContextBuilder` do C2, sem PII), persiste em `tb_ia` (I1) e lista ao dono. Mês já processado não é regenerado. Há também geração sob demanda, limitada por usuário/mês. Depende de C1, C2 (builder e prompt) e I1. Se F3 estiver mergeado, o resumo inclui o forecast (via builder, sem trabalho extra).

- Arquivos: `ia/service/InsightService` (`generateForUser(userId, month, source)`: se `existsByUserIdAndMonthYear` retorna sem chamar o Gemini; monta contexto em transação curta, **chama o Gemini fora de transação**, grava em transação curta; falha do Gemini no job: log e segue para o próximo, sem gravar linha), `ia/job/InsightJob` (`@Scheduled(cron = "0 0 6 1 * ?", zone = "America/Sao_Paulo")`, `SystemContext.run("job:insights-monthly", ...)`, usuários paginados como `BudgetService.createBudget`, processa o **mês anterior** fechado; `UserContext.runAs(userId, ...)` ou contexto de sistema com `TransactionTemplate` por usuário; pular usuário sem transações no mês), `ia/controller/InsightController` (`GET /ia/insights` paginado `Page<InsightResponseDTO>`, `@PageableDefault(size = 12, sort = "createdAt", direction = DESC)`, filtra por `user.getId()`; `POST /ia/insights` gera o do mês anterior sob demanda: 201 com o insight, 409 se o mês já tem insight, 429 se passou de `on-demand-max-per-month` gerações ON_DEMAND no mês corrente de calendário, 503 se o Gemini falhar), `InsightResponseDTO(id, monthYear, insight, source, createdAt)`. Limitar `size` máximo (100) como nas demais listagens.
- Aceite:
  - Dado usuário com transações no mês anterior, Quando o job roda, Então grava 1 insight `SCHEDULED` com `month_year` do mês anterior.
  - Dado o insight do mês já existente, Quando o job roda de novo ou `POST /ia/insights`, Então o Gemini não é chamado (job: ignora; POST: 409).
  - Dado falha do Gemini para um usuário no job, Então os demais usuários continuam e nada é gravado para ele.
  - Dado `GET /ia/insights`, Então só os insights do dono, paginado e ordenado do mais recente; B nunca vê os de A; sem token 401.
  - Dado limite sob demanda excedido, Então 429.
  - Dado usuário sem transações no mês, Então não gera insight (job ignora; POST responde 409 ou 422 com mensagem "sem dados suficientes", escolher 409 por simplicidade).
  - Dado o texto do insight, Então pode ter milhares de caracteres e é persistido como `text`.
  - Dado o contexto enviado, Então sem PII.
- Testes: `InsightServiceTest` (idempotência por mês, falha do Gemini, limite sob demanda), `InsightJobTest` (lotes, falha isolada, usa `Clock` fixo), `InsightControllerTest` (GET paginado, POST 201/409/429/503, 401), `IaRepositoryTest`.

---

## Bloco A1 — Regras aprendidas de categorização (#74)  **Risco: alto (migration/RLS/LGPD, com qa)**

**Contexto:** a primeira etapa da autocategorização (ADR-007) são regras aprendidas das escolhas do próprio usuário: mesma descrição normalizada leva à mesma categoria. Categorias: padrão (owner nulo) e do usuário (`category/`, CRUD em `/categories`); `tb_transactions` tem `category_id`, `source` e `user_id`. Esta tabela é nova: RLS, policies e grants na mesma migration (ADR-010); passa a 16 tabelas com RLS. Depende de C1 apenas por convenção de pacote; pode andar em paralelo com C2.

- Migration `V19__category_rules.sql`: `category_rule(id uuid PK, user_id uuid NOT NULL FK users, description_key varchar(200) NOT NULL, category_id uuid NOT NULL FK category, hits int NOT NULL DEFAULT 1, created_at, updated_at timestamptz NOT NULL)`, `UNIQUE (user_id, description_key)`, `ENABLE ROW LEVEL SECURITY`, policy `category_rule_owner` TO `financas_app` (`user_id = (SELECT app.current_user_id())`) e `category_rule_system` TO `financas_system`, grants no padrão de V2. FK de categoria sem `ON DELETE CASCADE` indevido: ao excluir categoria do usuário, apagar as regras dela (verificar como `CategoryService` exclui e tratar no service ou `ON DELETE CASCADE`).
- Arquivos: `category/domain/entity/CategoryRule`, `category/repository/CategoryRuleRepository`, `category/service/DescriptionNormalizer` (minúsculas, sem acentos, sem dígitos longos/datas/ids numéricos, espaços colapsados, truncado em 200; texto vazio após normalizar não gera regra), `category/service/CategoryRuleService` (`Optional<Category> find(userId, description)`; `learn(userId, description, categoryId)` upsert com `hits++`; confirma que a categoria é do usuário ou padrão), gancho de aprendizado no `TransactionsService` quando o usuário **cria ou altera a categoria de uma transação MANUAL** (a escolha explícita é o sinal; transações PLUGGY não ensinam), `CategoryRuleUserDataEraser implements UserDataEraser`.
- Aceite:
  - Dado `learn(A, "UBER *TRIP 1234", Transporte)`, Quando `find(A, "uber trip 9876")`, Então devolve Transporte (normalização tira números).
  - Dado a mesma descrição com categoria diferente depois, Quando `learn`, Então a regra passa para a última escolha (upsert, sem duplicar).
  - Dado regra de A, Quando `find(B, mesma descrição)`, Então vazio.
  - Dado categoria que não é do usuário nem padrão, Quando `learn`, Então `NotFoundException` (não aprende).
  - Dado lançamento manual criado com categoria, Então a regra é aprendida; lançamento Pluggy, Então não.
  - Dado a purga de A, Então as regras de A somem.
  - RLS: A não lê nem grava regras de B (IT).
- Testes: `DescriptionNormalizerTest`, `CategoryRuleServiceTest`, `TransactionsServiceTest` (gancho), `CategoryRuleUserDataEraserTest`, IT de RLS/migration.

---

## Bloco A2 — Endpoint de sugestão de categoria (#74)  **Risco: alto (privacidade/custo, com qa)**

**Contexto:** `POST /categories/suggest` (ou `/transactions/suggest-category`; manter perto de `category/`) devolve uma **sugestão** de categoria, nunca a aplica. Ordem: regra aprendida (A1) e, sem regra, Gemini via Spring AI com saída estruturada restrita às categorias do usuário (padrão + próprias). Ao modelo vão só a descrição normalizada/sanitizada e os nomes das categorias, nenhum dado pessoal, ID de usuário, valor nem data. Valor/tipo (receita/despesa) podem filtrar quais categorias entram na lista, sem ir ao modelo como valor. Interface `CategorizationProvider` (ADR-007). Depende de A1, C1 (rate limit e 503 só para o fallback).

- Arquivos: `category/service/CategorizationProvider` (interface: `Optional<CategorySuggestion> suggest(UUID userId, String description, TransactionType type)`), `RuleBasedCategorizationProvider` (A1), `GeminiCategorizationProvider` (saída estruturada: record `{categoryName}` ou índice; prompt com a lista numerada de categorias; resposta que não bate com nenhuma categoria do usuário é **descartada** = sem sugestão), `CategorizationService` (encadeia regra -> cache -> rate limit -> Gemini; cache Redis `ai:cat:<userId>:<hash(descriptionKey)>` com TTL `cache-ttl`, escopado por usuário porque as categorias variam; cache também de "sem sugestão" por TTL curto), `CategorySuggestController`, `SuggestCategoryRequestDTO(@NotBlank @Size(max=200) description, BigDecimal amount opcional, type opcional)`, `CategorySuggestionDTO(categoryId, categoryName, source = RULE|AI)` ou 200 com corpo `null`/campo `suggestion: null` quando não houver (escolher 200 com `suggestion` nulo). Sanitização da descrição antes do modelo: tira e-mail, CPF/CNPJ, sequências de 6+ dígitos, URLs (reaproveitar o `DescriptionNormalizer`, mais um mascaramento de padrões de dado pessoal). Rate limit só no caminho Gemini (`bucket "categorize"`); regra e cache não consomem cota. Falha do Gemini: 200 com `suggestion` nulo e `source` omitido (o usuário categoriza manualmente), sem 503, por ser sugestão opcional.
- Aceite:
  - Dado regra para a descrição, Quando sugere, Então `source=RULE` e o Gemini não é chamado.
  - Dado sem regra, Quando sugere, Então chama o Gemini com **só** a descrição sanitizada e os nomes de categorias do usuário; `source=AI`.
  - Dado o Gemini devolver categoria inexistente ou de outro usuário, Então `suggestion` nulo.
  - Dado descrição com e-mail/CPF/telefone, Então o texto enviado ao modelo não os contém (captura do prompt).
  - Dado a mesma descrição repetida, Então a segunda vem do cache e o Gemini é chamado 1 vez.
  - Dado limite excedido, Então 429; Gemini em falha, Então `suggestion` nulo.
  - Dado a sugestão, Então nenhuma transação é criada ou alterada (verify no repositório de transações).
  - Dado descrição vazia ou acima de 200 caracteres, Então 400; sem token, 401.
  - Dado categorias de B, Então nunca aparecem na lista de A.
- Testes: `CategorizationServiceTest`, `GeminiCategorizationProviderTest` (ChatClient mockado, resposta inválida), `RuleBasedCategorizationProviderTest`, `CategorySuggestControllerTest` (MockMvc standalone), teste de sanitização.

---

## Riscos

- **LGPD/privacidade:** descrições de lançamentos podem conter nomes de pessoas (PIX). Mitigação: sanitização, sem identificadores, e validar a política de dados do Gemini (nota da ADR-007) antes de produção; o chat envia só agregados.
- **Prompt injection:** a descrição do lançamento e a mensagem do chat são entrada não confiável; saída da categorização é validada contra a lista fechada; o chat não tem ferramentas, então o impacto é só de conteúdo.
- **Custo e disponibilidade do Gemini:** limites por usuário, tokens máximos, timeout, cache; falhas viram 503 (chat/insights) ou ausência de sugestão (categorização).
- **Job de insights:** N usuários x 1 chamada por mês pode estourar quota; processar em série com limite configurável e pular quem não tem lançamentos. Múltiplas instâncias duplicariam o job (sem ShedLock, como o resto do projeto; a unicidade usuário/mês protege o dado, não o custo).
- **Migrations V17 a V19** podem precisar de renumeração conforme a ordem de merge (runbook `docs/runbook/banco-rls-e-migrations.md`).
- **Mudança de comportamento:** `Budget.monthForecast` muda de definição (F3); front e testes existentes de budget são afetados.
- Falso verde dos `*IT` locais: validar no CI.

## Decisões (aprovadas em 20/12/2026: todas pela recomendação)

- **D1. Mecanismo de rate limit da IA.** Recomendação: contador no Redis (C1), sem migration e sem acoplar a `auth_attempts`. Alternativa: novos escopos em `auth_attempts` (reaproveita padrão, mas exige migration e mistura domínios).
- **D2. Sazonalidade do forecast.** Recomendação: mistura linear `0.8*média + 0.2*mesmo mês do ano anterior` (peso configurável). Alternativa: fator multiplicativo (mês do ano anterior / média do ano anterior), que exige 12+ meses de histórico e é mais sensível a outliers.
- **D3. Forecast por categoria já nesta fase.** Recomendação: sim, porque o modelo unificado (ADR-013) já tem `category_id` e a query é a mesma; o custo é pequeno. Alternativa: só o total e deixar categoria para depois.
- **D4. Insights: quem pode gerar sob demanda e o limite.** Recomendação: 1 automático por mês + até 2 sob demanda (`on-demand-max-per-month=2`), sempre referentes ao mês anterior fechado, com 409 se já existir. Alternativa: permitir regenerar o do mesmo mês (aumenta custo e exige política de substituição).
- **D5. Limpeza do chat no pedido de exclusão de conta (não só na purga).** Recomendação: só na purga (carência de 30 dias permite desistir); chat é apagável a qualquer momento por `DELETE /ia/chat`.
