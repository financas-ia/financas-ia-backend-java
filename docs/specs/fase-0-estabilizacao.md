# Fase 0 – Estabilização

**Status:** Aprovado
**Issue:** #29 (épico). Issues da fase: #34 a #48.

## Objetivo

Fazer a aplicação subir de forma confiável, deixar `./mvnw clean verify` verde sem `.env` nem segredos, e corrigir os bugs que quebram funcionalidades já entregues (auth/2FA, Pluggy/webhook, transações e budgets). Nenhuma funcionalidade nova entra nesta fase.

## Contexto atual

Todas as afirmações das issues foram conferidas no código de `main` (commit `0c06ca4`). Resultado da conferência:

- **Confirmadas sem ressalva:** #34, #35, #36, #38, #39, #40, #41, #43, #44, #45, #47, #48 (números de linha batem).
- **Confirmadas com ajuste:**
  - #37: além do que a issue descreve, `photo.getOriginalFilename()` pode ser `null`, e o teste `uploadPhoto_withValidUserAndFile` envia o conteúdo `"image-content"`, que deixa de ser válido com a checagem de magic bytes.
  - #42: `updateTransicional` **já** trata `!isSuccessful()` nas chamadas ao v2 (linhas 108-110). A falta de checagem está só em `updateAccount` (`WebhookService.java:49-51`, NPE no `.body()`). Além disso, `monthYear` da transação é preenchido com o mês **atual** (`generateYearMonth()`), não o mês da data da transação (linhas 103, 125, 200, 222).
  - #43: já existe `TransactionalControllerTest` e `TransactionalServiceTest`, mas só cobrem `findAll`. Não há teste de `findById` (a issue está certa neste ponto). A query do repositório já filtra pelo usuário, então depois de corrigir a ordem dos argumentos o ADMIN também recebe 404 (não há bypass de ADMIN em `findTransactionById`).
  - #46: `AccessDeniedException` lançada por `@PreAuthorize` hoje não vira 500; ela passa pelo `ExceptionTranslationFilter` e vira 403 sem corpo JSON. O risco real é o contrário: ao adicionar um handler genérico de `Exception`, ele passaria a capturar `AccessDeniedException` e `AuthenticationException` e a transformá-las em 500, então os dois handlers precisam entrar junto. Os códigos de Swagger a corrigir não são só `UserController.java:54, 72`: as linhas 54, 72, 100 e 115 documentam 401 para "usuário não encontrado".
  - #47: confirmado, e o `saveBudgets` também não é idempotente (rodar `createBudget` duas vezes cria budgets duplicados para o mesmo mês). `saveBudgets` é chamado por `this.` dentro da mesma classe, então o `@Transactional` dele não tem efeito (proxy). O SQL de `updateDayliExpensesForUsers` usa `UPDATE ... FROM`, que é específico do PostgreSQL e **não roda no H2**.
