# Fase 1: Segurança, infraestrutura e testes (restante)

**Status:** Aprovado (2026-12-19)
**Issue:** épico #30. Issues: #49, #50, #51, #52, #53, #55, #56, #57, #58, #59, #60, #61, #91, #92, #95 (opcional). RLS no épico #93.

> Nota de método: o ambiente do PM não tem shell, então não foi possível rodar `gh issue view`. O escopo de cada issue foi reconstruído a partir do título informado no pedido e da verificação no código. Antes de implementar, o `dev` deve ler o corpo da issue e, se achar item que não está aqui, anotar no PR e tratar como pergunta, sem ampliar escopo por conta própria.

## Decisões do usuário (2026-12-19)

1. **Limitador de tentativas no PostgreSQL**, não no Redis: tabela nova `auth_attempts` (migration **V4**, com RLS, policy só para `financas_system`, sem grant nem policy para `financas_app`). Acesso por `SystemContext.run("auth:rate-limit", ...)`, sem `@Transactional` ao redor.
2. **Política de bloqueio** (proposta do PM): login 5 falhas por e-mail+IP **ou** 20 por IP em 15 min; 2FA 5 erros invalidam o código; recuperação 3 por e-mail **ou** 10 por IP por hora. Bloqueio só temporário: 429 com `Retry-After`, sem bloqueio permanente de conta.
3. **Valores do front em variáveis vazias por ora:** `FRONTEND_URL` e `CORS_ALLOWED_ORIGINS`. Link do e-mail: `${FRONTEND_URL}/reset-password?token=...`. Em dev, `http://localhost:5173`.
4. **3 devs:** RLS, auth e infra. A mesma pessoa faz C1 e depois C2.
5. Seguem as recomendações do PM: IP por `getRemoteAddr()` (sem `forward-headers-strategy`); base segura sem profile e `dev` como opt-in; Swagger desligado em `prod`; 5 sessões por usuário; a V7 (refresh tokens, renumerada) derruba as sessões no deploy e o 400 no reuso se mantém; cobertura só com relatório; #95 no fim; bloco J dividido em J-a e J-b.
6. **Numeração de migrations pela ordem de merge** (seção "Reserva de migrations"). `docs/specs/rls-e-migrations.md` foi atualizada (V5/V6 no bloco I e ADR-010).

## Objetivo

Concluir a Fase 1 em paralelo, com 3 trilhas (RLS, auth, infra/config) em worktrees e PRs próprios, sem tocar nos mesmos arquivos, e fechar as issues de segurança, container, CI e testes que ainda estão abertas. A trilha RLS segue a spec `docs/specs/rls-e-migrations.md` (blocos J, I, K); este documento só a encaixa no cronograma, ajusta a numeração das migrations e define as fronteiras com as outras trilhas.

## Contexto atual

