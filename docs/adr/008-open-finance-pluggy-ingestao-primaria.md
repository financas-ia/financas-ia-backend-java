# ADR-008: Adoção de Open Finance (Pluggy) como estratégia primária de ingestão de contas e transações

## Status
> Complementado pelo [ADR-013](013-modelo-unificado-de-transacoes-e-categorias.md): `Category` nativa e lançamento manual passaram a existir no modelo unificado de transações; a coluna texto `category` foi removida (migration V16).

Aceito (retroativo — a implementação já existe no back-end no momento do registro deste ADR, 16/12/2026)

## Contexto
O escopo original (PDF `Sistema WEB para Gestão de Finanças Pessoais.pdf`, RF-06) e o roadmap do Marco 1 já aprovado (ver `docs/auditoria-escopo.md`, User Stories US-01 a US-04) assumiam que o núcleo de transações seria um CRUD manual: o usuário cadastra categorias próprias e registra cada lançamento (receita/despesa) manualmente através de um formulário.

Uma inspeção direta do pacote `com.example.financas.pluggy` no back-end (`financas-ia-backend-java`), realizada nesta revisão, mostrou que essa hipótese não corresponde ao que foi construído. O time já implementou uma integração completa com a Pluggy (provedor de Open Finance) como caminho de entrada de dados financeiros, e não como um complemento futuro:

- **Entidades:** `Item` (vínculo da conexão Open Finance ao usuário: `pluggyItemId`, `status`, `institutionName`, `institutionImageUrl`), `AccountEntity` (`pluggyAcountId`, `type`, `subtype`, `number`, `balance`, `currencyCode`, `name`, vinculada a um `Item`) e `Transactions` (`pluggyTransactionsId`, `description`, `amount`, `date`, `monthYear`, `category` como `String` livre, `type`, vinculada a uma `AccountEntity`).
- **Controllers e endpoints reais:**
  - `PluggyController` (`/pluggy`): `GET /pluggy/connect-token` (gera o Connect Token da Pluggy via `PluggyClient`), `POST /pluggy/save-item` (recebe `SaveItemDTO` e dispara `PluggyService.startAccount`, que salva `Item`, contas e transações) e `POST /pluggy/webhook` (recebe `WebhookEventPayload` da Pluggy, validado por segredo via `MessageDigest.isEqual`, tratando os eventos `ITEM_UPDATED` e `ITEM_ERROR`).
  - `AccountController` (`/account`): `GET /account/{id}` (contas do usuário, restrito ao dono ou admin) e `GET /account` (todas as contas, paginado, `@PreAuthorize("hasRole('ADMIN')")`).
  - `TransactionalController` (`/transactional`): `GET /transactional` (listagem paginada com filtros via `TransactionsFilterDTO` e `TransactionSpec` — usuário, conta, categoria, descrição, id da transação na Pluggy, valor mínimo/máximo, intervalo de datas, tipo), `GET /transactional/{id}` (detalhe) e `GET /transactional/calculate` (soma e média por categoria em um intervalo, via `TransactionsService.calculateAvgAndSUM`).
  - `BudgetController` (`/budget`): `POST /budget` (define o teto de orçamento mensal do usuário sobre um registro de `Budget` já existente), `GET /budget` (listagem paginada com filtros via `BudgetSpec`) e `GET /budget/{id}`.
- **Services:** `PluggyService` (orquestra criação de conta via `startAccount` e atualização via webhook via `update`), `WebhookService` (persistência de `Item`/`AccountEntity`/`Transactions` a partir da resposta da API da Pluggy), `TransactionsService` (listagem/filtro/cálculo, sempre validando o escopo do usuário via `AuthService.validateUserAndDefineUserId`) e `BudgetService` (cálculo de orçamento previsto com jobs agendados — ver ADR futuro sobre forecasting, se necessário).
- **Camada de filtros:** `TransactionSpec` e `BudgetSpec` já implementam filtros dinâmicos via `Specification` do Spring Data JPA, cobrindo os critérios que as User Stories US-03 do Marco 1 atual previam construir do zero.

