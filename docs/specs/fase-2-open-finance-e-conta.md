# Fase 2: Open Finance robusto, conta do usuário e modelo unificado de transações

**Status:** Aguardando aprovação
**Issue:** épico #31. Issues: #62, #63, #64, #65, #66, #67, #68, #69, #70; épico #13 (#14 a #27, dependem de #70); #95 (filtro de valor). Roadmap: #28.

> Nota de método: o ambiente do PM não tem shell, então não foi possível rodar `gh issue view`. O escopo de cada issue abaixo foi reconstruído a partir da lista de trilhas pedida, das decisões do roadmap (#28), da spec da Fase 1 (que cita #69 como "ligar `twoFactorEnabled`") e da leitura do código. **A correspondência número da issue -> bloco é uma suposição** (marcada com "(suposto)"). Antes de implementar, o `dev` lê o corpo da issue com `gh issue view <n>`; item que não esteja aqui vira nota no PR e pergunta, sem ampliar escopo por conta própria.

## Objetivo

Fechar a Fase 2 em 3 trilhas paralelas (worktrees e PRs próprios, sem arquivos em comum):

1. **Trilha A, Pluggy robusto:** sincronização idempotente e paginada, falhas tratadas, itens gerenciáveis (listar, reconectar, desconectar), webhook completo.
2. **Trilha B, conta e segurança do usuário:** ligar/desligar 2FA, exclusão de conta LGPD (soft delete + anonimização após carência de 30 dias), filtros e paginação da parte de usuário.
3. **Trilha C, modelo unificado de transações e categorias:** uma tabela de transações com `source` MANUAL/PLUGGY, categorias (padrão do sistema + do usuário), mapa de categorias Pluggy -> `Category`, lançamentos manuais, filtros (inclui faixa de valor, #95).

## Contexto atual

Verificado no código da `main` (Fase 1 concluída).

**Migrations:** o checkout lido mostra `V1__baseline` a `V7__normalize_email_cpf` em `src/main/resources/db/migration`; o pedido informa V1..V8. **Confirmar o maior número na `main` antes de reservar** (a tabela de reservas abaixo parte de "próximo livre = V9" e é provisória, numeração pela ordem de merge).

**Pluggy (trilha A):**

| Fato | Evidência |
|---|---|
| Chamadas HTTP à Pluggy dentro de `@Transactional` (viola o padrão do CLAUDE.md) | `PluggyService.java:40-47` (`startAccount`), `WebhookService.java:55-57,99-122,124-129,174-191` |
| `saveItem` não verifica item já cadastrado: conectar o mesmo item duas vezes cria duplicata | `WebhookService.java:124-151` |
| Transações v2 lidas em uma única chamada, sem paginação nem janela de datas; erro vira `BadRequestException` (400) em falha da Pluggy, em vez de erro de integração | `WebhookService.java:110-115,180-185`; `PluggyCustomV2Api`; compare `ExternalServiceException` em `PluggyController.java:60-67` |
| URL base da Pluggy fixa e novo Retrofit a cada chamada | `WebhookService.java:193-200` |
| Dedup de transação só em memória (`Set` de ids); sem unique no banco; transação já importada nunca é atualizada (valor, descrição, data) | `WebhookService.java:107,210-231`; `TransactionsRepository.java:20-22`; `Transactions.java:32-33` |
| Saldo via `BigDecimal.valueOf(double)`; conta nunca é removida/desativada se sumir da Pluggy | `WebhookService.java:79,89,162` |
| Webhook só trata `ITEM_UPDATED` e `ITEM_ERROR`; status é string livre (`"UPDATED"`, `"ERROR"`); item não tem `last_synced_at` nem estado de desconexão | `PluggyService.java:76-87`; `Item.java:30-37` |
| Não existe listar itens, desconectar item (DELETE na Pluggy), reconectar (update de item) nem sync manual | `PluggyController.java` (só connect-token, save-item, webhook) |
| Webhook: segredo em tempo constante e lookup em `SystemContext` + processamento em `UserContext` já corretos (preservar) | `PluggyController.java:91-99`, `PluggyService.java:54-74` |

**Usuário (trilha B):**

| Fato | Evidência |
|---|---|
| `DELETE /users/{id}` é hard delete (cascade em tokens e recuperações); não apaga foto no MinIO, não desconecta itens Pluggy | `UserService.java:156-164`, `UserController.java:107-118`, `User.java:68-72` |
| `User` não tem `deleted_at`; `email` e `cpf` com `unique = true` simples | `User.java:40-44` |
| `twoFactorEnabled` existe mas nada o liga; login/verify-2fa já tratam o fluxo | `User.java:65-66`; CLAUDE.md "Cuidados conhecidos"; `AuthController.java:37,65` |
| Login/refresh/`AuthorizationService` carregam usuário sem filtrar excluídos (nada a filtrar hoje) | `auth/service/AuthService`, `AuthorizationService`, `SecurityFilter` |
| `findAllUsers` com filtro (`UserSpec`) para ADMIN; `UserFilterDTO` | `UserService.java:98-111` |
| Unicidade de e-mail checada em `SystemContext` (RLS esconde linhas de outros) | `UserService.java:118-128` |

**Transações e categorias (trilha C):**

| Fato | Evidência |
|---|---|
| Transação só existe via Pluggy: `pluggyTransactionsId` NOT NULL, `account_id` NOT NULL (dono só por `account.item.user`), `category` é `String` livre ("Others" como padrão) | `Transactions.java:32-55`; `WebhookService.java:45,245` |
| Não há entidade `Category` (ADR-006 revisada: "nenhuma entidade Category implementada") | `docs/adr/006-categorias-nativas-postgresql.md` |
| Todas as queries chegam ao dono por `t.account.item.user`; orçamentos/previsão dependem disso | `TransactionsRepository.java:24-89` |
| Agregação por categoria usa a string | `TransactionsRepository.java:56-72` |
| Filtro de valor é igualdade exata; não há faixa | `TransactionsFilterDTO.java:13` (#95) |
| Rotas: `/transactional` (GET lista, GET `/{id}`, GET `/calculate`), `/account`, `/budget` | `TransactionalController.java:25,35,51,64`; `AccountController.java:21`; `BudgetController.java:24` |
| Jobs de budget usam `Transactions` e `SystemContext("job:budget-monthly")` | `BudgetService.java:73-98`, `:100-120` |
| RLS das tabelas financeiras (V5) é por dono via conta/item; mudança de modelo exige reescrever a policy de `tb_transactions` | `V5__rls_financial_tables.sql`; ADR-010 |

## Histórias de usuário

- Como usuário, quero que conectar o mesmo banco duas vezes não duplique meus dados e que minhas transações apareçam completas (todas as páginas) e atualizadas quando o banco corrige um lançamento.
- Como usuário, quero ver meus bancos conectados, o estado de cada um, reconectar um item com erro e desconectar o que não quero mais.
- Como usuário, quero ligar e desligar o 2FA por e-mail com confirmação do código.
- Como usuário, quero excluir minha conta: o acesso some na hora e, depois de 30 dias de carência, meus dados pessoais são anonimizados e os financeiros apagados, com meu banco desconectado da Pluggy.
- Como usuário, quero lançar manualmente uma receita ou despesa, com categoria, e ver tudo (manual e Pluggy) numa lista só, filtrando por período, tipo, categoria, texto e faixa de valor.
- Como usuário, quero criar minhas categorias, além das padrão, e corrigir a categoria de uma transação importada sem que a próxima sincronização desfaça isso.
- Como operador, quero que erros da Pluggy sejam distinguíveis de erro do usuário (502/503 em vez de 400) e que o webhook seja idempotente.

## Escopo

### Entra

- **A:** #62, #63, #64, #65, #68 (suposto: sync idempotente e paginado, tratamento de erro/timeout da Pluggy, gestão de itens: listar/reconectar/desconectar, webhook completo, sync manual). Bloco A0 de refatoração segura.
- **B:** #69 (2FA liga/desliga), #67 (suposto: exclusão de conta LGPD), #66 parte de usuário (filtros/paginação de `/users`).
- **C:** #70 (modelo unificado + `Category` + mapa Pluggy), épico #13 (#14 a #27: CRUD de categorias, CRUD de lançamentos manuais, listagem unificada, agregações), #95 (faixa de valor) e #66 parte de filtros de transações.
- Interfaces de coordenação (SPI) para a exclusão de conta: cada trilha apaga/desconecta os próprios dados.

### Fora

- Multi-moeda (só BRL), multi-instância/ShedLock (instância única), orçamento por categoria (budget segue "total por mês"), importação de extrato (CSV/OFX), lançamentos recorrentes, anexos, transferência entre contas.
- Recuperação de conta excluída durante a carência (ver pergunta Q5), tela de administração de exclusões, acesso de ADMIN a dados financeiros (continua proibido).
- Mudar o formato do campo `status` de `RestErrorMessage`.
- Reescrever IA/forecast (só ajustar queries quebradas pelo modelo unificado).

## Regras de negócio

**Gerais**
- Autorização: dados financeiros só do dono; ADMIN não acessa; recurso de outro usuário retorna 404; filtros sempre usam o usuário autenticado (`@AuthenticationPrincipal User`). Rotas de admin com `@PreAuthorize("hasRole('ADMIN')")`.
- Toda migration nova: `V<N>__descricao.sql`, tabela nova com `ENABLE ROW LEVEL SECURITY`, policies e grants na mesma migration (ADR-010); migration mergeada nunca é editada.
- Código sem usuário (job, webhook, cadastro) usa `SystemContext.run("<motivo>", ...)`/`UserContext.runAs`, com a transação aberta **dentro** do bloco; repositório chamado nesses blocos precisa de transação (senão o RLS devolve zero linhas sem erro). Todo `SystemContext` novo entra na lista fixa do teste de arquitetura (criado na Fase 1; atualizar a lista no mesmo PR).
- Dinheiro `BigDecimal` (nunca `double`); datas via bean `Clock`; IDs `UUID` com `@UuidV7`; timestamps `Instant`; paginação `Pageable` + `@PageableDefault`, teto de `size` já configurado na Fase 1; Swagger com `@Tag`, `@Operation`, `@ApiResponse` em português.
- E-mail e CPF só via `IdentityNormalizer`; CPF mascarado nas respostas.

**Transações (trilha C)**
- Tabela única `tb_transactions` com `source` (`MANUAL` ou `PLUGGY`), `user_id` NOT NULL (dono direto, simplifica RLS e consultas), `account_id` nulo para MANUAL, `pluggy_transactions_id` nulo para MANUAL, `category_id` (FK para `Category`), `category_overridden` boolean.
- Convenção de sinal já existente: despesa = valor negativo, receita = positivo (as queries de budget dependem disso). Na API de lançamento manual o cliente envia `amount > 0` e `type` (`INCOME`/`EXPENSE`); o service grava com sinal. Resposta devolve valor e `type` consistentes.
- `UNIQUE (account_id, pluggy_transactions_id)` parcial para `source = 'PLUGGY'`.
- Editar/excluir: MANUAL pode tudo (descrição, valor, data, categoria, tipo); PLUGGY só pode trocar categoria (`category_overridden = true`; a sincronização não sobrescreve categoria nesse caso); outros campos de PLUGGY: 400.
- Transação PLUGGY é sempre criada com categoria resolvida pelo mapa `pluggy_category_map` (nome Pluggy -> `Category` padrão); sem correspondência, vai para a categoria padrão "Outros".
- `monthYear` e `date` seguem fuso `America/Sao_Paulo`.

**Categorias (trilha C)**
- `Category`: `id`, `owner_id` (nulo = padrão do sistema), `name`, `icon` (texto), `kind` (`INCOME`/`EXPENSE`/`BOTH`), `active`, timestamps. Padrão do sistema só muda por migration (seed na V da C1). RLS (ADR-006/010): SELECT de `owner_id IS NULL` ou dono; escrita só do dono.
- Nome único por dono, case-insensitive, entre ativas (409 em duplicata). Categoria em uso não é apagada: só inativada (inativar mantém transações antigas). Categoria de outro usuário: 404. Categoria padrão não editável (403).

**Pluggy (trilha A)**
- Conectar item já existente do mesmo usuário: idempotente (devolve 200 sem duplicar; reativa se estava desconectado). Item já pertencente a outro usuário: 409 sem revelar o dono.
- Sincronização: paginar até esgotar, upsert por `(account_id, pluggy_transactions_id)`: insere novas e atualiza valor/descrição/data das existentes (respeitando `category_overridden`). Falha na Pluggy no meio do sync não persiste parcial inconsistente e não derruba o webhook com 5xx repetido sem registro.
- HTTP externo fora de transação: buscar tudo da Pluggy primeiro, abrir a transação só para persistir.
- Erros da Pluggy: 4xx do provedor por culpa do usuário (item inexistente) -> 404/400 conforme o caso; indisponibilidade, timeout ou 5xx -> `ExternalServiceException` (502/503) com mensagem genérica, sem vazar corpo da Pluggy.
- Desconectar item: DELETE na Pluggy e, em sucesso (ou 404 da Pluggy), marcar o item como `DISCONNECTED` e remover/arquivar contas e transações importadas conforme Q4. Falha da Pluggy: item fica `DISCONNECT_PENDING` e é refeito por job.
- Webhook continua público, autenticado pelo segredo em tempo constante, resposta 200 mesmo para item desconhecido? Não: manter 404 (comportamento atual) e registrar em log sem dados pessoais.

**Conta do usuário (trilha B)**
- 2FA: ligar exige senha atual e código de 6 dígitos enviado por e-mail (reusa `TwoFactorCodeService`); desligar exige senha. Respostas genéricas, limitador de tentativas da Fase 1 (`auth_attempts`) aplicado.
- Exclusão: `DELETE /users/me` (e `DELETE /users/{id}` só para o próprio id ou ADMIN, mantido por compatibilidade) exige senha atual no body. Efeitos imediatos: `deleted_at = agora`, `purge_after = agora + carência` (propriedade `account.deletion.grace-days`, padrão 30), login e refresh bloqueados (mesma resposta de credencial inválida), todas as sessões (refresh tokens) revogadas, itens Pluggy desconectados (A), foto removida do MinIO. Access token já emitido deixa de valer porque o `SecurityFilter` rejeita usuário excluído.
- Job diário (`@Scheduled`, fuso `America/Sao_Paulo`, `SystemContext("job:account-purge")`, lotes, uma transação por usuário): para usuários com `purge_after <= agora`, executa os `UserDataEraser` (apaga dados financeiros) e anonimiza PII (e-mail `deleted+<id>@anon.invalid`, nome "Usuário removido", CPF nulo, telefone e data de nascimento neutralizados, senha inutilizada, foto nula). Idempotente. A linha de `users` permanece (integridade e auditoria).
- Unicidade de e-mail/CPF só entre não excluídos: índices únicos parciais `WHERE deleted_at IS NULL`; cadastro e `updateUser` consideram só ativos. Ajustar o CHECK de CPF da V7 para aceitar CPF nulo quando `deleted_at IS NOT NULL`.
- ADMIN não vê dados financeiros nem de usuário excluído na listagem (`findAllUsers` filtra `deleted_at IS NULL`).

## Trilhas, donos de arquivos e ondas

3 devs, uma worktree e PRs pequenos por bloco. O dev de uma trilha **não edita** arquivo de outra; se precisar, pede à dona ou espera o merge e rebaseia.

| Trilha | Blocos (ordem) | Arquivos exclusivos |
|---|---|---|
| **A. Pluggy** | A0 -> A1 -> A2 -> A3 -> A4 -> A5 | `pluggy/controller/{PluggyController,AccountController}`, `pluggy/service/{PluggyService,WebhookService,AccountService}`, novos `pluggy/service/*` (mapper, sync, desconexão), `pluggy/config/**`, `pluggy/domain/PluggyCustomV2Api`, `pluggy/domain/entity/{Item,AccountEntity,Forecast}`, `pluggy/domain/dto/{AccountDTO,AccountResponseDTO,SaveItemDTO,EventDTO,PluggyTransaction*}`, `pluggy/repository/{ItemRepository,AccountRepository}`, testes correspondentes |
| **B. Conta** | B0 -> B1 -> B2 -> B3 -> B4 | `user/**` (inclui `UserService`, `SavePhotoService`, `UserController`, `UserSpec`, DTOs), `auth/**` (login, 2FA, sessões, `AuthorizationService`, `SecurityFilter` só para rejeitar excluído), `config/security/SecurityFilter`, `shared/mail/MailService`, novo `shared/lifecycle/**` (SPI), testes correspondentes |
| **C. Transações** | C1 -> C2 -> C3 -> C4 -> C5 -> C6 | `pluggy/domain/entity/{Transactions,Budget}`, `pluggy/repository/{TransactionsRepository,BudgetRepository,spec/*}`, `pluggy/service/{TransactionsService,BudgetService}`, `pluggy/controller/{TransactionalController,BudgetController}`, `pluggy/domain/dto/{TransactionsFilterDTO,TransactionsResponseDTO,Budget*,CreateBudgetDTO,TransactionalCategory*,UserExpenseDTO,DefineBudgetDTO}`, novo pacote `category/**` (controller, service, repository, domain), `docs/adr/` (nova ADR de modelo unificado), testes correspondentes |

Observação sobre o pacote `pluggy/`: ele é compartilhado por A e C. A divisão acima é **por arquivo**, não por pacote. Pelo mapa: `Transactions`, `Budget`, `TransactionsRepository`, `BudgetService` e `TransactionalController` são da C; `WebhookService`, `PluggyService`, `Item`, `AccountEntity` são da A.

### Arquivos de conflito e regra

| Arquivo | Dono | Regra |
|---|---|---|
| `WebhookService.toEntity` (`:233-250`) | A | C não edita. A0 extrai o mapeamento para `PluggyTransactionMapper` (A). A C1 mantém a entidade compatível com o mapper atual: `source` default `PLUGGY` na entidade, `user` preenchido por `@PrePersist` a partir de `account.item.user`, categoria resolvida por `PluggyCategoryResolver` (C, no pacote `category`) que o mapper passa a chamar na tarefa A-int (onda 2). Até lá a categoria Pluggy cai em "Outros" por default de coluna |
| `Transactions.java`, `TransactionsRepository` | C | A só usa a API pública (`saveAll`, `findByAccount`); mudança de consulta que A precise (upsert por chave) é pedida à C ou feita pela A numa interface nova `PluggyTransactionStore` implementada pela C (ver C1) |
| `V<N>` de `tb_transactions`, `category`, `pluggy_category_map` | C1 | A e B não alteram essas tabelas |
| `V<N>` de `users` | B2 | C e A não alteram |
| `V<N>` de `tb_items`, `account` | A | C e B não alteram |
| `shared/lifecycle/**` (`UserDeletionListener`, `UserDataEraser`) | B0 | A e C implementam as interfaces em classes próprias no pacote delas; nunca editam o pacote |
| `UserService`/`SavePhotoService` | B | A e C não chamam diretamente; usam o SPI |
| Teste de arquitetura com lista fixa de chamadores de `SystemContext` | quem criar o `SystemContext` novo acrescenta a própria linha | Motivos novos: `job:account-purge` (B3), `job:pluggy-disconnect-retry` (A4), `pluggy:sync-all` se existir. Merge posterior rebaseia a lista (mesma regra da Fase 1) |
| `CLAUDE.md` e ADRs | cada trilha edita só a própria seção; C cria ADR de modelo unificado (ADR-013, marcar ADR-006/008 como complementadas), B cria ADR de exclusão de conta (ADR-014), A cria ADR de sincronização Pluggy (ADR-015) se a decisão de Q4 mudar o comportamento | |
| `application.properties`, `.env.example` | B (`account.deletion.*`), A (`pluggy.*`), C (nenhuma prevista) | cada um só na própria seção; chaves novas vazias no `.env.example`, referência em `application.properties`; defaults em código |
| `src/test/resources/application-test.properties`, `support/**` | quem precisar pede à A da Fase 1 (hoje sem dono): editar só linhas novas e rebasear | |

### Interfaces de coordenação (criadas em B0, imediatas)

```java
// shared/lifecycle
public interface UserDeletionListener { void onDeletionRequested(UUID userId); } // efeitos imediatos
public interface UserDataEraser      { void erase(UUID userId); }                // purge após a carência
```

- A implementa `PluggyUserDeletionListener` (desconecta itens na Pluggy; falha vira `DISCONNECT_PENDING`, não impede a exclusão) e `PluggyDataEraser` (apaga itens, contas, previsões).
- C implementa `FinancialDataEraser` (apaga transações, categorias do usuário, budgets).
- B chama todos os beans `List<UserDeletionListener>`/`List<UserDataEraser>`; ordem do erase: transações, contas/itens, categorias, depois PII. Cada eraser roda sob o contexto do usuário ou sistema, conforme a regra do RLS; o job do B abre a transação por usuário dentro do bloco.
- Sem nenhuma implementação registrada, o job do B ainda anonimiza PII (por isso B3 não depende de A nem de C para ser mergeado).

### Reserva de migrations

Hoje na `main`: V1..V8 (informado; o checkout lido mostra até V7, confirmar). `out-of-order=false`: número menor que migration já aplicada quebra o banco. **Numeração pela ordem real de merge**; quem mergear depois renumera a sua ainda não mergeada e roda `./mvnw clean verify` de novo.

| Número provisório | Dono | Conteúdo |
|---|---|---|
| **V9** | **C1 (#70), onda 1** | `category` (+ RLS, policies, grants), `pluggy_category_map` (+ RLS: leitura para `financas_app`, escrita só migration), seed de categorias padrão e do mapa Pluggy -> Category; `tb_transactions`: `source`, `user_id` (backfill por `account.item.user_id`, depois NOT NULL), `account_id` e `pluggy_transactions_id` anuláveis, `category_id` (backfill pelo mapa; "Outros" como fallback), `category_overridden`, remoção da coluna `category` texto **depois** do backfill (na mesma migration ou em V posterior, ver Q3); unique parcial `(account_id, pluggy_transactions_id)` `WHERE source = 'PLUGGY'`; reescrita da policy de `tb_transactions` para `user_id = app.current_user_id()` (+ `financas_system`); índices `(user_id, date)`, `(user_id, category_id)` |
| **V10** | **B2 (#67), onda 1** | `users`: `deleted_at`, `purge_after`, `anonymized_at`; troca das constraints `unique` de `email` e `cpf` por índices únicos parciais `WHERE deleted_at IS NULL`; CPF anulável com CHECK ajustado; falha se a pré-condição de dados não for atendida (padrão da V7) |
| **V11** | **A1 (#62 e #63), onda 1** | `tb_items`: `last_synced_at`, `disconnected_at`, `UNIQUE (pluggy_item_id)`; `account`: `UNIQUE (item_id, pluggy_account_id)`, `active`; sem tabela nova |
| V12 | reserva C (ajustes pós `EXPLAIN`, remoção da coluna `category` se separada) | |
| V13 | reserva A (estado `DISCONNECT_PENDING`, se virar tabela de tentativas, então com RLS só `financas_system`) | |
| V14 | reserva B | |

Se uma trilha atrasar, as três migrations V9..V11 podem mergear em qualquer ordem: não tocam as mesmas tabelas. Só o número muda.

### Ondas de merge

- **Onda 0 (sem migration, imediata):** B0 (SPI), A0 (refatoração com testes de caracterização), B1 (2FA), A2 (erros e timeouts da Pluggy, HTTP fora da transação) e C1 em desenvolvimento (schema e entidade; merge só após Q1 a Q3).
- **Onda 1 (migrations):** C1 (V9), B2 (V10), A1 (V11). Ordem entre elas livre.
- **Onda 2:** C2 (CRUD de categorias), B3 (job de exclusão), A-int (mapper usa `PluggyCategoryResolver`), A3 (itens: listar/desconectar/reconectar), C3 (lançamentos manuais).
- **Onda 3:** C4 (listagem unificada, #66 filtros, #95), C5 (budget e forecast no modelo novo), A4 (webhook completo + job de retry), B4 (filtros/paginação de `/users` e ajustes de cadastro com não excluídos).
- **Onda 4:** A5 (sync manual com limite), C6 (limpeza: remover `/transactional` legado se Q6 aprovar), fechamento de ADRs e CLAUDE.md.

## Quais blocos começam IMEDIATAMENTE (sem depender de decisão)

| Bloco | Por quê |
|---|---|
| **B0** SPI de exclusão | Só interfaces; nenhuma pergunta aberta |
| **B1** 2FA liga/desliga (#69) | Fluxo já existe nos filtros; regras acima são suficientes |
| **A0** extrair `PluggyTransactionMapper` e testes de caracterização | Refatoração sem mudança de comportamento |
| **A2** erros/timeouts da Pluggy e HTTP fora da transação | Não depende de schema nem de modelo |
| **C1** (desenvolvimento do schema e entidade) | Pode começar com as recomendações de Q1, Q2, Q3; o **merge** fica retido até o usuário confirmar |

Dependem de decisão ou de outro bloco: B2/B3 (Q4, Q5), A1 (precisa confirmar Q4 sobre dados importados ao desconectar), A3 (Q4), C2 a C6 (dependem de C1).

## Plano de tarefas

Convenção de teste: Service = Mockito puro; Controller = `MockMvcBuilders.standaloneSetup(...).setControllerAdvice(new RestExceptionHandle())`; migrations, RLS e SQL = `*IT` com `PostgresIT`/Testcontainers (a validação confiável é o CI). Nomes `metodo_cenario_resultadoEsperado`. Cobrir caminho feliz, acesso negado/404, entrada inválida. Rodar só os testes afetados (`-Dtest`) durante o desenvolvimento e uma execução completa por bloco.

### Trilha A: Pluggy robusto

#### Tarefa A0: Refatoração segura do ingest (preparação)
- Arquivos/camadas: `WebhookService` (extrair `PluggyTransactionMapper` e um `PluggyApiFactory` que cria o `PluggyCustomV2Api` uma vez, com base URL configurável `pluggy.api.base-url`, default atual), testes.
- Critérios:
  - Dado o `toEntity` atual, quando o mapper é usado com data e valor presentes, então o resultado é idêntico (testes de caracterização escritos antes de mover).
  - Dado transação sem data ou valor, quando mapeada, então é ignorada com log sem dados pessoais.
  - Dado `buildV2Api`, quando chamado duas vezes, então o Retrofit não é recriado.
- Testes: `PluggyTransactionMapperTest`, `WebhookServiceTest` ajustado.

#### Tarefa A1 (#62, #63, suposto): Sincronização idempotente, paginada e atualizável
- Arquivos/camadas: migration V11 (acima), `Item`, `AccountEntity`, `WebhookService`/novo `PluggySyncService`, `PluggyCustomV2Api` (parâmetros de página), repositórios de item/conta, interface `PluggyTransactionStore` (upsert por chave; implementação na C1/C: `TransactionsRepository` não é editado pela A).
- Critérios:
  - Dado item já cadastrado pelo mesmo usuário, quando `POST /pluggy/save-item` repete o `itemId`, então 200 e nenhuma linha nova em `tb_items` (o unique cobre a corrida; `DataIntegrityViolationException` vira idempotência).
  - Dado item de outro usuário (`clientUserId` diferente), quando salvar, então 403 como hoje; dado item já salvo por outro usuário, então 409 sem revelar o dono.
  - Dado resposta da Pluggy com 3 páginas, quando sincroniza, então as 3 são persistidas.
  - Dado transação já importada com valor alterado na Pluggy, quando sincroniza, então a linha é atualizada (e `category_overridden = true` preserva a categoria do usuário).
  - Dado mesmo webhook entregue duas vezes, quando processado, então o banco não ganha duplicatas.
  - Dado conta que sumiu da Pluggy, quando sincroniza, então `active = false` (não apaga transações).
  - Saldo gravado a partir de `BigDecimal` sem passar por `double` quando a SDK permitir; caso contrário `BigDecimal.valueOf(double)` com escala 2 e `RoundingMode.HALF_EVEN` (documentar).
- Testes: Mockito do sync (paginação, upsert, override), `*IT` da V11 e de concorrência de duas inserções (uma vence, a outra idempotente).

#### Tarefa A2 (#64, suposto): Erros e timeouts da Pluggy, HTTP fora da transação
- Arquivos/camadas: `PluggyService`, `WebhookService`, `PluggyController`, config de timeouts do `PluggyClient` (`PluggyConfig`).
- Critérios:
  - Dado a Pluggy fora do ar ou timeout, quando `save-item` ou `connect-token`, então 502/503 via `ExternalServiceException`, mensagem genérica, sem corpo da Pluggy.
  - Dado item inexistente na Pluggy, quando `save-item`, então 404/400 (decidir com a issue) e nenhum dado salvo.
  - Dado `startAccount`, quando executa, então as chamadas HTTP ocorrem antes de abrir a transação de persistência (verificável por teste de ordem com `InOrder` e `TransactionTemplate` simulado).
  - Dado falha no meio da sincronização, então nada parcial é gravado para aquela conta.
- Testes: `PluggyServiceTest`, `WebhookServiceTest`, `PluggyControllerTest`.

#### Tarefa A3 (#65, suposto): Gestão de itens (listar, reconectar, desconectar)
- Arquivos/camadas: `PluggyController` (ou `ItemController` novo), `ItemService`, `ItemResponseDTO`, `PluggyUserDeletionListener`, `PluggyDataEraser`.
- Critérios:
  - Dado usuário com 2 itens, quando `GET /pluggy/items`, então retorna só os dele, paginado, com `status`, instituição, `lastSyncedAt` (sem `pluggyItemId` se a issue não pedir).
  - Dado item de outro usuário, quando `DELETE /pluggy/items/{id}`, então 404.
  - Dado item do dono, quando desconecta e a Pluggy confirma (ou devolve 404), então `disconnected_at` preenchido e dados conforme Q4; dado erro da Pluggy, então item fica `DISCONNECT_PENDING` e a resposta é 202/502 conforme decisão.
  - Dado item com `status = ERROR`, quando `POST /pluggy/items/{id}/reconnect`, então devolve um connect token de atualização do item.
  - Dado `onDeletionRequested(userId)`, quando há itens, então todos são desconectados e falha de um não impede os outros.
- Testes: Mockito do service, `MockMvc` do controller, `*IT` de RLS (usuário A não vê item de B).

#### Tarefa A-int: Mapper usa `PluggyCategoryResolver` (onda 2, depende de C1)
- Arquivos/camadas: `PluggyTransactionMapper` (A) chama a interface do resolver (C).
- Critérios: dado categoria Pluggy mapeada, então a transação recebe a `Category` do mapa; dado sem mapa ou vazia, então "Outros"; dado `category_overridden`, então preserva.
- Testes: `PluggyTransactionMapperTest`.

#### Tarefa A4 (#68, suposto): Webhook completo e retry
- Arquivos/camadas: `PluggyService.processEvent`, enum de status do item, `PluggyDisconnectRetryJob` (`@Scheduled`, `SystemContext("job:pluggy-disconnect-retry")`), propriedades em `pluggy.*`.
- Critérios:
  - Dado evento `ITEM_CREATED`/`TRANSACTIONS_CREATED`/`ITEM_LOGIN_ERROR` (lista final conforme issue), quando recebido, então o item e a sincronização reagem (status via enum, não string livre).
  - Dado `item/deleted` da Pluggy, então item marcado `DISCONNECTED` sem erro.
  - Dado token inválido, então 401 (comportamento atual preservado) e comparação em tempo constante.
  - Dado item `DISCONNECT_PENDING`, quando o job roda, então tenta de novo com limite de tentativas e log sem PII.
- Testes: `PluggyServiceTest` por evento, `PluggyControllerTest` (401 e 200), `*IT` do job se houver tabela.

#### Tarefa A5: Sincronização manual com limite
- Arquivos/camadas: `PluggyController` (`POST /pluggy/items/{id}/sync`), limite de frequência por item (ex.: 1 por 5 minutos, `pluggy.sync.min-interval`), reusa `PluggySyncService`.
- Critérios: dado item do dono, quando sincroniza, então 202; dado repetido dentro do intervalo, então 429 com `Retry-After`; dado item de outro, então 404.
- Testes: service e controller.

### Trilha B: conta e segurança do usuário

#### Tarefa B0: SPI de ciclo de vida
- Arquivos/camadas: `shared/lifecycle/{UserDeletionListener,UserDataEraser}`; teste de que o contexto injeta lista vazia sem erro.
- Critérios: dado nenhuma implementação, quando o contexto sobe, então `List<UserDeletionListener>` e `List<UserDataEraser>` são vazias e o boot passa.
- Testes: `FinancasApplicationTests` continua verde.

#### Tarefa B1 (#69): 2FA liga/desliga
- Arquivos/camadas: `UserController`/`AuthController` (`POST /users/me/2fa/enable-request`, `POST /users/me/2fa/enable`, `POST /users/me/2fa/disable`), `TwoFactorCodeService` (propósito do código), `UserService`, DTOs, `MailService` (texto do e-mail).
- Critérios:
  - Dado usuário logado com senha correta, quando pede ativação, então um código de 6 dígitos (hash no banco, expira) é enviado por e-mail e a resposta é 202.
  - Dado código correto e válido, quando confirma, então `twoFactorEnabled = true` e o próximo login devolve pre-auth token.
  - Dado código errado 5 vezes, então o código é invalidado e 429 (limitador da Fase 1).
  - Dado senha errada, então 401/403 genérico; dado desligar sem senha, então 400.
  - Dado usuário já com 2FA, quando pede ativação, então 409.
  - Dado id de outro usuário (rotas `/users/me` não aceitam id), então não se aplica.
- Testes: `UserServiceTest`, `TwoFactorCodeServiceTest`, `UserControllerTest`, `AuthControllerTest`.

#### Tarefa B2 (#67, suposto): Exclusão de conta com carência (schema e bloqueio)
- Arquivos/camadas: migration V10, `User` (campos), `UserRepository` (`findActiveByEmail`, `existsActiveByCpf` etc.), `UserService.deleteUser`/novo `AccountDeletionService`, `UserController` (`DELETE /users/me`, `DELETE /users/{id}` ajustado), `AuthService` e `SecurityFilter` (rejeitam excluído), `SavePhotoService` (remoção da foto), `RefreshTokenService` (revoga sessões), `UserDeletionListener`s chamados.
- Critérios:
  - Dado usuário ativo com senha correta, quando `DELETE /users/me`, então 204, `deleted_at` e `purge_after = agora + 30 dias` (valor da propriedade, `Clock`), sessões revogadas e foto removida.
  - Dado senha errada, então 403 (ou 401, definir) sem efeitos.
  - Dado usuário excluído, quando login/refresh/verify-2fa, então resposta idêntica à de credencial inválida; access token antigo recebe 401.
  - Dado e-mail de usuário excluído, quando novo cadastro com o mesmo e-mail/CPF, então 201 (unicidade só entre não excluídos); dado ativo, então 409.
  - Dado falha em listener de outro módulo (ex.: Pluggy), então a exclusão prossegue e o erro é registrado; efeitos de B (bloqueio, sessões) ocorrem na mesma transação.
  - Dado ADMIN chamando `DELETE /users/{id}` de outro, então permitido só para usuário comum sem dados financeiros acessados (ADMIN não lê financeiro; ver Q7).
  - `findAllUsers` não retorna excluídos.
- Testes: Mockito (`UserServiceTest`, `AccountDeletionServiceTest`, `AuthServiceTest`), `MockMvc`, `*IT` da V10 (parciais, CHECK CPF) e de cadastro com e-mail reutilizado.

#### Tarefa B3: Job de anonimização
- Arquivos/camadas: `AccountPurgeJob` (`@Scheduled`, `SystemContext("job:account-purge")`), `AccountPurgeService` (uma transação por usuário, lote configurável), propriedades `account.deletion.grace-days`, `account.deletion.batch-size`; atualiza o teste de arquitetura.
- Critérios:
  - Dado usuário com `purge_after` vencido, quando o job roda, então os `UserDataEraser` rodam e a PII é anonimizada; `anonymized_at` preenchido.
  - Dado `purge_after` no futuro, então nada muda.
  - Dado job executado duas vezes, então a segunda não altera nada (idempotente).
  - Dado erro em um usuário, então os demais do lote continuam e o erro é logado sem PII.
  - Dado e-mail anonimizado, então não colide com usuários ativos nem entre si (usa o id).
  - Dado nenhum eraser registrado, então ainda anonimiza.
- Testes: Mockito do service, `*IT` com Postgres real (RLS: o job só enxerga via `financas_system`).

#### Tarefa B4 (#66 parte de usuário, suposto): Filtros e paginação de `/users`
- Arquivos/camadas: `UserFilterDTO`, `UserSpec`, `UserController`, `UserService`.
- Critérios: dado ADMIN, quando filtra por nome parcial, e-mail normalizado, papel e faixa de nascimento, então resultado correto e paginado com teto de `size`; dado USER comum, então 403; dado `sort` inválido, então 400; CPF sempre mascarado.
- Testes: `UserServiceTest`, `UserControllerTest`, `UserSpec` em `*IT`.

### Trilha C: modelo unificado de transações e categorias

#### Tarefa C1 (#70): Modelo unificado, `Category` e mapa Pluggy
- Arquivos/camadas: migration V9; entidades `Category`, `PluggyCategoryMap`, `Transactions` (campos novos, `@PrePersist` do `user`); repositórios; interface `PluggyCategoryResolver` e implementação; `PluggyTransactionStore` (upsert, usado pela A); ajuste das queries de `TransactionsRepository` para `t.user` (sem join por conta); `FinancialDataEraser`; ADR-013.
- Critérios:
  - Dado banco com transações Pluggy existentes, quando a V9 roda, então todas têm `user_id`, `source = 'PLUGGY'` e `category_id` preenchidos (backfill), nenhuma perdida, e a migration falha se sobrar linha sem dono.
  - Dado a policy nova, quando usuário A consulta, então não vê transação de B (nem manual); sem `app.current_user_id` retorna zero linhas.
  - Dado categoria Pluggy conhecida no mapa, quando `PluggyCategoryResolver.resolve("Groceries")`, então devolve a `Category` padrão correspondente; desconhecida, vazia ou nula, então "Outros".
  - Dado duas transações Pluggy com mesmo `(account_id, pluggy_transactions_id)`, então a segunda viola o unique; MANUAL com `pluggy_transactions_id` nulo não conflita.
  - Dado o fluxo atual da Pluggy (código da A inalterado), quando sincroniza, então grava com `source = PLUGGY` e `user` automático (`@PrePersist`).
  - Queries de budget/forecast continuam retornando os mesmos totais (testes existentes passam).
- Testes: `*IT` de migration/RLS/backfill (`SchemaMigrationIT`/`DbContextIT` como modelo), `PluggyCategoryResolverTest`, regressão de `TransactionsRepository`/`BudgetService` em `*IT`.

#### Tarefa C2 (#14 a #18, suposto): CRUD de categorias
- Arquivos/camadas: pacote `category` (controller `/categories`, service, DTOs, `CategorySpec`).
- Critérios:
  - Dado usuário, quando `GET /categories`, então vê as padrão e as próprias (ativas por default), paginado, filtro por `kind` e `active`.
  - Dado nome novo, quando `POST`, então 201; dado nome repetido (case-insensitive) entre ativas do dono, então 409; nome vazio ou longo, então 400.
  - Dado categoria de outro usuário, quando `PATCH`/`DELETE`, então 404; dado categoria padrão, então 403.
  - Dado categoria em uso, quando `DELETE`, então é inativada (200/204 e `active = false`), sem apagar transações; sem uso, apaga de fato.
- Testes: Mockito do service, `MockMvc`, `*IT` de RLS.

#### Tarefa C3 (#19 a #24, suposto): Lançamentos manuais
- Arquivos/camadas: `TransactionsService` (novo), `TransactionsController` em `/transactions` (POST, PATCH, DELETE, GET `/{id}`), DTOs `CreateTransactionDTO`, `UpdateTransactionDTO`, validações.
- Critérios:
  - Dado `amount > 0`, `type`, data e categoria válida (padrão ou do usuário, compatível com `kind`), quando `POST`, então 201, `source = MANUAL`, valor gravado com sinal, `monthYear` em `America/Sao_Paulo`.
  - Dado `amount <= 0`, data futura além do limite (Q8), categoria inativa ou incompatível, então 400.
  - Dado categoria de outro usuário, então 404.
  - Dado transação MANUAL do dono, quando `PATCH`/`DELETE`, então atualiza/apaga; dado de outro usuário, 404.
  - Dado transação PLUGGY, quando `PATCH` só da categoria, então 200 e `category_overridden = true`; dado outro campo, então 400; `DELETE`, então 400.
  - Dado `BigDecimal` com mais de 2 casas, então 400 (ou arredondamento definido: `HALF_EVEN`, escala 2).
- Testes: Mockito, `MockMvc` (inclusive 404 e 400), `*IT` do RLS.

#### Tarefa C4 (#25, #26, #66 parte de filtros, #95): Listagem unificada e filtros
- Arquivos/camadas: `TransactionsFilterDTO` (novos: `source`, `categoryId`, `minAmount`, `maxAmount`, `search`; `amount` exato mantido por compatibilidade), `TransactionSpec`, `TransactionalController`/`TransactionsController`, totais da página.
- Critérios:
  - Dado manual e Pluggy do usuário, quando `GET /transactions`, então retorna ambas, ordenadas por data decrescente, paginadas.
  - Dado `minAmount`/`maxAmount`, quando filtra, então inclui limites e usa o valor absoluto ou com sinal conforme Q9; `min > max`, então 400.
  - Dado `categoryId` de outro usuário, então 404 (ou lista vazia, definir); `accountId` de outro, lista vazia/404 consistente com hoje.
  - Dado `startDate > endDate`, então 400; `size` acima do teto, então limitado.
  - Dado filtro `userId` enviado por query, então é ignorado (sempre o autenticado).
- Testes: `TransactionSpec` em `*IT`, `TransactionsServiceTest`, `MockMvc`.

#### Tarefa C5 (#27, suposto): Budget, forecast e resumos no modelo unificado
- Arquivos/camadas: `BudgetService`, `TransactionsRepository` (`calculateAVGAndSUM` por `category_id`), `TransactionalController` (`/calculate`), DTOs de categoria.
- Critérios: dado mix de manual e Pluggy, quando os jobs e `/calculate` rodam, então os totais incluem ambos e usam `Category`; dado categoria de outro usuário no filtro, 404; o job continua em `SystemContext("job:budget-monthly")` com transação por lote.
- Testes: `BudgetServiceTest`, `*IT` (`BudgetServiceTransactionIT`).

#### Tarefa C6: Compatibilidade e limpeza
- Arquivos/camadas: `/transactional` marcado `deprecated` no Swagger e mantido até o front migrar (Q6), remoção de colunas/constantes mortas, ADR-006 e ADR-008 anotadas como complementadas pela ADR-013, atualização do CLAUDE.md (seção de arquitetura e padrões).
- Critérios: dado rota legada, quando chamada, então responde igual ao contrato anterior (resposta inclui o nome da categoria como string); documentação atualizada.
- Testes: `TransactionalControllerTest` de regressão.

## Riscos e perguntas em aberto

**Riscos**
- **Migration de dados em C1:** backfill de `user_id` e `category_id` sobre produção/dev com RLS; rodar como dono do schema e falhar se sobrar linha órfã. Mitigação: `*IT` com dados pré-V9 (padrão da V7).
- **Pacote `pluggy/` compartilhado entre A e C:** conflitos de merge se alguém tocar o arquivo da outra. Mitigação: dono por arquivo, `PluggyTransactionStore` e `PluggyCategoryResolver` como pontos de contato.
- **Exclusão LGPD:** erro em apagar dado financeiro após carência é irreversível. Mitigação: idempotência, lotes, teste com Postgres real, log de auditoria sem PII. Backups mantêm dados até expirar (registrar na política de privacidade).
- **Pluggy:** limites de taxa, itens expirando, mudança de formato de transação v2, webhooks duplicados ou fora de ordem. O upsert por chave e o status por enum reduzem o impacto. Sem sandbox fixo, os testes mockam a Pluggy.
- **RLS:** consulta em job/webhook sem transação devolve zero linhas sem erro; todo teste novo de job/webhook deve ser `*IT` com Postgres.
- **Desempenho:** índices `(user_id, date)` e `(user_id, category_id)`; sync paginado em lotes para não estourar memória.
- **Compatibilidade com o front:** `/transactional` e o campo `category` string mudam de forma; manter alias até a migração do front.
- **Testes `*IT` locais** costumam falhar por Ryuk/timeout; o CI é a validação confiável.

**Perguntas em aberto (com recomendação)**

| # | Pergunta | Recomendação | Bloqueia |
|---|---|---|---|
| Q1 | Lançamento manual exige conta? | Não: `account_id` nulo, `user_id` direto na transação; "contas manuais" ficam para outra fase | C1 (merge) |
| Q2 | Seed do mapa Pluggy -> Category e lista de categorias padrão: quem define? | PM propõe lista com ~15 padrão (despesa e receita) e mapa pelas categorias Pluggy mais comuns na issue #70; revisar no PR da C1 | C1 (merge) |
| Q3 | Remover a coluna `category` texto na mesma V9 ou em V posterior? | Posterior (V12): primeiro backfill e código novo, depois drop, permitindo rollback da aplicação | C1 |
| Q4 | Ao desconectar um item (ou excluir a conta), apagar as transações importadas imediatamente? | Desconexão de item: manter histórico, só parar de sincronizar (conta `active = false`); exclusão de conta: apagar tudo só após a carência | A1, A3, B3 |
| Q5 | Permitir cancelar a exclusão durante a carência? | Não nesta fase (login bloqueado); suporte manual pelo operador; reavaliar | B2 |
| Q6 | Quando remover `/transactional`? | Manter deprecado até o front migrar; remover em fase posterior | C6 |
| Q7 | ADMIN pode excluir conta de outro usuário? | Sim (suporte), mas sem acesso a dados financeiros; mesma carência e auditoria | B2 |
| Q8 | Limite para data futura em lançamento manual | Até 1 ano à frente; passado sem limite | C3 |
| Q9 | Faixa de valor (#95) compara valor com sinal ou absoluto? | Absoluto (usuário pensa em "gastos entre 50 e 100"), com `type` para distinguir | C4 |
| Q10 | Mapeamento das issues #62 a #68 | Confirmar com `gh issue view`; a spec foi montada por tema e pode haver item a mais ou a menos | todos |
| Q11 | Número real da última migration na `main` (V7 ou V8) | Confirmar antes de reservar; renumerar V9..V11 se preciso | onda 1 |
| Q12 | `DELETE /users/{id}` (hard delete atual) | Substituir pelo fluxo de exclusão com carência, sem hard delete exposto | B2 |
