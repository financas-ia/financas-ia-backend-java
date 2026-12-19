# Migrations com Flyway e Row Level Security (RLS)

**Status:** Aprovado (2026-12-17)
**Issue:** #54 (Flyway), #59 (Testcontainers), #61 (política de autorização). Issues novas sugeridas na seção "Issues".

> **Nota de renumeração (2026-12-19), vinda de `docs/specs/fase-1-seguranca-infra.md`:**
> - Com `out-of-order=false`, o número da migration segue a ordem real de merge. A trilha de auth mergeia antes do bloco I a migration da tabela `auth_attempts` (limitador de força bruta), que passa a ser a **V4**. As migrations do bloco I passam a ser **V5** (`rls_financial_tables`) e **V6** (`rls_users_and_auth_tables`). Onde este texto dizia V4/V5 para o bloco I, leia V5/V6. A V3 (já mergeada) cita "V4/V5" num comentário; migration mergeada é imutável, então esse comentário fica como está.
> - Regra geral: quem mergear primeiro fica com o número menor. Se a ordem de merge mudar, o dev renumera a migration ainda não mergeada antes do merge (permitido: ela não está na `main`).
> - A `auth_attempts` é uma 11ª tabela com RLS ligado já na V4, **sem dono-usuário**: tem policy só `TO financas_system` e nenhum grant nem policy para `financas_app`. Os testes da Tarefa 12 (guarda de RLS e isolamento) a incluem.
> - Referências a "ADR-008" neste documento são a **ADR-010** no repositório (`docs/adr/010-migrations-flyway-e-row-level-security.md`; o 008 do repo é a ADR do Pluggy). Os textos abaixo já usam 010.
> - Lista fixa de chamadores de `SystemContext` (Tarefa 8): além das classes ali citadas, ela inclui `AuthAttemptService` (reason `auth:rate-limit`), `AuthAttemptCleanupJob` (`job:auth-attempts-cleanup`, ambos da trilha de auth) e, depois, `RefreshTokenCleanupJob` (`job:refresh-token-cleanup`). Quem mergear depois do teste de arquitetura existir acrescenta a classe à lista; se o limitador mergear antes do teste, o bloco J já a inclui ao criar a lista.

## Objetivo

1. Passar a versionar o schema do banco com migrations `.sql` (Flyway), sem `ddl-auto=create-drop`, e fixar a regra de que toda mudança futura de schema entra por migration nova.
2. Adicionar isolamento por usuário **no próprio PostgreSQL** (Row Level Security), de modo que, mesmo com um bug de query ou de autorização na aplicação, o usuário A não leia nem grave dados do usuário B.
3. Complementar o RLS com defesa em camadas na aplicação: toda query de dado financeiro filtra pelo usuário autenticado, e o `userId` deixa de vir do cliente.
4. Registrar a decisão em ADR (nova ADR-010 e ajustes nas existentes).

## Contexto atual