- **Achados novos (fora das issues, mas que afetam a fase):**
  - `pom.xml` declara `jackson-databind` duas vezes (linhas 94-97 e 155-158) e fixa `spring-data-redis:1.8.23.RELEASE` (linhas 88-92).
  - `springdoc-openapi-starter-webmvc-ui:2.8.5` é da linha Spring Boot 3; Boot 4 normalmente exige springdoc 3.x. Precisa ser verificado no primeiro `contextLoads` (ver Riscos).
  - Ninguém usa `RedisTemplate`, `ChatClient` nem `VectorStore` fora de `ChatMemoryConfig`; `spring-ai-redis-store` (vector store) não é usado por nenhum código.
  - `docker-compose.yml` não tem serviço Redis nem variáveis `SPRING_DATA_REDIS_*`, e mapeia `GEMINI_API_KEY: ${GEMINI_KEY}`, enquanto `application.properties:20` lê `GEMINI_KEY`: dentro do container o placeholder não resolve. `.env.example` não lista `MINIO_*`, `CLIENT_ID`, `CLIENT_SECRET`, `SPRING_DATA_REDIS_*` nem `SPRING_AI_CHAT_MEMORY_REDIS_TTL`.
  - O CI (`.github/workflows/ci.yml`) usa JDK 25, enquanto `pom.xml` define `java.version=21`.
  - `AuthorizationService.loadUserByUsername` lança `NotFoundException`; no login com e-mail inexistente o `DaoAuthenticationProvider` deixa a exceção passar e o cliente recebe 404, o que permite enumerar e-mails. Corrigir em #40 também resolve isso.
  - `AuthService.verifyTwoFactorCode` tem um ramo morto (`if (!isValid) throw BadRequestException`), pois `validTwoFactorCode` só retorna `true` ou lança.
  - `BudgetService.find3LastMonthBudgets`, `TransactionsService.findTransactionsLast3Months`, `findPositiveTransactions`, `findNegativeTransactions` e `TransactionsRepository.findByIds` não são chamados em código de produção. `BudgetRepository.findBudgetByRangeAndUser` compara `createdAt` (`Instant`) com `LocalDateTime`. Não corrigir agora; só remover `TransactionsRepository.findByIds` (#41) e confirmar no `contextLoads` que a query não derruba o startup.
  - `PluggyController.getConnectToken` envia o segredo do webhook na query string da URL registrada na Pluggy. Não é escopo desta fase.
  - `AuthService.validateUserAndDefineUserId` deixa ADMIN consultar transações e budgets de qualquer usuário. Isso é da #61 (Fase 1); a Fase 0 não altera esse comportamento.

Referências: `CLAUDE.md`, `docs/adr/004` (2FA não funcional), `docs/adr/005` (URL fixa do MinIO), `docs/adr/007`.

## Histórias de usuário

- Como desenvolvedor, quero subir a API e rodar `./mvnw clean verify` em um checkout limpo, para ter um build confiável no CI.
- Como usuário final, quero que login (inclusive com 2FA), refresh e rotas protegidas respondam 401/403 corretos e que tokens expirem no tempo certo.
- Como usuário final, quero que o webhook da Pluggy grave minhas transações completas e que eu veja o detalhe de uma transação minha.
- Como usuário final, quero que meu orçamento mensal exista todo mês, com previsão e gastos corretos e sem duplicidade.
- Como usuário final, quero que ninguém (nem outro usuário, nem ADMIN) leia meus dados financeiros e que só eu ou um ADMIN altere minha foto.

## Escopo

### Entra
- As 15 issues #34 a #48, com os ajustes da seção "Contexto atual".
- Testes unitários/Mockito, testes de controller com `MockMvc`, e testes de repositório com `@DataJpaTest` + H2 onde forem viáveis (ver decisão abaixo).
- Ajustes de `docker-compose.yml`, `.env.example` e `application.properties` necessários para #35, #36, #37.

### Fora
- Flyway/migrations (#54). Em #48 a unicidade entra por `@Table(uniqueConstraints=...)`; a migration correspondente `UNIQUE (users_id, month_year)` deve ser registrada na #54.
- Testes de repositório contra PostgreSQL real com Testcontainers (#59).
- Política completa de autorização de dados financeiros (#61): na Fase 0 só #43 e #44 aplicam "só o dono, 404 para os demais, inclusive ADMIN". `findAllTransactions`, `findBudgets`, `defineBudget`, `calculate` continuam usando `validateUserAndDefineUserId` (sem piorar).
- Habilitar o 2FA para usuários (#69), rate limit de tentativas do código 2FA (#50), ShedLock (instância única), multi-moeda, categorias por budget.
- Decidir bucket público vs URL pré-assinada (#37): só parametrizar por `minio.public-url`.

## Regras de negócio

- **Autorização:** dados financeiros (contas, transações, budgets, itens): só o dono; recurso de outro usuário retorna 404, inclusive para ADMIN. Gestão de usuário (`/users`, foto): dono ou ADMIN, com 403 para os demais (comportamento atual de `validateUser`).
- **Erros:** respostas sempre no formato `RestErrorMessage` (400/401/403/404/409/500). 500 nunca traz `e.getMessage()` nem stack trace; o log fica no servidor (SLF4J). 401 para ausência/invalidez de credencial; 403 para papel insuficiente.
- **Dinheiro:** `BigDecimal`, divisões com escala 2 e `RoundingMode.HALF_UP`. Moeda BRL.
- **Budget:** total por mês, sem categoria. Despesas são armazenadas como valor positivo em `monthExpenses`, e `monthForecast` é a média das despesas dos 3 meses fechados anteriores (também positiva). `expectedReturns` é a média das receitas no mesmo período.
- **Datas:** `Instant`/`OffsetDateTime` para persistência; regras de "mês" usam o fuso `America/Sao_Paulo` e `monthYear` no formato `MM/yyyy`.
- **JWT:** TTL configurável por propriedade (padrão: access 10 min, pre-auth 10 min, refresh 7 dias), calculado com `Instant`/`Clock`.
- **Instância única:** jobs `@Scheduled` sem lock distribuído.

## Decisão sobre testes de repositório (H2 x Mockito)

Decisão: usar `@DataJpaTest` com H2 (modo PostgreSQL) para JPQL e constraints, pois é viável: o `FinancasApplicationTests` já usa H2, os IDs `@UuidV7` e `@EnableJpaAuditing` funcionam em H2, e as queries de #41, #47 e #48 são JPQL. Restrições:
- Queries nativas específicas do PostgreSQL não rodam em H2. Por isso o recálculo diário de #47 passa a ser JPQL/Java (isso também é o que permite testá-lo), e o `UPDATE ... FROM` nativo é removido.
- Em Spring Boot 4 as anotações de slice de teste ficam em módulos separados (por exemplo `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`, pacote a confirmar) e podem exigir o starter de teste correspondente (`spring-boot-starter-data-jpa-test`) como dependência `test`. Se a dependência não puder ser adicionada, o fallback é Mockito puro no service + teste manual da query.
- Os testes H2 não substituem os de Testcontainers da #59 (semântica de fuso/timestamptz e `ORDER BY` do PostgreSQL podem diferir).

Para fluxos que dependem dos filtros reais (#38, #40), `standaloneSetup` não serve (CLAUDE.md). Usar um teste de slice web (`@WebMvcTest`) que importa `SecurityConfig`, os filtros e os serviços JWT, com `@MockitoBean` nos services/repositórios. Mesma ressalva sobre dependência de teste do Boot 4 (`spring-boot-starter-webmvc-test`).

## Ordem de execução e dependências

```
#34 -> #35 -> #36            (build/startup verde; gate para o resto)
#40 -> #39 -> #46 -> #38     (segurança base; #39 cria o Clock usado por #47)
#46 -> #37                   (foto)
#41 -> #42 ; #43 ; #44 ; #46 -> #45   (Pluggy/transações)
#39 + #46 -> #47 -> #48      (budgets)
```

| Ordem | Tarefa | Issue | Bloco/PR |
|---|---|---|---|
| 1 | Tarefa 1 | #34 | PR A |
| 2 | Tarefa 2 | #35 | PR A |
| 3 | Tarefa 3 | #36 | PR A |
| 4 | Tarefa 4 | #40 | PR B |
| 5 | Tarefa 5 | #39 | PR B |
| 6 | Tarefa 6 | #46 | PR B |
| 7 | Tarefa 7 | #38 | PR B |
| 8 | Tarefa 8 | #37 | PR C |
| 9 | Tarefa 9 | #41 | PR D |
| 10 | Tarefa 10 | #42 | PR D |
| 11 | Tarefa 11 | #43 | PR D |
| 12 | Tarefa 12 | #44 | PR D |
| 13 | Tarefa 13 | #45 | PR D |
| 14 | Tarefa 14 | #47 | PR E |
| 15 | Tarefa 15 | #48 | PR E |

## Plano de tarefas

Convenção: após cada tarefa o `dev` roda `./mvnw test` (e `./mvnw clean verify` ao final dos blocos A e E) e para; o commit é feito por quem orquestra (ver "Divisão em commits/PRs").

### Tarefa 1 — Corrigir IaRepository e mapeamento da entidade Ia (#34)
- Arquivos/camadas:
  - `ia/repository/IaRepository.java` (linha 10): `JpaRepository<UUID, Ia>` para `JpaRepository<Ia, UUID>`.
  - `ia/domain/Ia.java` (linhas 31-33 e 35-41): `@Column(name="user_id")` para `@JoinColumn(name = "user_id", nullable = false)`; `createdAt`/`updatedAt` de `LocalDateTime` para `Instant` (remover o import de `LocalDateTime`).
  - Novo teste `src/test/java/com/example/financas/ia/repository/IaRepositoryTest.java` (`@DataJpaTest`, H2).
- Testes: `save_iaWithUser_isFoundById`; `save_iaPopulatesCreatedAtAndUpdatedAt` (auditing). Precisa persistir um `User` válido antes (campos `cpf`, `email`, `name`, `password`, `dateOfBirth`, `phoneNumber` são `nullable = false`).
- Critérios de aceite:
  - Dado um `@DataJpaTest`, quando salvo uma `Ia` vinculada a um `User` persistido, então `iaRepository.findById(id)` devolve a entidade com `getUser().getId()` igual ao do usuário.
  - Dado a entidade salva, quando leio `createdAt` e `updatedAt`, então são `Instant` não nulos.
  - Dado o contexto Spring completo (validado na Tarefa 3), quando a aplicação sobe, então não há erro "Not a managed type".
- Nota: sozinho este passo não deixa o `contextLoads` verde; isso só ocorre ao fim da Tarefa 3.

### Tarefa 2 — Corrigir configuração de Redis/ChatMemory e remover spring-data-redis 1.8.23 (#35)
- Arquivos/camadas:
  - `pom.xml`: remover `spring-data-redis:1.8.23.RELEASE` (linhas 88-92); remover a declaração duplicada de `jackson-databind` (linhas 155-158, manter no máximo uma, e avaliar se alguma é necessária, ver Riscos); decidir sobre `spring-ai-redis-store` (nenhum código usa vector store; default: remover, a autoconfiguração dele pode tentar criar índice no Redis na subida).
  - `config/security/ChatMemoryConfig.java`: mover para `ia/config/ChatMemoryConfig.java`; remover os `@Value("${spring.redis.*}")` (linhas 22-26); remover o bean `RedisTemplate` customizado (nenhum código o usa e `GenericJackson2JsonRedisSerializer` é Jackson 2); manter `ChatMemory` e `ChatClient`.
  - `docker-compose.yml`: adicionar serviço `redis` e as variáveis `SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT`, `SPRING_AI_CHAT_MEMORY_REDIS_TTL`; corrigir `GEMINI_API_KEY: ${GEMINI_KEY}` para `GEMINI_KEY: ${GEMINI_KEY}`.
  - `.env.example`: acrescentar chaves vazias (`SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT`, `SPRING_AI_CHAT_MEMORY_REDIS_TTL`, `MINIO_URL`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD`, `CLIENT_ID`, `CLIENT_SECRET`).
- Testes: sem teste novo próprio; validação por `./mvnw dependency:tree` e pelo `contextLoads` da Tarefa 3. Se existir qualquer teste referenciando `config.security.ChatMemoryConfig`, atualizar o import.
- Critérios de aceite:
  - Dado `./mvnw dependency:tree`, quando inspeciono `spring-data-redis`, então aparece uma única versão (a do BOM do Boot 4) e nenhuma `1.8.x`.
  - Dado `grep -r "spring.redis" src/main`, então não há ocorrência (só `spring.data.redis.*`).
  - Dado Redis disponível e as variáveis definidas, quando a aplicação sobe, então os beans `ChatMemory` e `ChatClient` são criados (verificação manual com `docker compose up`; automatizada com mocks na Tarefa 3).

### Tarefa 3 — Tornar FinancasApplicationTests determinístico e sem segredos (#36)
- Arquivos/camadas:
  - Novo `src/test/resources/application-test.properties` com todos os placeholders de `application.properties`: `DB_URL/DB_USER/DB_PASS` (H2, `MODE=PostgreSQL`), `spring.jpa.properties.hibernate.dialect` sobrescrito para o dialeto H2 (o `application.properties:13` força `PostgreSQLDialect`), `GEMINI_KEY` (nome correto; o teste atual define `GEMINI_API_KEY`, que ninguém lê), `acess_jwt_secret`, `refresh_jwt_secret`, `pre_auth_token`, `MAIL_*`, `MINIO_*`, `CLIENT_ID`, `CLIENT_SECRET`, `SPRING_DATA_REDIS_HOST/PORT`, `SPRING_AI_CHAT_MEMORY_REDIS_TTL`, `PLUGGY_WEBHOOK_SECRET`. Valores fictícios.
  - `FinancasApplicationTests.java`: `@ActiveProfiles("test")`, `spring.config.import=` vazio via `properties` (para um `.env` local não vazar para o teste), `@MockitoBean` para `ChatMemory`, `ChatClient` e, se a autoconfiguração do Spring AI tentar conectar no Redis na subida, também `RedisChatMemoryRepository` (ou excluir a autoconfiguração de chat memory Redis no perfil de teste).
  - `ci.yml`: remover a dependência de `SPRING_AI_GOOGLE_GENAI_API_KEY`/segredos de produção do job (manter só Postgres se ainda for útil; os testes usam H2); alinhar JDK com o `pom` (21) ou documentar o motivo do 25.
- Testes: o próprio `contextLoads`. Garantir que roda com `.env` ausente e com o diretório `target` limpo (`./mvnw clean verify`).
- Critérios de aceite:
  - Dado um checkout limpo sem `.env` e sem variáveis de ambiente, quando rodo `./mvnw clean verify`, então todos os testes passam, inclusive `contextLoads`.
  - Dado o CI numa PR, quando o job roda sem segredos de produção, então passa.
  - Dado o `contextLoads`, quando nenhum Redis nem Gemini está acessível, então o contexto sobe (nenhuma conexão externa é aberta).
- Se `contextLoads` falhar por incompatibilidade de biblioteca (springdoc, Jackson, Spring AI), registrar a causa, aplicar a correção mínima e anotar no PR (ver Riscos). Este é o gate do resto da fase.

### Tarefa 4 — SecurityFilter: exceções, 401 e extração do token (#40)
- Arquivos/camadas:
  - `auth/service/AuthorizationService.java` (linha 22): lançar `UsernameNotFoundException` em vez de `NotFoundException`.
  - `config/security/SecurityFilter.java`: capturar `UsernameNotFoundException`/falhas na carga do usuário, chamar `SecurityContextHolder.clearContext()` e seguir sem autenticação; extrair o token com `substring(7)` após checar o prefixo `Bearer ` (linha 45).
  - Novos `config/security/RestAuthenticationEntryPoint` (401 JSON) e `RestAccessDeniedHandler` (403 JSON), no formato de `RestErrorMessage`, registrados em `SecurityConfig.defaultSecurityFilterChain` via `exceptionHandling(...)`. Usar o mapper JSON que o Boot 4 expõe (Jackson 3, `tools.jackson.databind`) ou montar o corpo de forma simples; não depender do `com.fasterxml.jackson.databind.ObjectMapper` sem checar que o bean existe.
  - Hygiene: `SecurityFilter` e `PreAuthTokenFilter` são `@Component`; o Boot registra `OncePerRequestFilter` como filtro de servlet global além da cadeia do Security. Avaliar `FilterRegistrationBean` com `setEnabled(false)` para cada um e cobrir com teste que a requisição só é filtrada uma vez.
- Testes: teste de slice web com `SecurityConfig` real e `@MockitoBean` em `UserDetailsService`/services (não usar `standaloneSetup`); `AuthorizationServiceTest` (Mockito) para a exceção.
- Critérios de aceite:
  - Dado um JWT válido de um usuário que não existe mais, quando chamo `GET /users/{id}`, então recebo 401 com corpo JSON `RestErrorMessage` (não 500).
  - Dado nenhuma credencial, quando chamo `GET /users/{id}`, então recebo 401 com corpo JSON.
  - Dado um token de USER em rota `@PreAuthorize("hasRole('ADMIN')")` (`GET /users`), quando chamo, então recebo 403 com o corpo padrão.
  - Dado um header `Authorization: Bearer <token>` com espaços extras ou o literal "Bearer" dentro do token, quando extraio, então o token é exatamente o que vem depois de `Bearer `.
  - Dado login com e-mail inexistente ou senha errada, quando chamo `POST /auth/login`, então recebo 401 com o mesmo corpo nos dois casos (hoje o e-mail inexistente devolve 404).

### Tarefa 5 — Expiração dos JWTs independente do fuso (#39)
- Arquivos/camadas:
  - `config/jwt/AcessTokenJwt.java` (linha 47), `RefreshTokenJwt.java` (linha 46), `PreAuthTokenJwt.java` (linha 48): `Instant.now(clock).plus(ttl)`.
  - Novo bean `Clock` (por exemplo `config/ClockConfig.java`, `Clock.systemUTC()`), injetado nos três geradores (e reutilizado na Tarefa 14).
  - `application.properties`: `api.security.token.ttl=PT10M`, `api.security.refresh-token.ttl=P7D`, `api.security.preauth.ttl=PT10M` (com valor padrão nos `@Value` para não quebrar o contexto de teste); adicionar `iat` (`withIssuedAt`) e `jti` (`UUID`) aos tokens.
  - Manter a assinatura pública dos métodos `generateToken`, `validadeToken`, `generatePreAuthToken`, `validatePreAuthToken` para não quebrar `AuthService`/testes existentes.
- Testes: `AcessTokenJwtTest`, `RefreshTokenJwtTest`, `PreAuthTokenJwtTest` (unitários, com `Clock.fixed`; setar o segredo e o TTL por `ReflectionTestUtils` ou construtor).
- Critérios de aceite:
  - Dado `Clock` fixo, quando gero um access token, então `exp - iat` é 10 minutos, independentemente do fuso padrão da JVM (executar o teste com `-Duser.timezone=UTC` e `-Duser.timezone=Asia/Tokyo`).
  - Dado um token gerado com `Clock` 11 minutos antes, quando valido, então `validadeToken` retorna `null` (inválido).
  - Dado dois tokens gerados para o mesmo e-mail, então os `jti` diferem.
  - Dado o TTL definido por propriedade, quando altero `api.security.token.ttl`, então o `exp` acompanha.

### Tarefa 6 — Handler global de exceções e controllers sem try/catch genérico (#46)
- Arquivos/camadas:
  - `exceptions/RestExceptionHandle.java`: acrescentar handlers no formato `RestErrorMessage` para `AuthenticationException` (401), `AccessDeniedException` (403), `DataIntegrityViolationException` (409, mensagem genérica sem SQL), `MethodArgumentNotValidException`/`HandlerMethodValidationException`/`ConstraintViolationException` (400 com a lista de campos), `MaxUploadSizeExceededException` (413, usado na Tarefa 8), e `Exception` genérico (500 com mensagem fixa, `log.error` com stack no servidor). Os handlers de `AuthenticationException` e `AccessDeniedException` entram **no mesmo commit** do `Exception` genérico, senão ele captura essas exceções e devolve 500. Sobrescrever `handleExceptionInternal` para que as exceções padrão de `ResponseEntityExceptionHandler` (JSON inválido, parâmetro ausente, etc.) também saiam como `RestErrorMessage` e não como `ProblemDetail`.
  - Novo record para o corpo de validação (por exemplo `RestValidationErrorMessage(HttpStatus status, String message, List<FieldErrorDTO> errors)`) sem alterar o construtor atual de `RestErrorMessage`.
  - Nova exceção de domínio para falha em integração externa (por exemplo `ExternalServiceException`, mapeada para 502), usada pelo `getConnectToken` quando a Pluggy responde erro ou lança `IOException`.
  - `pluggy/controller/PluggyController.java`: remover os `try/catch` de `getConnectToken` (linhas 47-62), `saveItem` (70-78) e `webhook` (88-94); remover `e.printStackTrace()`; o `ForbiddenException` deixa de precisar de `catch/rethrow`. O webhook segue devolvendo 401 sem corpo quando o token é inválido.
  - `user/controller/UserController.java`: remover o `try/catch` (58-63) em `uploadPhoto` (a lógica de autorização/validação vem na Tarefa 8); corrigir Swagger: 401 para 404 nas linhas 54, 72, 100 e 115 e remover o 500 documentado.
- Testes: `RestExceptionHandleTest` com `MockMvc` `standaloneSetup` e um controller de teste que lança cada exceção; atualizar `PluggyControllerTest` e `UserControllerTest` (o teste `uploadPhoto_whenServiceThrowsException_shouldReturnInternalServerError` que espera "Error processing photo" passa a esperar o corpo genérico; ajustar na Tarefa 8 junto com o restante).
- Critérios de aceite:
  - Dado um `BadRequestException` em `POST /pluggy/save-item`, quando chamo, então o status é 400 com `RestErrorMessage`.
  - Dado um `NotFoundException` em `POST /pluggy/save-item`, então o status é 404.
  - Dado uma `RuntimeException("segredo interno")`, quando lançada em qualquer rota, então o status é 500, o corpo é genérico e não contém "segredo interno" nem stack trace.
  - Dado um corpo inválido (campo `@NotBlank` vazio), então 400 com a lista de campos inválidos.
  - Dado um `AccessDeniedException`, então 403 JSON; dado um `BadCredentialsException`, então 401 JSON.
  - Dado um `DataIntegrityViolationException`, então 409 sem expor SQL ou nome de constraint.
  - Dado falha da Pluggy em `GET /pluggy/connect-token`, então 502 com corpo genérico.

### Tarefa 7 — Fluxo de 2FA autentica o usuário no /auth/verify-2fa (#38)
- Arquivos/camadas:
  - `config/jwt/PreAuthTokenJwt.java`: adicionar o claim `type=pre_auth` na geração; `validatePreAuthToken` deve exigir o claim e **retornar `null`** (não lançar `RuntimeException`) para token inválido, expirado ou sem o claim (linha 43). `RefreshTokenJwt`/`AcessTokenJwt` permanecem com segredos distintos.
  - `config/security/PreAuthTokenFilter.java`: buscar o `User` pelo e-mail (via `UserRepository` ou `UserDetailsService`), popular o `SecurityContext` com `UsernamePasswordAuthenticationToken(user, null, [ROLE_PRE_AUTH])`; remover `System.out.println("erro no preauth")` (linha 43); usar a mesma extração `substring(7)` da Tarefa 4; ausência/invalidez do token ou usuário inexistente segue sem autenticação (a cadeia responde 401 pelo entry point).
  - `config/security/SecurityConfig.preAuthSecurityFilterChain`: trocar `anyRequest().authenticated()` por `anyRequest().hasRole("PRE_AUTH")` e registrar o mesmo `AuthenticationEntryPoint`/`AccessDeniedHandler` da Tarefa 4.
  - `auth/service/TwoFactorCodeService.validTwoFactorCode` (linhas 53-70): código inexistente, inválido ou expirado lança `BadCredentialsException` com a mesma mensagem fixa nos três casos (tratada como 401 pelo handler da Tarefa 6); remover o ramo morto de `AuthService.verifyTwoFactorCode` (linhas 79-81).
  - Swagger de `AuthController.verifyTwoFactorCode` já documenta 401; conferir.
- Testes: teste de slice web com a cadeia real (usa os dois filtros); `TwoFactorCodeServiceTest`; ajuste de `AuthServiceTest` e `AuthControllerTest` se referenciarem a exceção antiga.
- Critérios de aceite:
  - Dado um pre-auth token válido e o código correto, quando chamo `POST /auth/verify-2fa`, então recebo 200 com access e refresh token (usuário de teste com `twoFactorEnabled=true`).
  - Dado um pre-auth token inválido, expirado ou ausente, quando chamo `POST /auth/verify-2fa`, então recebo 401 (não 500).
  - Dado um pre-auth token, quando chamo `GET /users/{id}`, então recebo 401.
  - Dado um access token, quando chamo `POST /auth/verify-2fa`, então recebo 401.
  - Dado um código errado, e dado um código expirado, quando chamo `POST /auth/verify-2fa`, então recebo 401 nos dois casos, com o mesmo corpo.
  - Dado a execução do filtro, então não há saída em `System.out`.

### Tarefa 8 — Foto de perfil: autorização e validação de arquivo (#37)
- Arquivos/camadas:
  - `user/controller/UserController.uploadPhoto`: receber `@AuthenticationPrincipal User user` e repassar ao service; remover o `@P("id")` solto e o `try/catch` (já tratado na Tarefa 6); Swagger: 400, 401, 403, 404, 413.
  - `user/service/SavePhotoService.updateUserPhoto(UUID, MultipartFile, User)`: chamar `authService.validateUser(userId, authenticatedUser)` (dono ou ADMIN; os demais recebem 403) antes de qualquer acesso ao MinIO; validar o arquivo antes de criar bucket ou enviar: não vazio; tamanho máximo (5 MB, por propriedade); `Content-Type` em {`image/jpeg`, `image/png`, `image/webp`}; extensão do nome original presente e em {`jpg`, `jpeg`, `png`, `webp`} (nome `null` ou sem ponto vira `BadRequestException`, nunca `StringIndexOutOfBoundsException`); conferência de magic bytes (JPEG `FF D8 FF`; PNG `89 50 4E 47 0D 0A 1A 0A`; WebP `RIFF....WEBP`) coerente com o tipo declarado; a extensão gravada no objeto sai do tipo detectado, não do nome enviado.
  - URL pública: `minio.public-url=${MINIO_PUBLIC_URL:http://localhost:9000}` em `application.properties`; a URL gravada é `<public-url>/<bucket>/<path>`, sem barra duplicada. Adicionar `MINIO_PUBLIC_URL` a `.env.example` e `docker-compose.yml`. Não definir política de bucket nem URL pré-assinada (decisão pendente).
  - `spring.servlet.multipart.max-file-size=5MB` e `spring.servlet.multipart.max-request-size=6MB`; `MaxUploadSizeExceededException` tratada com 413 (Tarefa 6).
  - Testes: mover `updateUserPhoto_Success` e `updateUserPhoto_UserNotFound_ShouldThrowNotFoundException` de `UserServiceTest` (linhas 255-297) para o novo `SavePhotoServiceTest`; atualizar `UserControllerTest` (linhas 230-272) para exercitar 403/400/404 via `RestExceptionHandle`, e usar bytes reais de PNG/JPEG nos arquivos de teste (o conteúdo `"image-content"` passa a ser rejeitado no service).
- Critérios de aceite:
  - Dado o usuário A autenticado, quando faz `PATCH /users/{idB}/photo`, então recebe 403 e o MinIO não é chamado.
  - Dado um ADMIN autenticado, quando faz `PATCH /users/{idB}/photo` com PNG válido, então recebe 200 e `photoUrl` do usuário B é atualizado.
  - Dado o dono com PNG válido, quando envia, então recebe 200 e `photoUrl` começa com o valor de `minio.public-url`.
  - Dado um arquivo `.exe` ou `Content-Type: text/plain`, quando enviado, então recebe 400.
  - Dado um arquivo sem extensão, ou com `getOriginalFilename() == null`, quando enviado, então recebe 400 (não 500).
  - Dado um arquivo `.png` cujo conteúdo não começa com a assinatura PNG, quando enviado, então recebe 400.
  - Dado um arquivo maior que o limite, então recebe 413 (ou 400, conforme decidido) sem erro 500.
  - Dado um usuário inexistente (por um ADMIN), então 404 (o Swagger não documenta mais 401).

### Tarefa 9 — TransactionsRepository.findByAccount com @Param correto (#41)
- Arquivos/camadas:
  - `pluggy/repository/TransactionsRepository.java`: `@Param("accounts")` em `findByAccount` (linhas 23-24); remover `findByIds` (linhas 20-21; sem uso, retorno `List<String>` incompatível com `SELECT t`).
  - `pluggy/service/WebhookService.updateTransicional` (linha 102): se `ExistingAccount` estiver vazia, não chamar o repositório e usar `Set.of()` (ou `return`, já que não há contas para consultar).
  - Novo teste de repositório `TransactionsRepositoryTest` (`@DataJpaTest`, H2).
- Testes: `findByAccount_withAccounts_returnsPluggyIds`; `findByAccount_ignoresOtherAccounts`; teste de `WebhookServiceTest` para lista de contas vazia (o repositório não é chamado).
- Critérios de aceite:
  - Dado um item com 2 contas e transações com `pluggyTransactionsId` "t1" e "t2", quando chamo `findByAccount(contas)`, então devolve `{"t1","t2"}`.
  - Dado transações de uma terceira conta, então elas não aparecem no resultado.
  - Dado uma lista de contas vazia, quando `updateTransicional` roda, então não há erro e `findByAccount` não é invocado.
  - Dado o contexto Spring, então não há `findByIds` em `TransactionsRepository`.

### Tarefa 10 — Webhook salva transações completas e trata erro da Pluggy (#42)
- Arquivos/camadas:
  - `pluggy/service/WebhookService.java`: extrair um único `toEntity(dto, account, ...)` usado por `updateTransicional` (linhas 117-127) e `saveTransactions` (212-225): `date` (`OffsetDateTime.parse(dto.getDate())`, com tratamento de `null`), `category` com default `"Others"` quando `null`/vazia, `type` padronizado (o dev confirma no SDK se vale o nome do enum ou `getValue()`; usar sempre o mesmo e `null`-safe), `monthYear` derivado da **data da transação** no fuso `America/Sao_Paulo` (hoje é o mês atual do servidor), `amount` com `BigDecimal.valueOf`.
  - `updateAccount` (linha 49): checar `isSuccessful()` e `body() != null` (e `getResults() != null`), lançando `BadRequestException` como `saveAccount` faz (linhas 168-171); preferir um helper compartilhado. `updateTransicional` já trata a resposta v2 não bem-sucedida; manter.
  - Deduplicar também dentro do mesmo payload (filtrar por `pluggyTransactionsId` e adicionar ao conjunto de existentes ao mapear).
- Testes: ampliar `WebhookServiceTest`: transação nova com data preenchida; categoria nula vira `Others`; tipo igual nos dois caminhos; erro 5xx em `getAccounts` lança `BadRequestException` (sem NPE); duas transações com mesmo id no payload resultam em uma. Usar `ArgumentCaptor` sobre `saveAll`.
- Critérios de aceite:
  - Dado um webhook `ITEM_UPDATED` com transação nova, quando processado, então a transação é salva com `date` não nulo.
  - Dado uma categoria nula na Pluggy, então é salva como `Others`, nos dois caminhos (webhook e importação inicial).
  - Dado o mesmo tipo de transação, então `type` é gravado com o mesmo valor em `updateTransicional` e `saveTransactions`.
  - Dado um erro 5xx da Pluggy em `getAccounts`, então é lançada `BadRequestException` (400 via handler) em vez de NPE.
  - Dado uma transação de março processada em abril, então `monthYear` é `03/<ano>`.

### Tarefa 11 — GET /transactional/{id} funcional e só para o dono (#43)
- Arquivos/camadas:
  - `pluggy/controller/TransactionalController.java` (linhas 50-51): `@PathVariable("id") UUID id`; adicionar `@Tag/@Operation/@ApiResponse` (200, 401, 404) em `findById` e em `calculateSumAndAvg`.
  - `pluggy/service/TransactionsService.java` (linha 86): `findByUserIdAndTransactionId(user.getId(), transactionId)` (ordem dos argumentos conforme a assinatura em `TransactionsRepository.java:64`). Nenhum bypass de ADMIN: outro dono ou ADMIN recebem `NotFoundException` (404).
- Testes: `TransactionalControllerTest` (`findById` 200 e 404 via `RestExceptionHandle`) e `TransactionalServiceTest` (`findTransactionById_owner_returnsDto`, `findTransactionById_otherUser_throwsNotFound`, `findTransactionById_admin_throwsNotFound`, verificando com `verify` a ordem dos argumentos passados ao repositório). Teste de repositório opcional para `findByUserIdAndTransactionId` (H2).
- Critérios de aceite:
  - Dado uma transação do usuário A, quando A faz `GET /transactional/{id}`, então recebe 200 com o DTO.
  - Dado a transação de A, quando B faz o mesmo GET, então recebe 404.
  - Dado a transação de A, quando um ADMIN faz o GET, então recebe 404.
  - Dado um id inexistente, então 404; dado um id que não é UUID, então 400.
  - Dado o service chamado com `(transactionId, user)`, então o repositório recebe `(user.getId(), transactionId)`.

### Tarefa 12 — BudgetService.findById valida o dono do budget (#44)
- Arquivos/camadas:
  - `pluggy/service/BudgetService.java` (linhas 164-172): remover `authService.validateUser(id, currentUser)`; carregar o budget e comparar `budget.getUser().getId()` com `currentUser.getId()`; se for de outro usuário (inclusive ADMIN), lançar `NotFoundException` (404). Alternativa equivalente: nova query `findByIdAndUserId`. Cuidar de `LAZY`: comparar via `getUser().getId()` dentro da transação `readOnly`.
  - `pluggy/controller/BudgetController.java`: acrescentar anotações Swagger (200, 401, 404).
- Testes: em `BudgetServiceTest`: `findById_owner_returnsBudget`, `findById_otherUser_throwsNotFound`, `findById_admin_throwsNotFound`, `findById_missing_throwsNotFound`; em `BudgetControllerTest`: `GET /budget/{id}` 200 e 404.
- Critérios de aceite:
  - Dado um budget do usuário A, quando A faz `GET /budget/{id}`, então recebe 200 (antes: 403 sempre).
  - Dado o mesmo budget, quando B faz GET, então recebe 404.
  - Dado o mesmo budget, quando um ADMIN faz GET, então recebe 404.
  - Dado um id inexistente, então 404.

### Tarefa 13 — /transactional/calculate sem ArithmeticException nem NPE (#45)
- Arquivos/camadas:
  - `pluggy/domain/dto/TransactionalCategoryAmountRequestDTO.java`: `@NotEmpty` em `category` (hoje `@NotBlank` em `List<String>`, linha 12-13), `@NotNull` em `startDate` e `endDate` (decisão: datas obrigatórias, sem default).
  - `pluggy/controller/TransactionalController.calculateSumAndAvg` (linhas 55-59): `@Valid` no parâmetro.
  - `pluggy/service/TransactionsService.calculateAvgAndSUM` (linhas 61-82): validar `startDate <= endDate` com `BadRequestException`; `divide(BigDecimal.valueOf(newRange), 2, RoundingMode.HALF_UP)` (linha 77).
  - `pluggy/repository/TransactionsRepository.calculateAVGAndSUM` (linhas 40-56): remover os `:startDate IS NULL` / `:endDate IS NULL` (datas agora obrigatórias), eliminando o risco de tipo de parâmetro nulo no PostgreSQL.
- Testes: `TransactionalServiceTest` (soma 100.00 em 3 meses = 33.33; 1 mês; `startDate > endDate` lança 400; lista vazia do repositório devolve lista vazia); `TransactionalControllerTest` (400 para `startDate` nulo, `category` vazia, datas invertidas; 200 válido); `@DataJpaTest` para `calculateAVGAndSUM` (opcional, JPQL simples).
- Critérios de aceite:
  - Dado uma soma de 100.00 em um intervalo de 3 meses, quando calculo, então a média é 33.33 e não há `ArithmeticException`.
  - Dado `startDate` nulo ou `endDate` nulo, quando chamo `GET /transactional/calculate`, então recebo 400 (não 500).
  - Dado `category` vazia ou ausente, então 400.
  - Dado `startDate` posterior a `endDate`, então 400.
  - Dado um intervalo no mesmo mês, então o divisor é 1.

### Tarefa 14 — Cálculo correto de budgets e job diário idempotente (#47)
- Arquivos/camadas:
  - `pluggy/service/BudgetService.java`:
    - `generateYearMonth()` (linhas 141-145): `YearMonth.now(clock.withZone(SAO_PAULO))`, com `Clock` injetado (bean da Tarefa 5) e constante `ZoneId.of("America/Sao_Paulo")`.
    - Período da média: 3 meses fechados anteriores ao mês atual, `start = 1º dia (mês atual - 3) 00:00 SP`, `end = 1º dia do mês atual 00:00 SP`; `createBudget()` deixa de usar `OffsetDateTime.now().minusMonths(3)` (linha 53).
    - Transação por lote: remover `@Transactional` do job (linhas 49-50 e 99-100) e processar cada lote em uma transação própria, via `TransactionTemplate` ou componente separado (o `@Transactional` interno de `saveBudgets` hoje não é aplicado por ser auto-invocação).
    - Job diário (`updateBudget`): corrigir a variável `tomorrow` (é ontem, linha 105), recalcular o total de despesas do mês de "ontem" no intervalo `[1º dia do mês, hoje 00:00)` e **gravar** o valor (não somar ao anterior). Rodar duas vezes no mesmo dia mantém o mesmo valor. Como roda às 01:00, no dia 1º recalcula e fecha o mês anterior.
  - `pluggy/repository/TransactionsRepository.calculateMedia` (linhas 26-38): trocar o parâmetro `date` por `(start, end)`, `WHERE t.date >= :start AND t.date < :end`; despesas somadas como positivas (`-SUM` das `amount < 0`) e receitas das `amount > 0`.
  - `pluggy/repository/BudgetRepository.updateDayliExpensesForUsers` (linhas 20-46): remover a query nativa `UPDATE ... FROM` (não roda em H2 e acumula). Substituir por uma consulta JPQL de agregação (soma de despesas por usuário no intervalo) e atualização das entidades `Budget` do mês, ou por JPQL `@Modifying` com subconsulta correlata; usuários sem despesa no intervalo ficam com `0`.
  - `pluggy/repository/BudgetRepository`: nova busca em lote dos budgets do mês para uma lista de usuários (para atualizar em vez de duplicar na repetição do job mensal).
- Testes: reescrever os testes de `BudgetServiceTest` ligados ao job (`createSucessfullyBudgets`, `usersWithoutTransactions`, `updateExpenses`), com `Clock` fixo e JVM em UTC; novo `@DataJpaTest` de `TransactionsRepository.calculateMedia` e da agregação de despesas (H2).
- Critérios de aceite:
  - Dado transações de 30, 60 e 90 reais nos 3 meses fechados anteriores (R$ 180 de despesa), quando `createBudget` roda, então `monthForecast` é 60.00 (positivo) e `expectedReturns` é a média das receitas.
  - Dado transações do mês corrente e de mais de 3 meses atrás, então não entram na média.
  - Dado o job diário executado 2 vezes no mesmo dia, então `monthExpenses` permanece igual.
  - Dado despesas (valores negativos na Pluggy), então `monthExpenses` e `monthForecast` ficam positivos.
  - Dado `Clock` em `2026-01-01T02:00:00Z` (23:00 de 31/12 em São Paulo) e JVM em UTC, então `monthYear` é `12/2025`.
  - Dado um lote com falha, então os lotes anteriores já confirmados permanecem (transação por lote).

### Tarefa 15 — Budget para todo usuário no mês e unicidade (usuário, mês) (#48)
- Arquivos/camadas:
  - `pluggy/domain/entity/Budget.java` (linhas 18-19): `@Table(name = "budget", uniqueConstraints = @UniqueConstraint(name = "uk_budget_user_month", columnNames = {"users_id", "month_year"}))`. Sem migration; registrar na #54 a criação de `UNIQUE (users_id, month_year)` (comentário no PR, não no código).
  - `pluggy/service/BudgetService.saveBudgets` (linhas 66-83): iterar sobre **todos** os usuários do lote (não só os retornados por `calculateMedia`), criando budget zerado para quem não tem transações; se já existe budget do mês para o usuário, atualizar `monthForecast`/`expectedReturns` (upsert) em vez de inserir outro.
  - `pluggy/service/BudgetService.defineBudget` (linhas 124-139): se não houver budget do mês, criar um zerado sob demanda (em vez de 404 "Not Found budget") e definir `monthBudget`; em caso de `DataIntegrityViolationException` por corrida com o job ou cadastro, reconsultar uma vez.
  - `pluggy/repository/BudgetRepository.findBudgetByUserAndMonthYear` (linha 49): devolver `Optional<Budget>`.
  - `createBudgetByUser` (cadastro): passa a ser idempotente (não duplica).
- Testes: `@DataJpaTest` para a unicidade (segunda inserção com o mesmo `(user, monthYear)` lança `DataIntegrityViolationException`); `BudgetServiceTest`: usuário antigo sem transações recebe budget zerado, usuário com budget já existente é atualizado e não duplicado, `defineBudget` cria sob demanda. O teste existente `usersWithoutTransactions` passa a usar o resultado real de `calculateMedia` (lista vazia para esses usuários), pois hoje ele mascara o bug devolvendo DTOs zerados.
- Critérios de aceite:
  - Dado um usuário criado há 2 meses sem transações, quando o job mensal roda, então existe um budget do novo mês com `monthForecast`, `monthExpenses` e `expectedReturns` iguais a zero.
  - Dado um budget já existente para `(usuário, mês)`, quando o job mensal roda de novo, então continua existindo um único budget (atualizado).
  - Dado uma tentativa de inserir budget duplicado para o mesmo usuário e mês, então a constraint é respeitada; via API, o resultado é 409 (não 500) pelo handler da Tarefa 6.
  - Dado um usuário sem budget do mês, quando chama `POST /budget` com um valor, então recebe 200 com o budget criado e `monthBudget` definido (antes: 404).
  - Dado `BudgetRepository.findBudgetByUserAndMonthYear`, quando há 0 budgets, então devolve `Optional.empty()`.

## Divisão em commits e PRs

O `dev` não faz commit; quem orquestra commita ao fim de cada tarefa (Conventional Commits em inglês, sem menção de autoria por IA). Sugestão de PRs (cada um deve passar `./mvnw clean verify` antes do merge):

| PR | Branch sugerida | Tarefas / issues | Commits sugeridos |
|---|---|---|---|
| A. Build e startup | `fix/phase0-startup` | 1, 2, 3 (#34, #35, #36) | `fix(ia): correct IaRepository generics and Ia mapping (#34)`; `fix(infra): remove spring-data-redis override and fix chat memory config (#35)`; `test: make contextLoads deterministic without secrets (#36)` |
| B. Segurança base | `fix/phase0-security` | 4, 5, 6, 7 (#40, #39, #46, #38) | `fix(security): return 401/403 JSON and survive missing users in filter (#40)`; `fix(auth): compute JWT expiry with Instant and Clock (#39)`; `fix(exceptions): complete global handler, drop generic try/catch (#46)`; `fix(auth): authenticate pre-auth token on verify-2fa (#38)` |
| C. Foto de perfil | `fix/phase0-photo-upload` | 8 (#37) | `fix(user): authorize and validate profile photo upload (#37)` |
| D. Pluggy e transações | `fix/phase0-pluggy-transactions` | 9, 10, 11, 12, 13 (#41, #42, #43, #44, #45) | um commit por issue, `fix(pluggy): ...` / `fix(budget): ...` |
| E. Budgets | `fix/phase0-budgets` | 14, 15 (#47, #48) | `fix(budget): correct 3-month average and make daily job idempotent (#47)`; `fix(budget): ensure monthly budget per user and unique (user, month) (#48)` |

Ordem de merge: A, depois B, depois C, D e E (C, D e E dependem de A e B; D e E são independentes entre si, exceto que E usa o `Clock` e o handler de B). O PR A é o gate: sem ele verde, nenhum outro pode ser validado pelo CI. Fechar as issues com `Closes #NN` no PR correspondente e marcar o checklist do épico #29. Ao final, sugerir atualizar `CLAUDE.md` ("Cuidados conhecidos" sobre `contextLoads`/Redis e 2FA) e as ADR-004/005 (fora de `docs/specs`, portanto fora do escopo deste agente).

## Riscos e perguntas em aberto

### Riscos
- **Jackson 3 / Boot 4 no Redis e no JSON.** `GenericJackson2JsonRedisSerializer` é Jackson 2; Boot 4 usa Jackson 3 (`tools.jackson`). Mitigação: remover o `RedisTemplate` customizado (nada o usa) na Tarefa 2. O `RedisChatMemoryRepository` do Spring AI 2.0.0 tem a própria serialização; validar manualmente com Redis real. O pom ainda declara `com.fasterxml.jackson.core:jackson-databind` (Jackson 2); confirmar se algo no projeto o exige (Pluggy SDK usa Gson) antes de remover, e não injetar o `ObjectMapper` de Jackson 2 nos handlers das Tarefas 4 e 7 sem checar que o bean existe.
- **`contextLoads` depende de Redis e Gemini.** O `RedisChatMemoryRepository` e `spring-ai-redis-store` podem abrir conexão e criar índice na inicialização. Mitigação na Tarefa 3: mocks (`@MockitoBean`) ou exclusão de autoconfiguração no perfil de teste; sem Testcontainers nesta fase.
- **springdoc 2.8.5 com Boot 4.** Versão da linha Boot 3; pode quebrar o startup ou o Swagger. Verificar na Tarefa 3. Se quebrar, subir para a linha 3.x compatível com Boot 4 (mudança mínima, registrada no PR A).
- **Dependências de teste do Boot 4 (slices).** `@DataJpaTest`/`@WebMvcTest` podem exigir starters de teste adicionais. Mitigação: adicioná-los com escopo `test` na primeira tarefa que os usar (Tarefa 1) e reaproveitar. Fallback: Mockito puro.
- **Handler genérico de `Exception` na #46** pode transformar 401/403 em 500 se os handlers de `AuthenticationException`/`AccessDeniedException` não entrarem junto (coberto nos critérios).
- **Mudanças de contrato:** `GET /budget/{id}` de outro usuário passa de 403 para 404; `verify-2fa` com código errado passa de 404 para 401; login com e-mail inexistente passa de 404 para 401; `PATCH /users/{id}/photo` muda a assinatura do service. Clientes/front precisam ser avisados.
- **H2 x PostgreSQL:** diferenças de fuso/`timestamptz` e do `UPDATE ... FROM` nativo; mitigadas por JPQL e adiadas para a #59 (Testcontainers).
- **Corrida entre job mensal, job diário e cadastro** ao criar o budget do mês: coberta pela constraint única + tratamento de `DataIntegrityViolationException` (Tarefa 15).
- **Webhook e retry da Pluggy:** erros agora retornam 4xx/5xx com corpo genérico; se a Pluggy reenviar em caso de non-2xx, `Item` desconhecido (404) pode gerar reenvios.
- **Segredo na URL do webhook** (`getConnectToken` envia `?token=`) e **ausência de rate limit no 2FA** (código de 6 dígitos): conhecidos, fora da fase.

### Perguntas em aberto

Nenhuma pergunta bloqueia o início da implementação. A Tarefa 3 pode revelar incompatibilidades de biblioteca (springdoc, Spring AI/Redis) que exijam um ajuste de dependência; isso será tratado dentro do PR A.

Não bloqueantes (o `dev` segue o default indicado e registra no PR):
1. **#37 — bucket público x URL pré-assinada.** Default da fase: apenas `minio.public-url`; sem política de bucket e sem pré-assinatura. Decisão pendente da issue; em ambientes com bucket privado a foto não carrega no navegador até decidir.
2. **#35 — remover `spring-ai-redis-store`?** Nenhum código usa vector store. Default: remover; se o ADR-007 (forecast/autocategorização no Java) prever RAG com Redis, reintroduzir quando for necessário.
3. **#46 — falha da Pluggy em `connect-token`.** Default: `ExternalServiceException` mapeada para 502 com mensagem genérica.
4. **#46 — webhook com item desconhecido.** Default: 404. Alternativa: responder 200 para evitar reenvio da Pluggy.
5. **#42 — valor canônico de `type`.** Default: o mesmo valor nos dois caminhos; o `dev` confere no SDK se é o nome do enum ou `getValue()` e documenta. `monthYear` da transação passa a vir da data da transação (SP), não do mês atual.
6. **#45 — sinal em `/transactional/calculate`.** Hoje soma só `amount < 0` e devolve valores negativos, em contraste com a convenção positiva do budget (#47). Default: manter o contrato atual da rota; avaliar devolver valores positivos junto com a #61.
7. **#47 — divisor da média.** Default: sempre 3 (como no código atual), mesmo que o usuário tenha menos de 3 meses de histórico. Alternativa: dividir pelo número de meses com dados.
8. **#37 — limite de tamanho e resposta ao exceder.** Default: 5 MB, resposta 413.
9. **CI — JDK 25 x `java.version=21`.** Default: alinhar o CI com 21 na Tarefa 3, salvo motivo contrário.
10. **#38 — limite de tentativas do código 2FA.** Fora da fase (#50); sem rate limit, o código de 6 dígitos é vulnerável a força bruta quando o 2FA for habilitado (#69).