Ou seja: a ingestão de dados financeiros do PredictIA já não depende de o usuário digitar lançamentos — ela depende de o usuário conectar uma conta bancária via Pluggy, e o back-end sincroniza contas e transações automaticamente (inclusive via webhook, para atualizações contínuas), com a categoria vindo pronta do provedor.

## Decisão
Formaliza-se que a integração com Open Finance via Pluggy é o caminho **primário** de ingestão de contas e transações do PredictIA, e não um complemento a um CRUD manual:

1. A criação de uma conta financeira no sistema acontece pelo fluxo `connect-token` → Pluggy Connect Widget (front-end) → `save-item` → `Item` + `AccountEntity` + `Transactions` persistidos no back-end.
2. A atualização contínua de saldo e transações acontece via webhook da Pluggy (`POST /pluggy/webhook`), sem ação manual do usuário.
3. A categoria de cada transação é a categoria devolvida pelo provedor Pluggy no momento da sincronização, armazenada como texto livre no campo `Transactions.category` — não há, hoje, uma entidade `Category` própria do PredictIA no fluxo de transações sincronizadas.
4. Qualquer lançamento manual (criação de transação digitada pelo usuário, fora do fluxo Pluggy) é tratado como um fluxo **secundário e ainda não decidido**, a ser avaliado pelo time à luz desta descoberta — não como o fluxo principal assumido no roadmap do Marco 1 atual.
5. As transações vêm de `GET /v2/transactions`, paginada por cursor: a primeira chamada leva `accountId` e, na sincronização incremental, `dateFrom`; as seguintes usam o `next` recebido, sem alteração, até vir nulo. Resposta fora desse contrato (sem `results`, `next` repetido ou malformado) falha a sincronização, sem gravar dados parciais. As conexões anteriores a essa correção refazem a carga completa uma vez, marcada em `tb_items.full_sync_required` (V36, #201).

## Consequências

**Ganhos:**
- O produto já entrega, no back-end, o maior diferencial de valor frente a um CRUD financeiro genérico: sincronização automática via Open Finance, sem fricção de digitação manual para o usuário.
- A camada de filtros (`Specification`) e paginação já está pronta e é reaproveitável para a tela de Transações do front-end sem nenhum trabalho adicional de back-end.
- Reduz drasticamente o escopo de validação manual de dados (valor, data, categoria) que o Marco 1 original previa, pois os dados chegam validados e categorizados pelo provedor.

**Custos e limitações aceitas:**
- As User Stories US-01 e US-02 do Marco 1 em execução (cadastro manual de categoria e de lançamento, já abertas como issues `financas-ia-backend-java` #13-#27 e `financas-ia-frontend` #16-#24) ficam em tensão direta com esta decisão: elas assumem um fluxo de entrada de dados que não é o fluxo primário realmente construído. Este ADR **não decide** se essas issues devem ser fechadas, redesenhadas como fluxo secundário (ex.: ajuste manual de uma transação sincronizada) ou mantidas como estão — essa decisão fica explicitamente para o time avaliar, à luz desta descoberta, antes de continuar a trabalhar nelas.
- O modelo de categoria como `String` livre vinda do provedor diverge do modelo de `Category` nativa proposto pelo ADR-006 (ver revisão registrada no próprio ADR-006). Qualquer necessidade futura de categorização controlada pelo PredictIA (ex.: agrupar categorias do Pluggy em macro categorias próprias para orçamento/forecast) exigirá uma camada de mapeamento adicional, ainda não implementada.
- A dependência de disponibilidade e dos limites de uso da API da Pluggy passa a ser um risco operacional direto do núcleo financeiro do produto, não mais hipotético.
- Autocategorização via Machine Learning própria (prevista no RF-06/ADR-003 para o microsserviço Python) perde parte de sua justificativa original, já que a categorização hoje vem pronta do provedor — seu valor futuro passaria a ser mais de reclassificação/enriquecimento do que de categorização do zero.