Conferido no código de `fix/fase-0-bloco-e` (Fase 0 concluída, PRs #83 a #89).

**Schema e ambiente**
- `application.properties:10`: `ddl-auto=create-drop`; `defer-datasource-initialization=true`; `show-sql=true`. Não há Flyway/Liquibase no `pom.xml`.
- A aplicação conecta com `DB_USER`/`DB_PASS`, que no `docker-compose.yml` são também `POSTGRES_USER`/`POSTGRES_PASSWORD`: ou seja, **o app roda hoje como superusuário** do Postgres. Superusuário (e dono da tabela) ignora RLS; sem trocar o papel de conexão, RLS não tem efeito nenhum.
- `docker-compose.yml`: healthcheck com typo (`pg_isready - U`, deveria ser `-U`) e `api` com `depends_on: db: condition: service_started`; com migrations no boot precisa ser `service_healthy`.
- `application-test.properties`: H2 `MODE=PostgreSQL`, `ddl-auto=create-drop`, dialeto H2. Usado por `FinancasApplicationTests` e pelos `@DataJpaTest` (`IaRepositoryTest`, `BudgetRepositoryTest`, `TransactionsRepositoryTest`, `BudgetServiceTransactionTest`). Não há Testcontainers no `pom.xml`.
- `ci.yml`: `./mvnw clean verify` em PRs para `main`, sem Postgres (usa H2), sem segredos de banco.

**Tabelas (entidades JPA)**

| Tabela | Entidade | Dono (coluna) | Observação |
|---|---|---|---|
| `users` | `User` | `id` | `email` e `cpf` únicos; `role` (USER/ADMIN) |
| `refresh_tokens` | `RefreshToken` | `user_id` | consultada por token (`existsByTokenAndValidTrue`) antes de haver usuário |
| `password_recovery` | `PasswordRecovery` | `user_id` | consultada por token (`findByTokenAndValidTrue`), sem usuário autenticado |
| `two_factor_codes` | `TwoFactorCode` | `user_id` | ID `Long` identity; coluna `expiration_time` |
| `tb_items` | `Item` | `users_id` | `pluggy_item_id`; index `idx_items_users_id` |
| `account` | `AccountEntity` | via `item_id` -> `tb_items.users_id` | colunas `created_at`/`updated_at` (nomes de campo em snake_case); index `idx_account_item_id` |
| `tb_transactions` | `Transactions` | via `account_id` -> `account` -> `tb_items` | indexes `idx_transaction_account_id`, `idx_transaction_date`; tabela maior do sistema |
| `budget` | `Budget` | `users_id` | `uk_budget_user_month (users_id, month_year)` (bloco E) |
| `forecast` | `Forecast` | via `budget_id` -> `budget.users_id` | sem `@EntityListeners(AuditingEntityListener)` mas com `@CreatedDate` e `created_at NOT NULL`: insert falharia hoje (bug latente, ver Riscos) |
| `tb_ia` | `Ia` | `user_id` | |

**Acessos sem usuário autenticado (precisam de decisão no desenho de RLS)**
- `SecurityFilter` e `PreAuthTokenFilter` carregam o usuário **por e-mail** (o JWT tem o e-mail como subject, não o id) via `AuthorizationService.loadUserByUsername`, antes de existir `SecurityContext`.
- `AuthService.login`, `refreshToken`, `forgorPassword`, `resetPassword` e `POST /users` (cadastro) são públicos. `refreshToken` e `resetPassword` buscam por token de linha de `refresh_tokens`/`password_recovery`.
- `WebhookController`/`PluggyController.update` (`/pluggy/webhook`) é público, autenticado por segredo; `PluggyService.update` busca `Item` por `pluggyItemId` e grava contas/transações.
- `BudgetService.createBudget` (mensal) e `updateBudget` (diário) são `@Scheduled`, varrem **todos** os usuários (`UserRepository.find/findAllIds`) e agregam transações de todos (`calculateMedia`, `sumExpensesByUser`) em lotes por `TransactionTemplate`.
- `UserService.findAllUsers` (ADMIN), `getUserById`/`updateUser`/`deleteUser` (dono ou ADMIN via `validateUser`).
- `UserService` **não** usa `validateUserAndDefineUserId` (a premissa do pedido estava um pouco desatualizada). Os usos reais são três: `BudgetService.defineBudget` (`data.id()`), `BudgetService.findBudgets` (`data.userId()`) e `TransactionsService.findAllTransactions` (`filter.userId()`).

**Pontos de autorização que contradizem a política "só o dono, ADMIN não"**
- `AccountService.findById(id, user)` usa `validateUser` (dono **ou ADMIN**) com `id` de usuário vindo da URL (`GET /account/{id}`).
- `AccountController.findAllAccounts` (`GET /account`, `@PreAuthorize ADMIN`) devolve **todas** as contas do sistema (`accountRepository.findAll`).
- Os três usos de `validateUserAndDefineUserId` acima deixam ADMIN consultar dados de qualquer usuário.

Referências: `CLAUDE.md`, `docs/adr/001` (aponta Flyway como débito), `docs/adr/003` (Python sem acesso ao banco), `docs/adr/004`, `docs/adr/006` (seed via migration, isolamento por usuário), `docs/specs/fase-0-estabilizacao.md` (decisão H2 x Testcontainers, `uk_budget_user_month` para registrar na #54).

## Histórias de usuário

- Como usuário final, quero que nenhum outro usuário, nem um ADMIN, consiga ler ou alterar meus dados financeiros, mesmo se houver um bug na API (LGPD, dados sensíveis).
- Como desenvolvedor, quero evoluir o schema só por migrations versionadas e revisáveis no PR, para reproduzir qualquer ambiente e não perder dados em deploy.
- Como administrador, quero continuar listando e gerenciando usuários (`/users`) sem enxergar dados financeiros deles.
- Como operador, quero que webhook, jobs e login continuem funcionando, com um caminho explícito, restrito e auditável para operações sem usuário logado.
- Como desenvolvedor, quero testes automatizados que provem o isolamento contra um PostgreSQL de verdade.

## Abordagem recomendada

### 1. Migrations (Flyway)

- Dependências: starter do Flyway do Boot 4 (`spring-boot-starter-flyway`) e `flyway-database-postgresql` (o `dev` confirma os artefatos no BOM do Boot 4.0.7).
- Local: `src/main/resources/db/migration`. Nome: `V<N>__<descricao_em_snake_case>.sql`, inteiros sequenciais (`V1__baseline.sql`, `V2__...`). Sem repeatable (`R__`) para policies: policy também é versionada. Em conflito de número entre PRs, quem mergeia depois renumera antes do merge.
- Config: `spring.flyway.enabled=true`, `spring.flyway.locations=classpath:db/migration`, `spring.flyway.clean-disabled=true`, `spring.flyway.out-of-order=false`, `validate-on-migrate=true` (default). `spring.jpa.hibernate.ddl-auto=validate` (e remover `defer-datasource-initialization`). `show-sql` sai do default (liga por profile).
- **Regra permanente:** migration já mergeada em `main` nunca é editada. Correção = migration nova. O CI reprova PR que modifique, apague ou renomeie arquivo existente em `db/migration` (passo `git diff --name-status origin/main...HEAD -- src/main/resources/db/migration` aceitando só `A`).
- **`V1__baseline.sql`:** reproduz exatamente o schema atual das 10 tabelas. Método: com um Postgres 15 vazio, gerar o DDL do Hibernate (`jakarta.persistence.schema-generation.scripts.action=create` + `create-target`) a partir das entidades, revisar à mão, dar nomes explícitos às constraints (`uk_users_email`, `uk_users_cpf`, FKs `fk_<tabela>_<coluna>`), e incluir: PKs, FKs, `NOT NULL`, `uk_budget_user_month UNIQUE (users_id, month_year)` (registro pendente da Fase 0/#48), indexes `idx_account_item_id`, `idx_transaction_account_id`, `idx_transaction_date`, `idx_items_users_id`. Tipos esperados no Hibernate 7/PG: `Instant`/`OffsetDateTime` -> `timestamp(6) with time zone`, `BigDecimal` -> `numeric(38,2)`, `UUID` -> `uuid`, `String` -> `varchar(255)`, `RoleUser` (`EnumType.STRING`) -> `varchar(255)`, `TwoFactorCode.id` -> `bigint generated by default as identity`. O baseline **não** corrige bugs (ex.: `Forecast`); só espelha. A prova de fidelidade é automática: o IT sobe o Postgres, roda o Flyway e o Hibernate com `ddl-auto=validate` (qualquer divergência de coluna/tipo reprova).
- **Ambientes já existentes:** como `create-drop` apaga o schema ao encerrar, não há dado a preservar em dev. Em qualquer banco que já tenha o schema, usar `spring.flyway.baseline-on-migrate=true` + `baseline-version=1` uma única vez (documentar no runbook; padrão desligado).

### 2. Papéis do banco

| Papel | Tipo | Uso | Atributos |
|---|---|---|---|
| `financas_migrator` (credenciais `DB_USER`/`DB_PASS`) | LOGIN | só Flyway; **dono** de todas as tabelas/funções | sem `SUPERUSER` em produção; em dev local é o `POSTGRES_USER` do compose |
| `financas_app` (novas `DB_APP_USER`/`DB_APP_PASS`) | LOGIN | pool principal da aplicação (requests HTTP) | `NOSUPERUSER NOBYPASSRLS`, **não é dono**; só `GRANT` de DML nas tabelas necessárias; sem `TRUNCATE`, sem DDL |
| `financas_system` | NOLOGIN (grupo) | operações sem usuário (jobs, login, webhook lookup, cadastro) | sem `BYPASSRLS`; ganha acesso por **policies explícitas `TO financas_system`**; `financas_app` é membro com `NOINHERIT` e só assume o papel via `SET LOCAL ROLE` |

- Dono da tabela ignora RLS; por isso o app **não** é dono, e **não** se usa `FORCE ROW LEVEL SECURITY` (ele quebraria migrations de dados do `financas_migrator`). O risco "alguém configura o app com o usuário dono/superuser e o RLS vira no-op silencioso" é coberto por um *startup guard* (Tarefa 12) que derruba o boot se o papel de conexão for superuser, tiver `rolbypassrls` ou for dono de tabelas.
- Criação dos papéis: migrations **não** carregam senha. `financas_system` (NOLOGIN, sem segredo) é criado em migration idempotente (`DO $$ ... IF NOT EXISTS ...`). Os papéis LOGIN (`financas_migrator`, `financas_app`) são criados fora do Flyway: script de init do compose (`docker/postgres/init/01-roles.sh`, lê `DB_APP_USER`/`DB_APP_PASS` do ambiente do container) para dev/CI local, e pela infraestrutura em produção. As migrations assumem a existência deles e falham rápido (`GRANT` em papel inexistente) se faltarem.
- Aviso honesto: como o `financas_app` pode fazer `SET LOCAL ROLE financas_system`, o desenho protege contra **bugs de código/IDOR/query esquecida** (o objetivo), não contra execução arbitrária de SQL com as credenciais do app (SQL injection total, RCE). Para esse nível, a evolução é um segundo pool com credencial própria só para `financas_system` (ver pergunta 2).

### 3. Como o usuário chega ao banco (por transação, fail-closed)

- Mecanismo escolhido: um `JpaTransactionManager` customizado (`RlsJpaTransactionManager`, bean próprio que substitui o autoconfigurado) que, no `doBegin` de **cada transação nova**, executa na mesma conexão da transação (`Session.doWork`): `SELECT set_config('app.current_user_id', ?, true), set_config('app.current_role', ?, true), set_config('application_name', ?, true)` e, no contexto de sistema, `SET LOCAL ROLE financas_system`. `set_config(..., true)` e `SET LOCAL` são **locais à transação**: o Postgres os desfaz no commit/rollback, então não vazam para a próxima requisição que reutiliza a conexão do Hikari. Nunca usar `SET` de sessão.
- De onde vem o contexto (`DbContext`, ThreadLocal próprio):
  1. override explícito `SystemContext.run(reason, ...)` (papel de sistema) ou `UserContext.runAs(userId, ...)` (age como um usuário, sem privilégio de sistema);
  2. senão, o `SecurityContext`: principal `User` -> `current_user_id = user.getId()`; `current_role = 'ADMIN'` somente se a `Authentication` tiver `ROLE_ADMIN` (usar as authorities da autenticação, não `user.getRole()`: o principal do pre-auth token é um `User` ADMIN com só `ROLE_PRE_AUTH`);
  3. senão, **nada** é definido. `app.current_user_id()` devolve `NULL` e toda policy resolve para falso: zero linhas, nenhuma gravação. Falhar fechado é o comportamento padrão (thread de `@Async`, código novo esquecido, etc.).
- Alternativas rejeitadas: (a) `connectionInitSql`/`SET` de sessão no Hikari: estático e propenso a vazamento; (b) `MultiTenantConnectionProvider` do Hibernate: o tenant é fixado na abertura da `Session` (e o OSIV abre antes de saber se é contexto de sistema), além de usar `SET` de sessão com reset na devolução; (c) `DataSource` wrapper: não conhece fronteira de transação; (d) aspecto `@Around` em services: ordem frágil em relação ao `@Transactional` e não cobre `TransactionTemplate`.
- Efeitos colaterais a tratar: `spring.jpa.open-in-view=false` (lazy loading fora de transação rodaria sem contexto e devolveria vazio/erro; os services já montam DTO dentro de `@Transactional`); transação aninhada/`REQUIRED` não chama `doBegin` de novo (herda o contexto da externa, o que é desejado); nenhuma query deve rodar fora de transação (repositórios Spring Data já são transacionais; um teste garante).
- Auditoria: todo uso de `SystemContext` loga `INFO` (job/webhook) ou `DEBUG` (lookup de autenticação por requisição) com `reason`, e grava o `reason` em `application_name` local à transação (visível em `pg_stat_activity` e no log do Postgres com `%a`). Um teste de arquitetura (varredura de código) restringe os chamadores de `SystemContext` a uma lista fixa de classes (abaixo); incluir classe nova na lista exige alterar o teste, ou seja, passar por revisão.

### 4. Quem opera como quê

| Operação | Contexto | Justificativa |
|---|---|---|
| Requests autenticados (`/transactional`, `/budget`, `/account`, `/pluggy/save-item`, ia) | usuário (`financas_app`, `current_user_id`) | RLS por dono |
| `POST /auth/verify-2fa` | usuário (principal vem do pre-auth token) | acessa só `two_factor_codes`/`refresh_tokens` do próprio |
| Carga do usuário por e-mail (`AuthorizationService.loadUserByUsername`; `SecurityFilter`, `PreAuthTokenFilter`, `login`) | sistema, `reason=auth:load-user`, transação `readOnly` | não há `user_id` antes da autenticação (circularidade); método estreito: só `findByEmail` |
| `AuthService.login`, `refreshToken`, `forgorPassword`, `resetPassword` | sistema, `reason=auth:*` | entram por e-mail/token, sem usuário |
| `POST /users` (cadastro) e verificação de unicidade de CPF/e-mail | sistema, `reason=user:register`/`user:uniqueness` | usuário ainda não existe; unicidade precisa enxergar todos (sob RLS `existsByEmail` só veria a própria linha; a constraint única do banco continua valendo e vira 409) |
| `/users` (listar, ver, editar, apagar) por ADMIN | usuário ADMIN: policy de `users` com `app.is_admin()` | menor privilégio: ADMIN ganha só a tabela `users`, nada financeiro |
| `/users/{id}` pelo dono | usuário | policy `id = current_user_id` |
| Webhook `/pluggy/webhook` | **dois passos**: (1) sistema, `reason=webhook:resolve-item`, só `SELECT` do `Item` por `pluggyItemId` para obter `itemId` e `userId`; (2) `UserContext.runAs(userId)` com o papel `financas_app` para atualizar contas/transações/item | um bug no processamento do webhook não consegue gravar em dados de outro usuário (o `WITH CHECK` barra) |
| Jobs `@Scheduled` `createBudget` e `updateBudget` | sistema, `reason=job:budget-monthly`/`job:budget-daily` | agregação entre usuários por natureza |
| Limitador de tentativas de auth (`AuthAttemptService`, `AuthAttemptCleanupJob`; tabela `auth_attempts`, Fase 1) | sistema, `reason=auth:rate-limit` / `job:auth-attempts-cleanup` | a tabela não pertence a um usuário e é chamada antes da autenticação; só `financas_system` tem acesso |

### 5. Policies por tabela

Funções auxiliares (migration própria, schema `app`, dono `financas_migrator`):

```sql
CREATE SCHEMA IF NOT EXISTS app;
CREATE FUNCTION app.current_user_id() RETURNS uuid LANGUAGE sql STABLE
  AS $$ SELECT NULLIF(current_setting('app.current_user_id', true), '')::uuid $$;
CREATE FUNCTION app.is_admin() RETURNS boolean LANGUAGE sql STABLE
  AS $$ SELECT COALESCE(current_setting('app.current_role', true), '') = 'ADMIN' $$;
GRANT USAGE ON SCHEMA app TO financas_app, financas_system;
```

Nas policies, chamar `(SELECT app.current_user_id())` (avaliado uma vez por query, não por linha).

| Tabela | Policy para `financas_app` (`USING` = `WITH CHECK`) | Policy para `financas_system` |
|---|---|---|
| `tb_items` | `users_id = (SELECT app.current_user_id())` | `USING (true) WITH CHECK (true)` |
| `account` | `EXISTS (SELECT 1 FROM tb_items i WHERE i.id = account.item_id AND i.users_id = (SELECT app.current_user_id()))` | idem |
| `tb_transactions` | `EXISTS (SELECT 1 FROM account a JOIN tb_items i ON i.id = a.item_id WHERE a.id = tb_transactions.account_id AND i.users_id = (SELECT app.current_user_id()))` | idem |
| `budget` | `users_id = (SELECT app.current_user_id())` | idem |
| `forecast` | `EXISTS (SELECT 1 FROM budget b WHERE b.id = forecast.budget_id AND b.users_id = (SELECT app.current_user_id()))` | idem |
| `tb_ia` | `user_id = (SELECT app.current_user_id())` | idem |
| `refresh_tokens`, `password_recovery`, `two_factor_codes` | `user_id = (SELECT app.current_user_id())` | idem |
| `users` | `SELECT`/`UPDATE`/`DELETE`: `id = (SELECT app.current_user_id()) OR (SELECT app.is_admin())`; `UPDATE ... WITH CHECK` igual; **sem policy de `INSERT`** para o app (cadastro só pelo sistema) | idem |
| `auth_attempts` (V4, Fase 1) | **nenhuma policy e nenhum grant** para `financas_app` | `USING (true) WITH CHECK (true)`; grant `SELECT, INSERT, UPDATE, DELETE` só a `financas_system` |

Detalhes:
- `ENABLE ROW LEVEL SECURITY` em todas as tabelas acima; sem `FORCE` (ver Papéis). `forecast`, `tb_transactions` e `account` usam `EXISTS` na cadeia de FKs para não exigir mudança de entidade; com os indexes existentes (`idx_account_item_id`, `idx_transaction_account_id`, `idx_items_users_id`) o planner resolve como semi-join. Só se o `EXPLAIN` do IT/benchmark mostrar custo relevante, abrir migration futura que denormalize `users_id` em `account` e `tb_transactions` (mudança de entidade + backfill), não agora.
- `GRANT` explícito por tabela: `financas_app` recebe DML mínimo (em `users`: `SELECT, UPDATE, DELETE`, sem `INSERT`); `financas_system` recebe o necessário às operações acima. Sem `ALTER DEFAULT PRIVILEGES`: tabela nova **exige** `GRANT` + `ENABLE RLS` + policies na mesma migration. Um IT-guarda reprova qualquer tabela do schema `public` (exceto `flyway_schema_history`) sem `relrowsecurity = true`.
- `flyway_schema_history`: sem `GRANT` para o app.
- `ON DELETE CASCADE` das FKs não é tocado aqui. Observação: o `DELETE FROM users` de um ADMIN hoje falharia por FK se o usuário tiver itens/budgets (a FK é verificada fora do RLS e não tem cascade). É o comportamento atual; decisão de apagar dados financeiros (LGPD) fica numa issue própria (pergunta 5).
- Hardening opcional futuro: `GRANT UPDATE` por coluna em `users` (sem `role`) para impedir escalada de papel via bug; exige `@DynamicUpdate` na entidade. Fora do escopo.

### 6. Defesa em camadas na aplicação

Recomendação: **RLS + filtro explícito na aplicação, sem `@Filter` do Hibernate.**
- RLS é a rede de segurança: pega o que a aplicação esquecer, inclusive `findById`, SQL nativo e queries novas.
- Filtro explícito no repositório/Specification (já usado em `findByUserIdAndTransactionId`, `BudgetSpec.hasUserId`, `TransactionSpec.hasUserId`) dá a semântica de produto (404 para recurso de outro usuário), tem custo baixo e roda também em H2 nos testes unitários.
- `@Filter` do Hibernate foi avaliado e **não** compensa: só atua em HQL/Criteria, **não** em `findById`/`EntityManager.find` nem em SQL nativo, exige habilitar por `Session` (frágil com OSIV desligado e `TransactionTemplate`) e é uma terceira fonte de verdade que duplicaria o RLS com cobertura pior.
- Mudanças: remover `AuthService.validateUserAndDefineUserId` e o `userId` vindo do cliente (`TransactionsFilterDTO.userId`, `BudgetFilterDTO.userId`, `DefineBudgetDTO.id`); `BudgetService` e `TransactionsService` passam a usar sempre `user.getId()`. `AccountService`: `GET /account/{id}` (dono ou ADMIN por id de usuário) vira `GET /account` do próprio usuário (contas do usuário autenticado) e o `GET /account` ADMIN que lista tudo é removido (com RLS ele só devolveria as contas do próprio ADMIN, o que seria enganoso). `validateUser` permanece apenas para `/users`.

### 7. Testes e CI

- H2 não tem RLS nem `set_config`/`CREATE POLICY`. Decisão: o profile `test` (H2, `create-drop`) continua para testes unitários e `@DataJpaTest` existentes, **com Flyway desabilitado** (`spring.flyway.enabled=false`). Novos testes de integração (`*IT`) usam Testcontainers PostgreSQL (mesma versão do compose, 15), com Flyway + `ddl-auto=validate` + pool conectando como `financas_app`. O risco de o H2/`create-drop` divergir das migrations é fechado pelo `SchemaMigrationIT`, que roda sempre.
- ITs rodam pelo `maven-failsafe-plugin` (`./mvnw clean verify`); `./mvnw test` continua rápido e sem Docker, como pede a convenção de testes direcionados. O runner `ubuntu-latest` do GitHub já tem Docker; sem Docker local, os ITs são pulados (`@Testcontainers(disabledWithoutDocker = true)`) e o CI não pode pular (falha se o Docker estiver ausente, via variável `CI`).
- Credenciais dos ITs são geradas no teste/init script do container; nenhum segredo novo no CI.

### 8. Variáveis de ambiente (regra do CLAUDE.md)

| Variável | Uso | `.env.example` | `application.properties` | `docker-compose.yml` | `ci.yml` |
|---|---|---|---|---|---|
| `DB_USER`, `DB_PASS` | passam a ser o **dono/migrator** (Flyway); no compose seguem como `POSTGRES_USER`/`POSTGRES_PASSWORD` | já existem | `spring.flyway.user/password=${DB_USER}/${DB_PASS}` | já existem | não precisa (testes H2/Testcontainers) |
| `DB_APP_USER`, `DB_APP_PASS` | login do papel `financas_app` (pool da aplicação) | chaves vazias novas | `spring.datasource.username/password=${DB_APP_USER}/${DB_APP_PASS}` | serviço `db` (para o script de init) e `api` | só valores fictícios no `application-test.properties` |
| `DB_URL` | usado por `datasource` e `flyway` (mesmo banco) | já existe | `spring.flyway.url=${DB_URL}` | já existe | n/a |

O `docker-compose.yml` ainda monta o script de init em `/docker-entrypoint-initdb.d/` (só roda em volume novo: dev precisa recriar `pg_data` uma vez), corrige o healthcheck e usa `depends_on: service_healthy`.

## Escopo

### Entra
- Flyway + `V1__baseline.sql` fiel + `ddl-auto=validate` + regra de migrations imutáveis no CI.
- Papéis `financas_migrator`/`financas_app`/`financas_system`, script de init no compose, variáveis novas.
- `RlsJpaTransactionManager`, `DbContext`, `SystemContext`, `UserContext.runAs`, startup guard.
- RLS (`ENABLE` + policies + grants) nas 10 tabelas.
- Refatoração de auth/webhook/jobs/cadastro para o contexto correto.
- Remoção do `userId` vindo do cliente e do acesso de ADMIN a dados financeiros (fecha #61).
- Testcontainers PostgreSQL e ITs de isolamento; failsafe e ajuste do `ci.yml`.
- ADR-010 e ajustes nas ADR-001, 003, 004, 006, 007; atualização do `CLAUDE.md`.

### Fora
- Mudar o subject do JWT de e-mail para id (reduziria a carga do usuário em contexto de sistema; fica como melhoria opcional).
- Segundo pool/credencial separada para o papel de sistema (evolução, pergunta 2).
- Denormalizar `users_id` em `account`/`tb_transactions` (só se `EXPLAIN` indicar custo).
- `GRANT UPDATE` por coluna em `users`; criptografia de colunas; auditoria em tabela (`pgaudit`).
- Corrigir `Forecast` (listener de auditoria), `ON DELETE CASCADE`/exclusão LGPD, 2FA (#69, #50), ShedLock, rate limit.
- Dados de seed de categorias (ADR-006): apenas a regra para a futura tabela (ADR).
- Migrar os `@DataJpaTest` existentes de H2 para Testcontainers (parte restante da #59).

## Regras de negócio

- **Isolamento:** um usuário só enxerga e grava linhas em que ele é o dono (direto ou pela cadeia de FKs). Recurso de outro usuário: a aplicação responde 404 (o RLS faz a linha "não existir"); nunca 403 para dado financeiro.
- **ADMIN:** pode listar, ver, editar e apagar `users` (policy `is_admin`), com os mesmos 403/404 de hoje via `validateUser`. Não acessa contas, transações, budgets, itens, ia nem tokens de ninguém, inclusive de outros usuários (retorna 404/lista vazia).
- **Entrada:** nenhum identificador de dono vem do cliente em rotas financeiras (query, body ou path). `GET /account` lista as contas do usuário autenticado.
- **Contexto de sistema:** só nas operações da tabela "Quem opera como quê", sempre com `reason`, nunca por padrão, nunca exposto a rota de usuário. Sem contexto, o banco devolve zero linhas.
- **Migrations:** toda mudança de schema (inclusive policies e grants) é uma migration nova; tabela nova nasce com `ENABLE ROW LEVEL SECURITY`, policies e grants; nenhuma edição de migration aplicada; `ddl-auto` nunca altera schema fora dos testes H2. O número segue a ordem real de merge (nota de renumeração no topo).
- **Erros:** violação de `WITH CHECK` (`new row violates row-level security policy`) é bug de código: chega como `DataIntegrityViolation`/`DataAccessException`, vira 500 genérico (sem vazar SQL) e é logada com `ERROR`; não deve ocorrer em fluxo válido.
- **Dinheiro/fuso:** nenhuma regra muda (BigDecimal, `America/Sao_Paulo`).
- **Segurança:** nenhum segredo em migration ou no repositório; senhas dos papéis só por ambiente.

## Plano de tarefas

Ordem e blocos (cada bloco = um PR; cada PR passa `./mvnw clean verify`):

```
Bloco F (Flyway) --> Bloco H (contexto de banco) --> Bloco J (adoção do contexto) --> Bloco I (liga o RLS) --> Bloco K (guard, docs)
Bloco G (autorização na aplicação) pode ir em paralelo a F/H (não depende do banco)
```
G e F/H são independentes; J exige H; I exige F, H, J e G; K exige I. Habilitar o RLS (I) só depois de J é o que impede quebrar login/jobs/webhook.

| Bloco | Tarefas | Issues |
|---|---|---|
| F. Flyway e baseline | 1, 2, 3, 4 | fecha #54; inicia #59 |
| G. Autorização na aplicação | 5, 6 | fecha #61 junto com I (ver Issues) |
| H. Contexto de banco | 7 | nova issue |
| J. Adoção do contexto | 8, 9, 10 | nova issue |
| I. Liga o RLS | 11, 12 | nova issue (épico RLS) |
| K. Guard, ADRs e docs | 13 | nova issue |

### Tarefa 1 — ADRs e convenção (Bloco F)
- Arquivos/camadas: criar `docs/adr/010-migrations-flyway-e-row-level-security.md` com o texto da seção "ADRs"; aplicar as alterações em `docs/adr/001`, `003`, `004`, `006`, `007`; atualizar `CLAUDE.md` (Stack, Comandos, Padrões obrigatórios, Cuidados conhecidos) conforme a seção "ADRs".
- Critérios de aceite:
  - Dado o repositório, quando listo `docs/adr/`, então existe `010-...md` com Status "Aceito" e o `CLAUDE.md` cita "ADR-001 a ADR-010".
  - Dado o `CLAUDE.md`, quando leio "Padrões obrigatórios", então há a regra de migrations imutáveis e de tabela nova com RLS.
  - Dado `docs/adr/001`, então o item "ddl-auto=create-drop" está marcado como resolvido pela ADR-010.

### Tarefa 2 — Flyway, `V1__baseline.sql` e `ddl-auto=validate` (Bloco F)
- Arquivos/camadas: `pom.xml` (Flyway), `application.properties` (props Flyway, `ddl-auto=validate`, remover `defer-datasource-initialization`, `show-sql` por profile), `src/main/resources/db/migration/V1__baseline.sql`, `application-test.properties` (`spring.flyway.enabled=false`, mantém `create-drop` do H2).
- Critérios de aceite:
  - Dado um Postgres 15 vazio, quando a aplicação sobe com `DB_USER` dono, então o Flyway aplica `V1` e a aplicação inicia com `ddl-auto=validate` sem erro.
  - Dado o schema criado pelo `V1`, quando comparo com o gerado pelo Hibernate das entidades, então tabelas, colunas, tipos, `NOT NULL`, FKs e indexes coincidem, e `uk_budget_user_month` existe (teste no Tarefa 4).
  - Dado `FinancasApplicationTests` e os `@DataJpaTest`, quando rodo com H2, então continuam verdes com Flyway desligado.
  - Dado `spring.flyway.clean-disabled`, então é `true`.

### Tarefa 3 — Papéis do banco, compose e variáveis (Bloco F)
- Arquivos/camadas: `docker/postgres/init/01-roles.sh` (cria `financas_app` LOGIN `NOBYPASSRLS` com `DB_APP_PASS`), `V2__roles_and_grants.sql` (cria `financas_system` NOLOGIN idempotente; `GRANT` de DML mínimo a `financas_app` e `financas_system`; `GRANT financas_system TO financas_app` com `NOINHERIT`/`SET`; `REVOKE` de `PUBLIC`), `docker-compose.yml` (init, healthcheck `-U`, `service_healthy`, `DB_APP_*`), `.env.example`, `application.properties` (datasource com `DB_APP_*`, flyway com `DB_*`), `application-test.properties` (valores fictícios).
- Critérios de aceite:
  - Dado `docker compose up` em volume novo, quando a API sobe, então Flyway roda como dono e o pool conecta como `financas_app` (`SELECT current_user` devolve `financas_app` pelo pool).
  - Dado o papel `financas_app`, quando consulto `pg_roles`, então `rolsuper = false` e `rolbypassrls = false`, e ele não é dono de nenhuma tabela.
  - Dado `financas_app`, quando tenta `ALTER TABLE users DISABLE ROW LEVEL SECURITY` ou `DROP TABLE`, então recebe erro de permissão.
  - Dado o `db` do compose, então o healthcheck usa `pg_isready -U` e `api` espera `service_healthy`.

### Tarefa 4 — Testcontainers, `SchemaMigrationIT` e CI (Bloco F)
- Arquivos/camadas: `pom.xml` (Testcontainers PostgreSQL + `spring-boot-testcontainers`, `maven-failsafe-plugin`), `src/test/java/.../support/PostgresIT` (base: container `postgres:15` com init script de papéis, Flyway como dono, datasource como `financas_app`), `SchemaMigrationIT`, `.github/workflows/ci.yml` (garantir Docker; passo que reprova edição/remoção de migrations existentes; `CI=true`).
- Critérios de aceite:
  - Dado o container, quando o IT roda `Flyway.migrate()` e sobe o contexto JPA com `ddl-auto=validate`, então não há divergência entre migrations e entidades.
  - Dado um PR que altera `V1__baseline.sql`, quando o CI roda, então o passo de imutabilidade falha; dado um PR que só adiciona `V<N>`, então passa.
  - Dado `./mvnw test`, então nenhum IT roda e nenhum Docker é necessário.
  - Dado `./mvnw clean verify` no CI, então os ITs rodam e o job passa sem segredos novos.

### Tarefa 5 — Remover `userId` do cliente e acesso de ADMIN a dados financeiros (Bloco G)
- Arquivos/camadas: `auth/service/AuthService` (remover `validateUserAndDefineUserId`), `pluggy/service/BudgetService` (`defineBudget`, `findBudgets`), `pluggy/service/TransactionsService.findAllTransactions`, DTOs `TransactionsFilterDTO`, `BudgetFilterDTO`, `DefineBudgetDTO` (remover o campo de usuário), controllers (Swagger), testes existentes.
- Critérios de aceite:
  - Dado o usuário A autenticado, quando chama `GET /transactional` com `userId=B` (parâmetro legado), então só recebe transações de A (parâmetro ignorado/inexistente).
  - Dado um ADMIN, quando chama `GET /transactional` e `GET /budget`, então só vê os próprios dados.
  - Dado `POST /budget` por A, então grava só no budget de A, sem campo de usuário no body.
  - Dado o código, quando procuro `validateUserAndDefineUserId`, então não existe.

### Tarefa 6 — Contas só do dono (Bloco G)
- Arquivos/camadas: `AccountController` (`GET /account` do próprio usuário, remover `GET /account/{id}` e o `findAllAccounts` ADMIN), `AccountService`, `AccountRepository.findByUser` (usa o id do principal), testes e Swagger.
- Critérios de aceite:
  - Dado A autenticado, quando `GET /account`, então recebe só as contas de A paginadas ou em lista, conforme decidido (padrão do projeto: `Page<DTO>`).
  - Dado um ADMIN, quando `GET /account`, então recebe só as próprias contas.
  - Dado uma chamada a `GET /account/{idDeOutro}`, então 404 (rota removida ou recurso inexistente para o usuário).

### Tarefa 7 — Contexto de banco: `RlsJpaTransactionManager`, `DbContext`, `SystemContext`, `UserContext` (Bloco H)
- Arquivos/camadas: `V3__rls_helper_functions.sql` (schema `app`, `app.current_user_id()`, `app.is_admin()`), `config/db/` (transaction manager, `DbContext`, `SystemContext`, `UserContext`), `spring.jpa.open-in-view=false`, testes IT e unitários.
- Critérios de aceite:
  - Dado uma transação com principal A, quando executo `SELECT current_setting('app.current_user_id')`, então devolve o id de A.
  - Dado a mesma conexão (Hikari `maximum-pool-size=1`), quando a transação de A termina por commit e depois por rollback e abro uma nova sem principal, então `current_setting('app.current_user_id', true)` é vazio e `app.current_user_id()` é `NULL` (sem vazamento).
  - Dado um principal ADMIN com `ROLE_ADMIN`, então `app.is_admin()` é `true`; dado o principal do pre-auth (`ROLE_PRE_AUTH`) de um usuário cujo `role` é ADMIN, então é `false`.
  - Dado `SystemContext.run("x", ...)`, então dentro da transação `current_user = 'financas_system'` e `application_name` contém `x`; fora dela volta a `financas_app`.
  - Dado `UserContext.runAs(B, ...)` em thread sem `SecurityContext`, então `current_user_id` é B e o papel segue `financas_app`.
  - Dado uma thread sem contexto algum, então nenhum GUC é definido (fail-closed) e a transação funciona.
  - Dado transação `REQUIRED` aninhada, então herda o contexto da externa.
  - Dado o contexto Spring, então `TransactionTemplate` e `@Transactional` usam o mesmo gerenciador.

### Tarefa 8 — Autenticação, cadastro e login no contexto de sistema (Bloco J)
- Arquivos/camadas: `auth/service/AuthorizationService.loadUserByUsername` (system, `readOnly`), `AuthService.login/refreshToken/forgorPassword/resetPassword`, `UserService.createUser` (cadastro e verificações de unicidade; `updateUser` usa verificação de unicidade em sistema), `PasswordRecoveryService`/`RefreshTokenService` se necessário; teste de arquitetura com a lista fixa de chamadores de `SystemContext` (que inclui as classes da trilha de auth citadas na nota do topo).
- Critérios de aceite (rodam sem RLS ligado ainda e continuam valendo depois):
  - Dado login com credenciais válidas, quando executo `POST /auth/login`, então 200 com tokens, e a escrita de `refresh_tokens` ocorreu em contexto de sistema.
  - Dado e-mail já usado por outro usuário, quando A faz `PUT /users/{idA}` com esse e-mail, então 409 (não 500 genérico).
  - Dado `POST /users` válido, então 201/200 como hoje e o budget do mês é criado.
  - Dado o teste de arquitetura, quando uma classe fora da lista chama `SystemContext`, então o teste falha.
  - Dado `reason`, então cada uso grava log `INFO`/`DEBUG` com o motivo.

### Tarefa 9 — Webhook em dois passos (Bloco J)
- Arquivos/camadas: `PluggyService.update` (remover `@Transactional` do método externo; passo 1 em `SystemContext` só para obter `itemId`/`userId`; passo 2 em `UserContext.runAs(userId)` chamando `WebhookService`), testes.
- Critérios de aceite:
  - Dado `ITEM_UPDATED` de item do usuário A, quando processado, então contas e transações são gravadas com o contexto `runAs(A)` e nenhum acesso de sistema além do `SELECT` do item.
  - Dado item inexistente, então 404 como hoje.
  - Dado o passo 2, quando uma conta de outro usuário é referenciada, então a gravação é barrada pelo RLS (valida no Tarefa 12).
  - Dado `ITEM_ERROR`, então status do item vira `ERROR` sob `runAs(A)`.

### Tarefa 10 — Jobs de budget em contexto de sistema (Bloco J)
- Arquivos/camadas: `BudgetService.createBudget`/`updateBudget` (envolver o loop em `SystemContext`, mantendo transação por lote), `BudgetService.createBudgetByUser` (herda do cadastro), logs de início/fim com contagem.
- Critérios de aceite:
  - Dado o job mensal, quando roda, então cria budget para todos os usuários (comportamento da Fase 0 inalterado) e loga `job:budget-monthly`.
  - Dado o job diário rodando 2 vezes, então `monthExpenses` permanece igual (idempotência da Fase 0 mantida).
  - Dado falha em um lote, então lotes anteriores permanecem (transação por lote).

### Tarefa 11 — `V5`: RLS nas tabelas financeiras e `V6`: `users` e tabelas de auth (Bloco I)
- Arquivos/camadas: `V5__rls_financial_tables.sql` (`tb_items`, `account`, `tb_transactions`, `budget`, `forecast`, `tb_ia`), `V6__rls_users_and_auth_tables.sql` (`users`, `refresh_tokens`, `password_recovery`, `two_factor_codes`; revoga o `INSERT` provisório de `financas_app` em `users` concedido na V2), com `ENABLE ROW LEVEL SECURITY`, policies `TO financas_app` e `TO financas_system` e grants conforme a seção 5. A `auth_attempts` (V4, trilha de auth) já nasce com RLS e policy só do sistema e não é tocada aqui.
- Critérios de aceite:
  - Dado `financas_app` sem contexto, quando `SELECT count(*)` em cada tabela com policy de app, então 0; em `auth_attempts`, erro de permissão (sem grant).
  - Dado a aplicação rodando em contexto real (login, `/transactional`, webhook, jobs), então os fluxos continuam passando (suíte de Tarefa 12).
  - Dado `financas_system` (contexto), então vê todas as linhas das tabelas.
  - Dado `pg_class`, então `relrowsecurity = true` nas 10 tabelas (e em `auth_attempts`) e `relforcerowsecurity = false`.

### Tarefa 12 — ITs de isolamento e startup guard (Bloco I)
- Arquivos/camadas: `RlsIsolationIT` (SQL direto + repositórios), `RlsHttpIT` (MockMvc com filtros reais e Testcontainers), `RlsSchemaGuardIT`, `RlsStartupGuard` (componente que no boot consulta `pg_roles`/`pg_class` e falha se `rolsuper`, `rolbypassrls` ou dono de tabelas).
- Critérios de aceite:
  - Dado A e B com dados em todas as tabelas, quando em contexto A leio por query nativa, repositório e por id, então nunca vejo linhas de B (inclui `tb_transactions` e `forecast` pela cadeia de FKs).
  - Dado contexto A, quando tento `INSERT` em `tb_transactions` apontando `account_id` de B, ou `UPDATE`/`DELETE` em `budget` de B, então erro de RLS (insert) ou 0 linhas afetadas (update/delete).
  - Dado ADMIN, quando leio `users`, então vejo todos; quando leio `account`, `tb_transactions`, `budget`, `tb_items`, `tb_ia`, então só os próprios.
  - Dado a ausência de contexto, então zero linhas em todas as tabelas, e nenhuma gravação é aceita.
  - Dado HTTP, quando A faz `GET /transactional/{idDeB}` e `GET /budget/{idDeB}`, então 404; dado B, o mesmo; dado ADMIN, 404.
  - Dado `runAs(A)` no webhook, quando o payload referencia conta de B, então a gravação é rejeitada.
  - Dado o app conectado como `financas_app`, então `SET ROLE financas_migrator` falha e `SET LOCAL ROLE financas_system` funciona só dentro da transação.
  - Dado uma tabela nova sem RLS (simulada no teste), então o IT-guarda falha.
  - Dado o app configurado com o usuário dono/superuser, então o boot falha com mensagem clara (`RlsStartupGuard`).
  - Dado `financas_app` fora de `SystemContext`, quando consulta `auth_attempts`, então erro de permissão; dentro de `SystemContext`, lê e grava.

### Tarefa 13 — Documentação final e ajustes de runbook (Bloco K)
- Arquivos/camadas: `CLAUDE.md` (remover "Cuidados conhecidos" sobre `create-drop`; descrever papéis/contextos), `docs/specs/README.md` se necessário, runbook curto em `docs/` (ou na ADR-010) com: criação de papéis em produção, `baseline-on-migrate` para banco existente, como criar nova migration com RLS, como depurar "zero linhas" (falta de contexto), e a regra de numeração de migrations pela ordem de merge.
- Critérios de aceite:
  - Dado um novo dev, quando segue o runbook, então sobe o ambiente do zero com `docker compose up` e roda `./mvnw clean verify` verde.
  - Dado o `CLAUDE.md`, então não há mais menção a `create-drop` como comportamento da aplicação (só do profile `test`).

## Issues

- **#54 (Flyway):** absorvida e fechada pelo Bloco F (Tarefas 2 a 4). O item "registrar `UNIQUE (users_id, month_year)`" da Fase 0/#48 entra no `V1` (Tarefa 2).
- **#59 (Testcontainers):** parcialmente: o Bloco F entrega a infraestrutura e o `SchemaMigrationIT`; o Bloco I entrega ITs de isolamento. Manter aberta (ou reduzir o escopo) para portar os `@DataJpaTest` de `calculateMedia`, `sumExpensesByUser` e o job diário para Postgres real (semântica de fuso/`timestamptz`).
- **#61 (política de autorização):** fechada pelo Bloco G (aplicação) + Bloco I (RLS). Conferir se a #61 menciona algo além de `validateUserAndDefineUserId`, `GET /account` e `AccountService.findById` (não encontrei outros pontos no código).
- **Issues novas sugeridas:**
  1. Épico "Row Level Security" (Blocos H, J, I, K) com checklist por tarefa.
  2. "Corrigir `Forecast`: falta `AuditingEntityListener`" (insert hoje violaria `created_at NOT NULL`); migration/entidade, depois do baseline.
  3. "Exclusão de usuário e dados financeiros (LGPD): `ON DELETE CASCADE` x soft delete", hoje `deleteUser` falha por FK quando há itens/budgets.
  4. "Runbook de produção: criação de papéis do banco e variáveis `DB_APP_*`" (infra).
  5. (Opcional) "JWT com subject = id do usuário", para tirar a busca por e-mail do contexto de sistema em toda requisição.

## ADRs

### ADR-010 (nova): texto completo para `docs/adr/010-migrations-flyway-e-row-level-security.md`

```markdown
# ADR-010: Migrations com Flyway e Row Level Security no PostgreSQL

## Status
Aceito

## Contexto
Em 17/12/2026 o schema é gerado pelo Hibernate com `spring.jpa.hibernate.ddl-auto=create-drop` (ADR-001), o que recria o banco a cada inicialização e torna inviável qualquer ambiente com dados persistentes. Não há ferramenta de migração.

Além disso, o isolamento entre usuários depende apenas de filtros escritos na camada de aplicação. A Fase 0 mostrou que esses filtros falham com facilidade (ordem de argumentos trocada em consulta, `userId` aceito do cliente, bypass de ADMIN em `validateUserAndDefineUserId`, listagem de todas as contas). O sistema armazena dados financeiros pessoais (LGPD), em que um erro de consulta vira vazamento entre usuários. A aplicação também conecta ao banco como superusuário (`POSTGRES_USER`), o que anularia qualquer recurso de segurança do banco.

A política de autorização decidida para dados financeiros é: só o dono acessa, ADMIN não, e recurso de outro usuário retorna 404.

## Decisão
1. **Migrations com Flyway.** O schema é versionado em `src/main/resources/db/migration`, arquivos `V<N>__<descricao_em_snake_case>.sql` com inteiros sequenciais. `ddl-auto` passa a `validate` fora dos testes H2. Migration já mergeada em `main` é imutável: qualquer correção é uma migration nova (o CI reprova edição, remoção ou renomeação). Toda mudança de schema, inclusive policies e grants, entra por migration. `V1__baseline.sql` reproduz o schema vigente em 17/12/2026.
2. **Row Level Security** habilitado em todas as tabelas com dados de usuário (`users`, `refresh_tokens`, `password_recovery`, `two_factor_codes`, `tb_items`, `account`, `tb_transactions`, `budget`, `forecast`, `tb_ia`). Tabela nova nasce com `ENABLE ROW LEVEL SECURITY`, policies e grants na mesma migration; um teste automatizado reprova tabela sem RLS.
3. **Papéis do banco.** `financas_migrator` (dono das tabelas, usado só pelo Flyway), `financas_app` (login da aplicação, sem `SUPERUSER`/`BYPASSRLS`, não dono das tabelas) e `financas_system` (NOLOGIN, acessado por `SET LOCAL ROLE` em contextos explícitos). Não se usa `FORCE ROW LEVEL SECURITY`; a aplicação verifica na inicialização que não está conectada como superusuário, `BYPASSRLS` ou dono, e falha o boot se estiver.
4. **Contexto por transação.** Um `JpaTransactionManager` customizado define, no início de cada transação, `app.current_user_id` e `app.current_role` com `set_config(..., true)` (local à transação, sem vazar entre conexões do pool), a partir do `SecurityContext` ou de um contexto explícito. Sem contexto, as policies resolvem para falso (falha fechada). Policies usam `app.current_user_id()`; tabelas filhas (`account`, `tb_transactions`, `forecast`) verificam o dono pela cadeia de FKs com `EXISTS`; `WITH CHECK` igual a `USING`.
5. **Operações sem usuário** (carga do usuário por e-mail na autenticação, login, refresh, recuperação de senha, cadastro, resolução do item no webhook e jobs agendados) executam em `SystemContext` explícito, com motivo registrado em log e em `application_name`, e a lista de classes que podem usá-lo é fixada por teste. O processamento do webhook após a resolução do item roda como o usuário dono. ADMIN acessa apenas `users` (policy com `app.is_admin()`); não acessa dados financeiros.
6. **Defesa em camadas na aplicação.** Consultas de dados financeiros sempre filtram pelo usuário autenticado e o identificador do dono nunca vem do cliente. O `@Filter` do Hibernate não é adotado (não cobre `findById` nem SQL nativo e duplicaria o RLS).
7. **Testes.** H2 permanece para testes unitários e de slice (Flyway desligado). O isolamento e a aderência entre migrations e entidades são provados com Testcontainers PostgreSQL (`*IT`, `maven-failsafe-plugin`), com a conexão feita como `financas_app`.

## Consequências
**Ganhos:**
- Schema reprodutível e revisável em PR; fim do `create-drop` como mecanismo de schema.
- Mesmo com bug de query ou de autorização na aplicação, um usuário não lê nem grava dados de outro; falta de contexto devolve zero linhas.
- ADMIN deixa de ter acesso técnico a dados financeiros, alinhado à política de autorização.
- Operações privilegiadas ficam concentradas, explícitas e auditáveis.

**Custos e limitações aceitas:**
- Complexidade operacional: três papéis, variáveis `DB_APP_USER`/`DB_APP_PASS`, criação dos papéis fora do Flyway e script de init no compose.
- O papel `financas_app` consegue assumir `financas_system`: o RLS protege contra erros de código e IDOR, não contra execução arbitrária de SQL com as credenciais da aplicação. Evolução possível: pool separado com credencial própria para o papel de sistema.
- Cada transação executa uma chamada extra de `set_config`; policies com `EXISTS` em `tb_transactions` devem ser monitoradas por `EXPLAIN`, com denormalização de `users_id` como alternativa futura.
- Lazy loading fora de transação deixa de funcionar (`spring.jpa.open-in-view=false`).
- Testes de integração exigem Docker (Testcontainers); o CI roda `./mvnw clean verify` com Docker disponível.
- O token JWT usa o e-mail como subject, então a carga do usuário na autenticação roda em contexto de sistema a cada requisição.
```

### Alterações nas ADRs existentes (o `dev` aplica em `docs/adr/`)

- **ADR-001:** no item "Abandono do Prisma como ORM...", trocar a recomendação ("recomenda-se avaliação de Flyway ou Liquibase") por: "Resolvido pela ADR-010: Flyway com `ddl-auto=validate`; o `create-drop` permanece apenas no profile de teste com H2". Atualizar a frase sobre H2 em "Ecossistema maduro de testes" para: H2 só em testes unitários/slice; testes de integração de repositório e RLS usam Testcontainers PostgreSQL (ADR-010).
- **ADR-003:** acrescentar na decisão 3: "Se o microsserviço Python vier a precisar de dados, não receberá credenciais do banco; qualquer acesso direto futuro usará um papel próprio, sujeito às policies de RLS (ADR-010)".
- **ADR-004:** em "Decisão", incluir que a carga do usuário por e-mail (filtros JWT, login, refresh, recuperação de senha) e o cadastro executam em contexto de sistema do banco (ADR-010), e que o `PreAuthTokenFilter` define o usuário (mas não o papel ADMIN) para o contexto de `/auth/verify-2fa`. Em "Custos", registrar que o subject do JWT é o e-mail.
- **ADR-006:** em "Decisão 1", dizer que o seed das categorias do sistema é feito por migration Flyway (ADR-010). Em "Decisão 2", dizer que a tabela de categorias terá RLS por dono: `SELECT` permitido para linhas com `owner_id IS NULL` (categorias do sistema) ou `owner_id = app.current_user_id()`; `INSERT/UPDATE/DELETE` só para linhas do próprio usuário; categorias do sistema só alteradas por migration.
- **ADR-007:** acrescentar nota: "As tabelas do forecast/budget estão sob RLS; os jobs que calculam previsões rodam em contexto de sistema e a leitura pelo usuário segue o RLS (ADR-010)".
- **ADR-002 e ADR-005:** sem alteração (nota: a ADR-005, sobre MinIO, não é afetada).
- **`CLAUDE.md`:** Stack (+Flyway, Testcontainers); Comandos (`./mvnw clean verify` roda os `*IT` e exige Docker; `./mvnw test` não); Padrões obrigatórios (nova regra: "Banco: toda mudança de schema por migration nova em `db/migration`, nunca editar migration mergeada; tabela nova inclui `ENABLE ROW LEVEL SECURITY`, policies e grants; `SystemContext` só nas classes permitidas") e a frase de autorização passa a dizer que o RLS aplica a política; Cuidados conhecidos (substituir o item do `create-drop` por: schema por Flyway, `create-drop` só no profile `test`; app conecta como `financas_app`, "zero linhas" sem contexto indica falta de `SystemContext`/`runAs`); contagem de ADRs para 001 a 010.

## Riscos e perguntas em aberto

### Riscos
- **Quebra silenciosa ao ligar o RLS** (login, jobs, webhook retornando vazio): mitigado pela ordem J antes de I, pelos ITs de fluxo e pelo comportamento fail-closed documentado.
- **Fidelidade do `V1`:** divergência entre `V1` e entidades. Mitigado pelo `SchemaMigrationIT` (`ddl-auto=validate`) e por gerar o DDL a partir do Hibernate antes de revisar.
- **Mudança de contrato:** `GET /account/{id}` e `GET /account` (ADMIN) removidos/alterados; `userId` removido de filtros e `DefineBudgetDTO.id` do body de `POST /budget`. Avisar o front.
- **Performance:** `EXISTS` na cadeia `tb_transactions -> account -> tb_items`. Mitigação: indexes existentes e `EXPLAIN` no IT; denormalizar só se necessário.
- **Conexão como superuser em ambientes locais antigos:** o guard derruba o boot; documentar `DB_APP_*` e a recriação do volume `pg_data`.
- **Chamada HTTP dentro de transação** no webhook e `startAccount` (existente): o `runAs` mantém o padrão, não o piora; fora do escopo.
- **Bug latente `Forecast`** (sem listener de auditoria); `deleteUser` quebra por FK com dados financeiros. O baseline os espelha de propósito.
- **Docker obrigatório em `verify`:** pode atrasar o CI e o ciclo local.
- **Unicidade de e-mail/CPF** sob RLS: `existsByEmail` por usuário comum só vê a própria linha; coberto na Tarefa 8 (verificação em sistema + 409 pela constraint).
- **Implantação do bloco F (V2):** o `GRANT INSERT` em `users` concedido a `financas_app` na V2 é transitório e precisa ser revogado na migration que ligar o RLS em `users` (V6, bloco I). Em produção, o dono do schema precisa de `CREATEROLE` ou admin option sobre `financas_system` para executar a V2. Bancos existentes (criados com `create-drop`) precisam ser recriados ou receber baseline, e o init de papéis só roda em volume novo.
- **Numeração de migrations entre trilhas (Fase 1):** `out-of-order=false` exige numeração pela ordem de merge; ver nota no topo e `docs/specs/fase-1-seguranca-infra.md`.

### Decisões tomadas (2026-12-17)

1. ADMIN gerencia `users` por **policy `app.is_admin()`**.
2. Webhook e jobs: **`SET LOCAL ROLE financas_system` + policies explícitas, um único pool**, webhook processando como `runAs(dono)`.
3. **Testcontainers no CI** e Docker obrigatório em `verify`; `test` segue sem Docker.
4. **Quebra de contrato aceita** (rotas de ADMIN em `/account` e `userId` vindo do cliente removidos).
5. Exclusão de usuário: issue separada, não bloqueia.
6. Papéis em produção criados pela infra; PostgreSQL >= 15.

### Perguntas que precisam de decisão (cada uma com a recomendação)

1. **ADMIN gerencia `users` por policy (`app.is_admin()`) ou pelo papel de sistema?** Recomendo **policy**: o ADMIN ganha só a tabela `users` e nunca dados financeiros, e não precisa de `SET LOCAL ROLE` em rota de usuário. A alternativa (sistema) daria ao ADMIN o mesmo alcance de um job.
2. **Webhook e jobs: policy `TO financas_system` via `SET LOCAL ROLE` (um pool) ou segundo pool com credencial própria?** Recomendo **`SET LOCAL ROLE` + policies explícitas, sem `BYPASSRLS`**, e o webhook processando como `runAs(usuário)`. Aceita-se que o app consiga assumir o papel de sistema (protege contra bugs, não contra SQL arbitrário); o segundo pool vira evolução quando houver infra para duas credenciais.
3. **Testcontainers no CI e Docker obrigatório em `./mvnw clean verify`?** Recomendo **sim** (`ubuntu-latest` já tem Docker); `./mvnw test` segue sem Docker. Se não for aceitável, o isolamento não pode ser provado automaticamente.
4. **Pode haver quebra de contrato de API** (remover `GET /account/{id}` e `GET /account` de ADMIN, tirar `userId` de filtros/`POST /budget`)? Recomendo **sim**, já que o front depende da #61 e a política "só o dono" está decidida; sem isso o RLS devolveria listas vazias enganosas para ADMIN.
5. **Exclusão de usuário (LGPD):** apagar dados financeiros em cascata (`ON DELETE CASCADE`), anonimizar ou bloquear? Hoje falha por FK. Recomendo **tratar numa issue separada** (não bloqueia esta spec) e, enquanto isso, manter o comportamento atual.
6. **Quem cria os papéis em produção e qual a versão do PostgreSQL?** Recomendo **infra/IaC cria `financas_migrator` e `financas_app`** (sem senha em migration) e fixar Postgres >= 15 (igual ao compose). Bloqueia só a entrega em produção, não o desenvolvimento.