Verificado no código de `refactor/shared-package` (main em `aa63008`, PR #96).

**Pré-condição:** o PR de refatoração (`exceptions`, `mail`, `minio` para `com.example.financas.shared.{exception,mail,minio}`) precisa estar mergeado antes de qualquer tarefa abaixo começar. Os caminhos deste plano já usam o pacote novo.

**Já entregue (evidência):**

| Item | Evidência |
|---|---|
| Flyway, baseline, papéis (#54) | `pom.xml:96-102`, `db/migration/V1__baseline.sql`, `V2__roles_and_grants.sql`, `application.properties:10-20` (`ddl-auto=validate`, Flyway como `DB_USER`, pool como `DB_APP_USER`), PR #90 |
| Testcontainers + failsafe | `pom.xml:148-162` e `:250-261`; `support/PostgresIT.java`, `db/SchemaMigrationIT`, `db/DbContextIT` |
| Contexto de usuário por transação (bloco H) | `config/db/{DbContext,SystemContext,UserContext,RlsJpaTransactionManager,DbContextConfig}.java` (já na main), `V3__rls_helper_functions.sql`, `spring.jpa.open-in-view=false` (`application.properties:21`), PR #96 |
| Política de acesso na aplicação (bloco G) | `AuthService.java` só tem `validateUser` (`:133-140`); `AccountService.findMyAccounts` (`:21`); `TransactionsFilterDTO` sem `userId`; `BudgetService.java:185,220` e `TransactionsService.java:46,65,93` usam `user.getId()`; PR #94 |
| CI: JDK 21, GitHub Packages, imutabilidade de migrations | `ci.yml:19-30`, `:32-42`, `:51-56` |
| Compose: healthcheck e ordem | `docker-compose.yml:16-20`, `:61-63`, `:8-9,35-36`, `:14` |
| Testes de auth (Fase 0) | `AuthServiceTest`, `AuthControllerTest`, `TwoFactorCodeServiceTest`, `AuthorizationServiceTest`, `LoginRealProviderWebTest`, `SecurityChainWebTest`, `AcessTokenJwtTest`, `PreAuthTokenJwtTest`, `RefreshTokenJwtTest` |

**Ainda aberto (verificado):**
- **Auth.** `AuthService.resetPassword` (`:122-131`) troca a senha mas não revoga refresh tokens. `MailService.sendResetPasswordEmail` (`:31`) monta `http://localhost:8080/auth/reset-password?token=...`, que é um `POST` da API (o link devolve 405) com host fixo; o remetente `suporte@financas.com` também é fixo. `TwoFactorCode.code` é gravado em texto puro (`TwoFactorCodeService:47`) e comparado por igualdade (`:56`); não há contagem de tentativas nem 429. `RefreshToken.token` guarda o JWT inteiro em texto puro; todo login/refresh invalida **todos** os tokens do usuário (`RefreshTokenService.invalidRefreshToken`, `AuthService:61,79,101`); não há logout nem limpeza; `Instant.now()` em `PasswordRecoveryService:38,61,72` e `TwoFactorCodeService:56,65` em vez do `Clock`.
- **Config.** Sem CORS. Swagger sempre público (`SecurityConfig:82-83`). Sem limite de `size` em paginação. `application.properties:54` tem URL de ngrok como default de `pluggy.webhook.url`; `:29` é propriedade `vertex` sem uso. Só existem `application.properties` e o de teste.
- **Container.** `Dockerfile:5-9` grava `GITHUB_TOKEN` em `settings.xml` numa camada; `EXPOSE 8000` (`:21`) com o app em 8080; roda como root; sem `.dockerignore` (o `COPY . .` leva `.env` e `target/` ao stage de build). `docker-compose.yml:26-28` passa o token como `build.args`; Redis e MinIO sem healthcheck nem volume; `.env.example` sem `GITHUB_ACTOR`, `GITHUB_TOKEN`, `PLUGGY_WEBHOOK_URL`.
- **CI.** `ci.yml:3-6` só dispara em `pull_request`; sem cobertura; sem job de imagem.
- **pom.** springdoc `2.8.5` (`pom.xml:114-117`; linha 2.x é do Boot 3, verificar), `jackson-databind` `com.fasterxml` direto (`:85-88`; Boot 4 usa Jackson 3) usado em testes e em `RestAuthenticationEntryPoint`/`RestAccessDeniedHandler`, `mockito-core` redundante, metadados vazios.
- **#59.** `BudgetRepositoryTest`, `TransactionsRepositoryTest`, `BudgetServiceTransactionTest`, `AccountRepositoryTest`, `IaRepositoryTest` ainda em H2.
- **#91.** `Forecast.java:43-45`: `@CreatedDate` sem `@EntityListeners(AuditingEntityListener.class)`; insert viola `created_at NOT NULL`. Sem migration.
- **#95.** `TransactionsFilterDTO.amount` é valor exato; falta faixa. Sem conflito com J/I/K.
- **ADR.** A ADR de migrations/RLS é `docs/adr/010-...md` (a spec do RLS dizia 008; já corrigido lá).

## Histórias de usuário

- Como usuário, quero que o link do e-mail de recuperação abra a tela do front e que a troca de senha encerre todas as minhas sessões.
- Como usuário, quero ficar logado em mais de um dispositivo, sair de um (ou de todos) e ter meus refresh tokens guardados só como hash.
- Como operador, quero que tentativas repetidas de login, 2FA e recuperação sejam barradas com 429, e que o código 2FA nunca fique em texto puro no banco.
- Como desenvolvedor, quero profiles dev/prod claros, Swagger e CORS por ambiente, imagem Docker sem segredo em camada e CI que cobre push em main e cobertura.
- Como desenvolvedor, quero 3 pessoas trabalhando ao mesmo tempo sem conflito de arquivo.

## Escopo

### Entra
- Blocos J, I, K do RLS como já especificados (só a numeração das migrations muda), mais #91 como pré-requisito pequeno.
- #49, #50, #51, #60 (auth); #53, #52, #58, #59 (config e testes); #55, #56, #57 (container e CI).
- #95 como tarefa opcional isolada (P).

### Fora
- Replanejar RLS e criar tabelas fora das previstas (`auth_attempts` e a alteração de `refresh_tokens` são as únicas desta fase).
- Ligar `twoFactorEnabled` (#69), JWT com subject = id, exclusão LGPD de usuário, ShedLock, rate limit de borda, rotação de segredos JWT.
- Mover o token de reset da query string para o body (issue separada).
- Deploy/IaC de produção (só as variáveis e o runbook entram).

## Trilhas paralelas

3 devs, cada trilha numa worktree e um PR por bloco. O `dev` de uma trilha **não edita** arquivo de propriedade de outra; se precisar, pede à dona ou espera o merge e rebaseia.

| Trilha | Dono | Blocos (ordem) | Arquivos principais (exclusivos) |
|---|---|---|---|
| **A. RLS** | dev 1 | A0 (#91) -> A1 (J-a, J-b) -> A2 (I) -> A3 (K) | `config/db/**`, `db/migration/V5,V6`, `pluggy/service/{PluggyService,BudgetService}`, `user/service/UserService`, `auth/service/AuthorizationService` (só a carga por e-mail), `Forecast.java`, `support/PostgresIT`, ITs de RLS, ADRs existentes e `docs/runbook` |
| **B. Auth** | dev 2 | B1 (#50) -> B2 (#60a) -> B3 (#49) -> B4 (#51) -> B5 (#60b) | `auth/**` (controller, services, entidades, repositórios), `shared/mail/MailService`, `shared/exception/{RestExceptionHandle,TooManyRequestsException}`, `config/jwt/RefreshTokenJwt`, `V4` e `V7` |
| **C. Infra e config** | dev 3 (faixa C1 e depois C2) | Sequência do dev 3: C1.1 (#53) -> C1.2 (#58) -> C2.1 (#56) -> C2.2 (#55) -> C2.3 (#57) -> C1.3 (#52) -> C1.4 (#59) | C1: `pom.xml`, `application*.properties`, `.env.example`, `SecurityConfig`, `config/security/CorsConfig`. C2: `Dockerfile`, `.dockerignore`, `docker-compose.yml`, `.github/workflows/ci.yml` |

Opcional (fim): #95, por quem estiver livre.

### Arquivos de conflito e dono

| Arquivo | Dono | Regra para as demais trilhas |
|---|---|---|
| `pom.xml` | C1 (C1.2) | A e B não precisam mexer: o limitador usa o Postgres (JPA já presente) e `commons-codec`/JDK para hash. Dependência nova: pedir à C1 |
| `application.properties`, `application-dev/prod.properties`, `.env.example` | C1.1 cria a estrutura **e reserva seções com comentário** (`# --- auth ---`, `# --- rls ---`, `# --- web ---`) e já inclui `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `PLUGGY_WEBHOOK_URL`, `GITHUB_ACTOR`, `GITHUB_TOKEN` (chaves vazias no exemplo). Limites do limitador ficam em `auth.rate-limit.*` com default em código, **sem variável de ambiente** | B, A e C1.3 só editam dentro da própria seção, depois do merge de C1.1. Antes disso, usam `@Value("${chave:default}")` e não tocam nesses arquivos |
| `src/test/resources/application-test.properties` | A | B e C não editam |
| `SecurityConfig.java` | C1.3 (CORS, Swagger) | B não precisa: rotas novas de logout são autenticadas por padrão (`anyRequest().authenticated()`, `:86`) |
| `RestExceptionHandle.java` e `shared/exception/**` | B1 (`TooManyRequestsException`, handler 429 com `Retry-After`) | A e C não editam; `RestExceptionHandleTest` também é de B1 |
| `ci.yml` | C2.3 | Ninguém mais mexe |
| `docker-compose.yml`, `Dockerfile`, `.dockerignore` | C2 (C2.1, depois C2.2) | C2.2 já adiciona ao `api` `SPRING_PROFILES_ACTIVE`, `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `PLUGGY_WEBHOOK_URL`; B e C1 não tocam o compose |
| `PostgresIT.java` e `support/**` | A | B e C1.4 só criam subclasses ou classes novas |
| `AuthService`, `PasswordRecoveryService`, `RefreshTokenService`, `AuthorizationService` | **sequência obrigatória: A1 primeiro (ao menos J-a), B depois** | J altera esses métodos para `SystemContext`. B1 e B2 só tocam arquivos novos, `AuthController`, `TwoFactorCodeService` e testes de filtros |
| **Teste de arquitetura com a lista fixa de chamadores de `SystemContext`** (criado em A1) | A cria; **B acrescenta** | Pontos de coordenação A x B: a lista deve conter `AuthAttemptService` (reason `auth:rate-limit`) e `AuthAttemptCleanupJob` (`job:auth-attempts-cleanup`) de B1, e `RefreshTokenCleanupJob` (`job:refresh-token-cleanup`) de B4. Quem mergear depois do outro acrescenta a linha: se B1 mergear antes do teste existir, o PR de A1 já cria a lista com essas classes; se A1 mergear antes, B1 inclui a linha no próprio PR |
| `CLAUDE.md` | A3 reescreve "Padrões obrigatórios" e "Cuidados conhecidos" do RLS. C1 edita só "Stack" e "Comandos". B edita só a linha do 2FA e uma linha nova sobre sessões e limitador | Cada trilha edita só sua seção; quem mergear depois rebaseia |
| ADRs | A3 edita 001, 003, 004, 006, 007, 010. B cria **ADR-011** (sessões, refresh tokens e força bruta). C1.1 cria **ADR-012** (profiles) | B não edita a 004 (a 011 "complementa a 004") |

### Reserva de migrations

Hoje na main: V1, V2, V3. `out-of-order=false` (`application.properties:17`): número menor que uma migration já aplicada em algum banco quebra a validação daquele banco. Por isso a numeração segue a **ordem real de merge** das ondas.

| Número | Dono | Conteúdo |
|---|---|---|
| **V4** | **B1 (#50), onda 1** | `CREATE TABLE auth_attempts` + `ENABLE ROW LEVEL SECURITY` + policy `TO financas_system` (`USING (true) WITH CHECK (true)`) + `GRANT SELECT, INSERT, UPDATE, DELETE` só a `financas_system`; nenhum grant nem policy para `financas_app` (ADR-010). Mesma migration, nada separado |
| **V5, V6** | A2 (bloco I, onda 2) | V5 = `rls_financial_tables`, V6 = `rls_users_and_auth_tables` (a spec do RLS já foi atualizada); V6 também revoga o `INSERT` provisório em `users` |
| **V7** | B4 (#51, onda 3) | `refresh_tokens`: `token_hash`, `family_id`, `expires_at`, `revoked_at`, `last_used_at`, `user_agent`; remove `token` e `valid`; índices; apaga as linhas existentes. Sem tabela nova |
| V8 | reserva da A (ajustes pós-`EXPLAIN`) | |
| **Próximo livre** | Bloco normalização de e-mail e CPF (`docs/specs/normalizacao-email-cpf.md`), **depois de B3 e do bloco I** | Normaliza `users.email` e `users.cpf`, verifica duplicatas e DV (falha se houver) e cria CHECKs. Sem tabela nova. Número definido no merge, provavelmente após V7/V8 |
| Seguintes | Fase 2 | |

**Regra geral:** quem mergear primeiro fica com o número menor. Se a ordem de merge mudar, o dev renumera a migration ainda não mergeada antes do merge. Isso é permitido porque ela ainda não está na main (a imutabilidade vale só para o que já foi mergeado). Em PR aberto com migration renumerada, rodar `./mvnw clean verify` de novo. O comentário da V3 que cita "V4/V5" é de arquivo mergeado e não é editado.

## Regras de negócio

- Toda mudança de schema é migration nova, imutável após o merge; tabela nova inclui RLS, policies e grants (ADR-010). Nada de segredo em migration.
- `SystemContext` só nas classes da lista fixa pelo teste de arquitetura.
- Respostas de erro via `RestExceptionHandle`; 429 é novo e leva `Retry-After`. Mensagens de login/2FA/recuperação continuam genéricas (sem enumeração de usuário).
- Datas via bean `Clock`. Dinheiro e demais regras não mudam.
- Variável nova: chave vazia em `.env.example`, referência em `application.properties`, e (quando necessário) em `docker-compose.yml` e `ci.yml`, sempre pelo dono do arquivo.
- Chaves do limitador (`auth_attempts`) guardam o **hash SHA-256** do e-mail normalizado e do IP, não os valores em claro (LGPD).

## Plano de tarefas

### Trilha A: RLS

#### A0 (#91) Forecast sem listener de auditoria (P)
- Issue: #91. Depende de: nada. Pode rodar em paralelo com: tudo. Precisa estar mergeada antes de A2.
- Arquivos: `pluggy/domain/entity/Forecast.java`; teste novo `ForecastRepositoryTest` (H2).
- Critérios de aceite:
  - Dado um `Forecast` válido com `Budget`, quando `forecastRepository.save`, então `createdAt` é preenchido e o insert não viola `NOT NULL`.
  - Dado o schema Flyway (IT em Postgres, se couber), quando salvo um `Forecast`, então persiste sem nova migration.
- Testes: `@DataJpaTest` em H2. Fecha #91.

#### A1 Bloco J: adoção do contexto (M)
- Issue: épico #93. Conteúdo: tarefas 8, 9 e 10 de `docs/specs/rls-e-migrations.md`, sem alteração de conteúdo.
- Depende de: H (feito, PR #96). Pode rodar em paralelo com: B1, B2, C, #95.
- Divisão: **J-a** (tarefa 8, auth e cadastro, P/M) primeiro, depois **J-b** (tarefas 9 e 10, webhook e jobs). J-a libera B3.
- Arquivos: `auth/service/{AuthorizationService,AuthService,PasswordRecoveryService,RefreshTokenService}`, `user/service/UserService`, `pluggy/service/{PluggyService,BudgetService}`, teste de arquitetura da lista de chamadores de `SystemContext`.
- Critérios e testes: os da spec do RLS (tarefas 8 a 10), mais: o teste de arquitetura inclui na lista `AuthAttemptService` e `AuthAttemptCleanupJob` (se já existirem na árvore) conforme a tabela de conflitos.

#### A2 Bloco I: liga o RLS (G)
- Issue: épico #93; **fecha #61**. Conteúdo: tarefas 11 e 12 da spec do RLS, agora com **V5** e **V6**.
- Depende de: A1 (J completo), A0 e **B1 mergeada** (V4). Se B1 atrasar, A2 pode tomar V4/V5 e B1 renumerar para V6 (regra geral). Pode rodar em paralelo com: B2, B3, C.
- Acréscimos de coordenação: o `RlsSchemaGuardIT` e a Tarefa 12 incluem `auth_attempts` (RLS ligado, policy só do sistema, `financas_app` sem acesso); o `RlsHttpIT` exercita `/auth/login` passando pelo limitador real (Postgres).
- Critérios e testes: os da spec do RLS (tarefas 11 e 12). Ao mergear, comentar na #61 e fechar.

#### A3 Bloco K: documentação, runbook (P)
- Issue: épico #93; **fecha #92**. Tarefa 13 da spec do RLS (ADR-010). Depende de: A2. Em paralelo com: B4, C1.3, C1.4, C2.3.
- Critérios: os da spec (tarefa 13) mais: o runbook cita `DB_APP_USER`/`DB_APP_PASS`, recriação do volume `pg_data`, `baseline-on-migrate`, e a regra de numeração de migrations por ordem de merge.

### Trilha B: Auth

#### B1 (#50) Força bruta no PostgreSQL e código 2FA em texto puro (M)
- Issue: #50. **Depende de:** `SystemContext`/`RlsJpaTransactionManager` (já na main, PR #96); não depende de A1. Coordenação com A1 só pela lista de chamadores (ver tabela). **Pode rodar em paralelo com:** A0, A1, B2, C. **Deve mergear antes de A2** (V4).
- Arquivos: `V4__auth_attempts.sql`; novos em `auth/security/`: entidade `AuthAttempt`, `AuthAttemptRepository`, `AuthAttemptService` (único chamador de `SystemContext`, reason `auth:rate-limit`), `AuthAttemptCleanupJob` (`@Scheduled` de hora em hora, `SystemContext` reason `job:auth-attempts-cleanup`), `LoginAttemptListener` (escuta `AuthenticationFailureBadCredentialsEvent` e `AuthenticationSuccessEvent`); `auth/controller/AuthController` (barreira antes de login e de recuperação); `auth/service/TwoFactorCodeService` (BCrypt do código, contador, `Clock`); `auth/repository/TwoFactorCodeRepository` (busca válida por usuário, sem `code` na query); `shared/exception/TooManyRequestsException` e handler 429 com `Retry-After` em `RestExceptionHandle`.
- Tabela `auth_attempts`: `id` uuid (`@UuidV7`), `scope` (`LOGIN_EMAIL_IP`, `LOGIN_IP`, `RECOVERY_EMAIL`, `RECOVERY_IP`, `TWO_FACTOR`), `key_hash` varchar(64), `failures` int, `window_started_at` timestamptz, `blocked_until` timestamptz nulo, `updated_at`; `UNIQUE (scope, key_hash)`; índice em `window_started_at` para a limpeza.
- Política: login `LOGIN_EMAIL_IP` 5 / 15 min **ou** `LOGIN_IP` 20 / 15 min; recuperação `RECOVERY_EMAIL` 3 / 1 h **ou** `RECOVERY_IP` 10 / 1 h; `TWO_FACTOR` (chave = hash do id do usuário) 5 erros invalidam o código vigente e o contador zera ao gerar código novo. Ao atingir o limite, `blocked_until = início da janela + duração`; `Retry-After` = segundos restantes. Login com sucesso zera `LOGIN_EMAIL_IP`. Janela vencida é reiniciada na própria escrita (a linha é reutilizada); o job só apaga linhas vencidas há mais de 1 h.
- Desenho obrigatório:
  - As chamadas ao `AuthAttemptService` saem do controller/listener **sem `@Transactional` ao redor** e cada uma abre sua própria transação dentro de `SystemContext.run("auth:rate-limit", ...)`.
  - O registro de falha de login ocorre durante `AuthService.login` (que é `@Transactional`) e a transação do login faz rollback na falha; por isso o registro roda em transação **independente** (nova transação, p.ex. `TransactionTemplate` com `PROPAGATION_REQUIRES_NEW` dentro do `SystemContext`), senão o contador se perderia.
  - IP por `request.getRemoteAddr()`; sem `forward-headers-strategy`.
  - 2FA: coluna `two_factor_codes.code` (varchar 255) passa a guardar BCrypt (`BCryptPasswordEncoder` já é bean); sem migration. Códigos em texto puro existentes expiram em 10 min e deixam de validar (registrar no PR).
  - Sem Redis, sem dependência nova, sem variável de ambiente (limites em `auth.rate-limit.*` com default em código).
- Critérios de aceite:
  - Dado 5 logins com senha errada para o mesmo e-mail e IP, quando faço o 6º (mesmo com senha certa), então 429 com `Retry-After`; passada a janela (`Clock` fixo), volta 200.
  - Dado 20 falhas de e-mails diferentes do mesmo IP, então o 21º login desse IP recebe 429.
  - Dado a falha de login que faz rollback da transação de `AuthService.login`, então o contador continua incrementado (transação independente).
  - Dado login correto antes do limite, então o contador do par e-mail+IP zera.
  - Dado 2FA com 5 códigos errados, quando envio o código certo, então 401 genérico (código invalidado); um novo `/auth/login` gera outro código.
  - Dado o banco, quando consulto `two_factor_codes.code` de um código recém-gerado, então não são os 6 dígitos e o `matches` do BCrypt confere.
  - Dado e-mail existente ou inexistente em `/auth/request-password-recovery`, então a resposta é idêntica (200) e os limites 3/h por e-mail e 10/h por IP valem para ambos; ao exceder, 429.
  - Dado `auth_attempts`, quando consulto `key_hash`, então não contém e-mail nem IP em claro.
  - Dado `financas_app` fora de `SystemContext`, quando faz `SELECT` em `auth_attempts`, então erro de permissão; dentro de `SystemContext`, lê e grava; `pg_class.relrowsecurity = true` para a tabela e há uma única policy, `TO financas_system`.
  - Dado o job de limpeza, quando roda, então apaga só janelas vencidas há mais de 1 h, em `SystemContext`, e loga a contagem.
  - Dado o teste de arquitetura (de A1), então `AuthAttemptService` e `AuthAttemptCleanupJob` estão na lista de chamadores e nenhuma outra classe de auth chama `SystemContext` por conta desta tarefa.
- Testes: unitários de `AuthAttemptService` (Mockito, `Clock` fixo, todos os escopos e a janela), `TwoFactorCodeServiceTest` ampliado, `AuthControllerTest` (429 via `standaloneSetup` + `RestExceptionHandle`), `SecurityChainWebTest` (429 no `/auth/login` com cadeia real, repositório mockado), `RestExceptionHandleTest`, e IT novo `AuthAttemptsIT` (Postgres real como `financas_app`: grant negado fora do contexto, leitura/gravação no contexto, falha persistida após rollback do login, migration V4 validada pelo `SchemaMigrationIT`). `FinancasApplicationTests` ajustado se um bean novo exigir.

#### B2 (#60a) Testes dos filtros e componentes (P)
- Issue: #60 (parte 1). Depende de: nada. Em paralelo com: tudo. Só cria arquivos de teste novos.
- Arquivos: `config/security/{SecurityFilterTest,PreAuthTokenFilterTest,BearerTokenExtractorTest,RestAuthenticationEntryPointTest,RestAccessDeniedHandlerTest}`, `config/jwt/JwtVerifiersTest`, `shared/mail/MailServiceTest`.
- Critérios de aceite:
  - Dado cabeçalho ausente, sem prefixo `Bearer`, com espaços extras, token inválido, expirado ou de usuário removido, quando o filtro roda, então o `SecurityContext` fica vazio ou preenchido conforme o caso e a cadeia sempre continua.
  - Dado token pre-auth no filtro de acesso (e o inverso), então não autentica.
  - Dado `AuthenticationException`/`AccessDeniedException`, então o handler escreve JSON `401`/`403` com `Content-Type` correto.
  - Dado `MailService`, quando envia 2FA ou reset, então `JavaMailSender.send` recebe destinatário, assunto e corpo esperados.
- Testes: Mockito puro e `MockHttpServletRequest/Response`.

#### B3 (#49) Reset de senha: revogar sessões e link do e-mail (P/M)
- Issue: #49. Depende de: A1 (J-a) e C1.1 (propriedade `FRONTEND_URL`; sem C1.1, `@Value` com default). Em paralelo com: A2, C.
- Arquivos: `auth/service/{AuthService.resetPassword,PasswordRecoveryService}`, `shared/mail/MailService`, `auth/service/RefreshTokenService` (`revokeAll(user)`; vira versão por família em B4), testes.
- Regras:
  - `resetPassword` revoga **todos** os refresh tokens do usuário na mesma transação e invalida os demais tokens de recuperação.
  - O e-mail traz `${FRONTEND_URL}/reset-password?token=<token>` (em dev, `http://localhost:5173`). O token não é logado. Com `FRONTEND_URL` vazia (fora do dev), o envio não monta link quebrado: loga `ERROR` e a resposta de `/auth/request-password-recovery` segue 200 genérica.
  - Expiração e `usedAt` usam `Clock`. Remetente em propriedade (`app.mail.from`), sem valor fixo.
- Critérios de aceite:
  - Dado um usuário com 2 refresh tokens válidos, quando conclui `POST /auth/reset-password`, então ambos ficam inválidos e `POST /auth/refresh-token` com qualquer um responde 400.
  - Dado o e-mail de recuperação com `FRONTEND_URL=http://localhost:5173`, então o link começa com essa URL e `/reset-password?token=`, e o banco guarda só o hash.
  - Dado token expirado ou já usado, então 403/404 como hoje, sem revogar nada.
  - Dado dois pedidos de recuperação seguidos, então só o último token funciona.
  - Dado `FRONTEND_URL` vazia, então nenhum e-mail é enviado com link inválido e há log `ERROR`.
- Testes: `PasswordRecoveryServiceTest` (novo), `AuthServiceTest` ampliado, `MailServiceTest` atualizado.

#### B4 (#51) Refresh tokens: hash, multi-sessão, logout, reuso, limpeza (G)
- Issue: #51. Depende de: A2 (V5/V6 mergeadas) e B3. Em paralelo com: A3, C1.3, C1.4, C2.3.
- Arquivos: `V7__refresh_tokens_sessions.sql`; `auth/domain/entity/RefreshToken`, `auth/repository/RefreshTokenRepository`, `auth/service/{RefreshTokenService,AuthService}`, `auth/controller/AuthController` (`POST /auth/logout`, `POST /auth/logout-all`, autenticados), `config/jwt/RefreshTokenJwt` (claim `jti`/família), `auth/service/RefreshTokenCleanupJob` (`@Scheduled`, `America/Sao_Paulo`, `SystemContext` reason `job:refresh-token-cleanup`), linha na lista do teste de arquitetura, `docs/adr/011-sessoes-refresh-tokens-e-forca-bruta.md` (registra também o limitador de B1).
- Regras:
  - Guarda só `token_hash` (SHA-256 hex do JWT); o JWT em claro nunca é gravado.
  - Login não revoga as outras sessões. Limite de **5 sessões ativas** por usuário; ao exceder, revoga a mais antiga.
  - Refresh rotaciona: marca o token usado como revogado e emite outro na mesma família. Token **já revogado** reapresentado (reuso) revoga a família inteira e responde 400 como hoje.
  - Logout revoga a família do token enviado; logout-all revoga todas do usuário. O access token vale até expirar (10 min); aceito.
  - Limpeza diária remove linhas com `expires_at` vencido há mais de 7 dias ou `revoked_at` há mais de 30 dias.
- Migration V7: adiciona colunas, **apaga as linhas existentes** (todas as sessões atuais caem; usuários refazem login), define `NOT NULL`, índice único em `token_hash`, índices em `user_id`, `family_id`, `expires_at`, remove `token` e `valid`. Sem grants novos (V2 cobre colunas novas); policies de V6 inalteradas.
- Critérios de aceite:
  - Dado login em 2 dispositivos, quando uso o refresh de cada um, então ambos funcionam de forma independente; um 6º login revoga a sessão mais antiga.
  - Dado o banco, quando consulto `refresh_tokens`, então não existe coluna com o JWT e `token_hash` tem 64 caracteres.
  - Dado refresh com o token A, quando reapresento A, então 400 e a família inteira fica revogada (o token novo também deixa de funcionar).
  - Dado `POST /auth/logout` com o refresh de um dispositivo, então só aquela família é revogada; com `logout-all`, todas.
  - Dado o usuário B autenticado, quando envia o refresh token de A no logout, então 400/404 e nada de A é revogado.
  - Dado o job de limpeza, quando roda, então remove só linhas elegíveis, em `SystemContext`, e loga a contagem.
  - Dado a migration V7, quando o `SchemaMigrationIT` roda com `ddl-auto=validate`, então passa e o guarda de RLS continua verde.
- Testes: `RefreshTokenServiceTest` (novo), `AuthServiceTest`, `AuthControllerTest`, `RefreshTokenCleanupJobTest`, IT `RefreshTokenSessionsIT` (Postgres real como `financas_app`, com rotação e reuso), teste de arquitetura atualizado.

#### B5 (#60b) Fechamento dos testes de auth (P)
- Issue: #60 (parte 2). Depende de: B1, B3, B4. Em paralelo com: A3, C.
- Escopo: revisar a cobertura de `auth/**` e `config/security/**` depois dos PRs de B e preencher lacunas (acesso negado, entrada inválida e reuso em `AuthControllerTest`; 2FA ponta a ponta em `SecurityChainWebTest` com a cadeia real). Se B1, B3 e B4 já trouxerem os testes, vira só o fechamento da issue.
- Critérios: cobertura de linhas de `auth/service` e `config/security` >= 85% pelo relatório do JaCoCo (C1.2/C2.3) e nenhuma classe de `auth/**` sem teste direto.

### Trilha C: Infra e config (dev 3, em sequência)

#### C1.1 (#53) Profiles dev/test/prod e limpeza de properties e `.env.example` (M)
- Issue: #53. Depende de: nada. Primeira tarefa do dev 3. Bloqueia B3, C1.3 e C2.2 (variáveis).
- Arquivos: `application.properties`, novos `application-dev.properties` e `application-prod.properties`, `.env.example`, `docs/adr/012-profiles-e-configuracao-por-ambiente.md`, `CLAUDE.md` (Stack/Comandos).
- Regras:
  - Base segura por padrão: Swagger desligado, CORS vazio, `show-sql=false`, sem URL de ngrok como default (`:54`), propriedade `vertex` removida (`:29`). `dev` liga Swagger, `show-sql`, CORS `http://localhost:5173` e `FRONTEND_URL=http://localhost:5173`. `prod` com erros sem detalhe (`server.error.include-*=never`) e `spring.flyway.baseline-on-migrate=false`.
  - `test` continua em `src/test/resources` (H2, Flyway off) e não herda `dev`.
  - Cria as seções reservadas por trilha e as chaves de contrato: `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`, `PLUGGY_WEBHOOK_URL`, `GITHUB_ACTOR`, `GITHUB_TOKEN` (todas vazias no `.env.example`). Não cria variáveis de limitador.
  - Nomes existentes (`acess_jwt_secret`, `DB_HOST` como nome do banco) não são renomeados; dívida registrada no PR.
- Critérios de aceite:
  - Dado `SPRING_PROFILES_ACTIVE=dev`, quando a API sobe, então `/swagger-ui` responde 200; sem profile ou com `prod`, 404.
  - Dado `./mvnw test`, então segue verde sem `.env` e sem Docker.
  - Dado `.env.example`, então toda variável `${...}` sem default usada em `application*.properties` e em `docker-compose.yml` está listada e nenhuma listada está sem uso.
  - Dado o profile `prod` sem `PLUGGY_WEBHOOK_URL`, então falha com mensagem clara ou o webhook fica desabilitado (o dev escolhe e registra).
- Testes: `FinancasApplicationTests` (profile `test`); teste leve que carrega `dev` e `prod` com H2/mocks e confere as propriedades-chave.

#### C1.2 (#58) pom.xml e compatibilidade com Boot 4 (P/M)
- Issue: #58. Depende de: C1.1 (mesmo dev, mesma sequência). Bloqueia C2.3 (JaCoCo).
- Arquivos: `pom.xml`, testes e handlers que usem `com.fasterxml.jackson` (`UserControllerTest`, `PluggyControllerTest`, `AuthControllerTest`, `RestAuthenticationEntryPoint`, `RestAccessDeniedHandler`) se migrar para Jackson 3.
- Já resolvido (não refazer): Flyway, Testcontainers, failsafe (`pom.xml:96-102,148-162,250-261`).
- Itens: confirmar/ajustar springdoc para a linha compatível com Boot 4 e verificar `/v3/api-docs`; Jackson do BOM; remover `mockito-core` redundante e metadados vazios; adicionar JaCoCo (`prepare-agent` e `report` em `verify`, sem limite mínimo); revisar se `dotenv-java` + `spring.config.import` duplicam.
- Critérios de aceite:
  - Dado `./mvnw clean verify`, então passa e gera `target/site/jacoco/index.html`.
  - Dado o profile `dev`, quando `GET /v3/api-docs`, então 200 com as rotas (teste de contrato mínimo).
  - Dado `mvn dependency:tree`, então não há versão de Jackson fora do BOM.
- Testes: suíte inteira (`verify`) e teste novo de `/v3/api-docs` no profile `dev`.

#### C2.1 (#56) Dockerfile: segredo em camada, porta, usuário (P)
- Issue: #56. Depende de: nada (sequência do dev 3). 
- Arquivos: `Dockerfile`, novo `.dockerignore` (`.env`, `.git`, `target`, `.claude`, `docs`), `docker-compose.yml` (só o bloco `build`).
- Regras: `settings.xml` com credenciais do GitHub Packages vem de `RUN --mount=type=secret` (BuildKit), sem token em camada, `ARG` ou `ENV`; `build.secrets` no compose a partir de `GITHUB_TOKEN`/`GITHUB_ACTOR`. `EXPOSE 8080`; usuário não-root (UID fixo); `-XX:MaxRAMPercentage`; sem `.env` na imagem.
- Critérios de aceite:
  - Dado a imagem pronta, quando rodo `docker history --no-trunc` e `docker run ... env`, então não aparecem `GITHUB_TOKEN` nem `settings.xml` com senha.
  - Dado o container, quando `docker run ... id`, então o UID não é 0.
  - Dado `docker compose up --build`, então a API responde em `http://localhost:8080` e o `EXPOSE` coincide com a porta do compose.
  - Dado `docker build` sem o secret, então falha com mensagem clara.
- Testes: verificação manual registrada no PR; C2.3 passa a verificar o build no CI.

#### C2.2 (#55) docker-compose (P)
- Issue: #55. Depende de: C2.1 e C1.1. 
- Já resolvido (reduzir escopo): healthcheck com `-U` (`:16-20`), `service_healthy` do `db` (`:61-63`), `DB_APP_*` e init de papéis (`:8-9,14,35-36`).
- Itens restantes: healthcheck e `service_healthy` do Redis (`redis-cli ping`); volumes nomeados para Redis e MinIO; console do MinIO (`9001`) e `db` só em `127.0.0.1`; variáveis do `api`: `SPRING_PROFILES_ACTIVE=dev`, `PLUGGY_WEBHOOK_URL`, `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS`. Sem `depends_on` do MinIO (o bucket é criado sob demanda em `SavePhotoService:71-73`).
- Critérios de aceite:
  - Dado `docker compose config` com o `.env.example` preenchido, então valida sem aviso de variável não definida.
  - Dado volume novo e `docker compose up`, então `db` e `redis` ficam `healthy` antes da API e o Flyway roda verde (V1 a V4 ou mais).
  - Dado `docker compose down` e `up`, então os dados do MinIO persistem.
- Testes: manuais no PR; C2.3 roda `docker compose config` no CI.

#### C2.3 (#57) CI: push em main, cobertura, imagem (M)
- Issue: #57. Depende de: C1.2 (JaCoCo) e C2.1.
- Já resolvido (reduzir escopo): JDK 21 (`ci.yml:32-37`), GitHub Packages (`:38-42`, `:52-55`), imutabilidade de migrations (`:19-30`), `CI=true` (`:51-56`).
- Itens restantes: `on.push.branches: [main]` além de `pull_request` (o passo de imutabilidade só em PR); `concurrency` cancelando runs antigas do mesmo ref; relatório do JaCoCo como artefato e resumo no job (**sem limite mínimo**); job de build da imagem (sem push) com BuildKit secret; `docker compose config`.
- Critérios de aceite:
  - Dado um push em `main`, então o workflow roda `verify` e publica o relatório de cobertura.
  - Dado um PR que edita `V1__baseline.sql`, então o passo de imutabilidade reprova; em push na `main` o passo é pulado.
  - Dado o job de imagem, então falha se o `Dockerfile` não construir ou se `docker history` contiver `GITHUB_TOKEN`.
- Testes: execução do workflow num PR de teste; sem teste de JVM.

#### C1.3 (#52) CORS, Swagger por ambiente, limite de paginação, configs sensíveis (M)
- Issue: #52. Depende de: C1.1. 
- Arquivos: `config/security/SecurityConfig` (`.cors(...)` nas duas cadeias; matchers do Swagger), novo `config/security/CorsConfig` (`CorsConfigurationSource` de `CORS_ALLOWED_ORIGINS`), `application.properties` (seção `web`: `spring.data.web.pageable.max-page-size=100`, flags do springdoc), testes.
- Critérios de aceite:
  - Dado `Origin` permitido (em dev, `http://localhost:5173`), quando faço preflight `OPTIONS /transactional`, então 200 com `Access-Control-Allow-Origin` do origin; origin não listado, 403; sem `*` com credenciais; `CORS_ALLOWED_ORIGINS` vazia permite nenhum origin.
  - Dado o preflight em `/auth/verify-2fa` (cadeia pre-auth), então segue a mesma regra.
  - Dado `GET /transactional?size=1000`, então a página vem com no máximo 100 itens.
  - Dado o profile `prod`, então `/swagger-ui` e `/v3/api-docs` respondem 404.
  - Dado o webhook `/pluggy/webhook`, então continua público e autenticado por segredo.
- Testes: classe nova `CorsWebTest` (não edita `SecurityChainWebTest`) e `PageSizeLimitTest` com `MockMvc` e o resolver de `Pageable` real.

#### C1.4 (#59) Repositórios em Postgres real (M)
- Issue: #59 (parte restante). Depende de: A2 (com RLS ligado os testes precisam de contexto e rodam como `financas_app`). Em paralelo com: A3, B4, C2.3.
- Escopo reduzido (infra Testcontainers e `SchemaMigrationIT` prontos; cadeia real de filtros coberta na Fase 0): portar para `*IT` com `PostgresIT` os testes que dependem da semântica do Postgres: `calculateAVGAndSUM`, `sumExpensesByUser` e o job diário de budget (fuso `America/Sao_Paulo`, `timestamptz`, `numeric(38,2)`), usando `UserContext.runAs`/`SystemContext` nos testes.
- Arquivos: novas classes `*IT` em `src/test/java/.../pluggy/repository` e `.../service`; `BudgetRepositoryTest`/`TransactionsRepositoryTest` só perdem o que foi portado. Não altera `PostgresIT`.
- Critérios de aceite:
  - Dado transações nas bordas do mês (23:59 e 00:00 em `America/Sao_Paulo`), quando o job diário roda, então entram no mês correto, em Postgres.
  - Dado o job diário rodando 2 vezes, então `monthExpenses` não muda.
  - Dado `./mvnw test`, então nenhum desses ITs roda.
- Fecha #59 depois do merge.

#### #95 (opcional, P, no fim) Filtro por faixa de valor em `/transactional`
- Issue: #95 (épico da Fase 2). Depende de: nada; não conflita com nenhuma trilha. Por quem estiver livre no fim.
- Arquivos: `TransactionsFilterDTO` (`minAmount`, `maxAmount`), `TransactionSpec`, `TransactionalController` (Swagger), `TransactionsService`, testes.
- Critérios: dado `minAmount=10&maxAmount=50`, só transações nessa faixa (inclusive nos limites) do próprio usuário; `minAmount > maxAmount` -> 400; `BigDecimal` com escala; filtros continuam usando o usuário autenticado.
- Testes: `TransactionalServiceTest`, `TransactionalControllerTest`, `TransactionsRepositoryTest`.

## Blocos de PR, ordem e estimativa

P = pequeno, M = médio, G = grande (relativo). Três devs; as ondas indicam a ordem de merge, e a numeração das migrations segue essa ordem.

| Onda | dev 1 (RLS) | dev 2 (Auth) | dev 3 (Infra) | Migrations mergeadas |
|---|---|---|---|---|
| 1 | A0 (#91, P); A1 J-a (P/M) | B1 (#50, M, **V4**); B2 (#60a, P) | C1.1 (#53, M); C1.2 (#58, P/M) | V4 (B1) |
| 2 | A1 J-b (M); A2 (I, G, **V5, V6**) | B3 (#49, P/M, depois de J-a e C1.1) | C2.1 (#56, P); C2.2 (#55, P) | V5, V6 (A2) |
| 3 | A3 (K, P) | B4 (#51, G, **V7**, depois de A2) | C2.3 (#57, M); C1.3 (#52, M); C1.4 (#59, M, depois de A2) | V7 (B4) |
| 4 | #95 (opcional) | B5 (#60b, P) | consolidação de `CLAUDE.md` | |
| Depois da onda 2 | bloco normalização de e-mail e CPF (`docs/specs/normalizacao-email-cpf.md`), depois de B3 e do bloco I | | | próximo livre no merge |

Caminho crítico: A1 -> A2 -> B4 -> B5. B1 precisa mergear antes de A2 (V4 < V5); se A2 ficar pronta antes, vale a regra geral de renumeração.

## Issues: fechar, reduzir ou criar

| Issue | Ação | Quando |
|---|---|---|
| #54 | Já fechada (PR #90) | feito |
| #61 | Fechar (G entregue no PR #94; RLS no bloco I) | A2 |
| #91 | Fechar | A0 |
| #92 | Fechar (runbook na tarefa 13 do RLS) | A3 |
| #50 | Fechar | B1 |
| #49 | Fechar | B3 |
| #51 | Fechar | B4 |
| #60 | **Reduzir** (10 classes de teste de auth e segurança já existem); fechar em B5 | B2 e B5 |
| #59 | **Reduzir** (infra e `SchemaMigrationIT` prontos; resta portar testes de repositório); fechar | C1.4 |
| #53 | Fechar | C1.1 |
| #58 | **Reduzir** (Flyway, Testcontainers e failsafe já no `pom.xml`); fechar | C1.2 |
| #52 | Fechar | C1.3 |
| #55 | **Reduzir** (healthcheck, `service_healthy` e `DB_APP_*` já feitos); fechar | C2.2 |
| #56 | Fechar | C2.1 |
| #57 | **Reduzir** (JDK 21 e GitHub Packages já feitos); fechar | C2.3 |
| #95 | Fica na Fase 2; entra aqui só no fim, se houver folga | opcional |

Nenhuma issue aberta da lista pode ser fechada só com o que está no código hoje.

**Issues novas sugeridas:** (1) "Token de reset de senha no body em vez de query string" (contrato com o front; baixa prioridade); (2) "Dependabot/dependency-check no CI" (se o usuário quiser); (3) "Exclusão de usuário e dados financeiros (LGPD)", prevista na spec do RLS, se ainda não existir.

## Riscos e perguntas em aberto

### Riscos
- **Colisão em `AuthService` e afins entre J e B:** mitigada pela ordem A1 (J-a) antes de B3/B4 e por B1/B2 não tocarem esses arquivos.
- **Numeração de migrations com `out-of-order=false`:** V4 (B1) precisa mergear antes de V5/V6 (A2), e V7 (B4) depois de A2. Se a ordem mudar, renumerar a ainda não mergeada.
- **Limitador sob RLS:** a tabela `auth_attempts` só é acessível por `financas_system`; qualquer chamada fora de `SystemContext` falha por permissão. Mitigado pela lista fixa de chamadores e pelo `AuthAttemptsIT`. O registro de falha precisa de transação independente (rollback do login), senão o contador se perde.
- **Escrita no banco a cada login falho:** carga baixa e limitada pelo próprio bloqueio; a limpeza evita crescimento.
- **IP por `getRemoteAddr()`:** atrás de proxy todos os clientes teriam o IP do proxy e o limite por IP (20/15 min) poderia bloquear usuários legítimos juntos. Reavaliar se houver proxy em produção.
- **V7 apaga todas as sessões** no deploy: usuários refazem login uma vez.
- **Springdoc e Jackson no Boot 4:** a troca de versão pode mudar o OpenAPI gerado; C1.2 valida com teste de `/v3/api-docs`.
- **`FRONTEND_URL` e `CORS_ALLOWED_ORIGINS` vazias em produção:** recuperação de senha não envia e-mail e o front não consegue chamar a API até serem preenchidas; é intencional por ora e precisa constar no runbook (A3).
- **`CLAUDE.md` está no `.gitignore` (linha 39):** as edições dele podem não aparecer no diff dos PRs; os PRs devem listar o que mudaram nele.

### Perguntas em aberto
- Nenhuma bloqueia a implementação. Duas confirmações pequenas, com recomendação:
  1. Em `prod`, `PLUGGY_WEBHOOK_URL` ausente deve **falhar o boot** ou **desabilitar o registro do webhook**? Recomendo desabilitar o registro e logar `WARN`, para não derrubar a API por uma integração opcional.
  2. O `dev` de B3 pode tratar `FRONTEND_URL` vazia como "não envia e-mail e loga ERROR" (como escrito)? Recomendo sim, pois evita mandar link quebrado ao usuário.
