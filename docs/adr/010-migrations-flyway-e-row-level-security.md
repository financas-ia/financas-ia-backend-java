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

## Implementação (blocos J, I e K)
- **V1** baseline; **V2** papéis e grants; **V3** funções auxiliares (`app.current_user_id()`, `app.is_admin()`); **V4** `auth_attempts` (limitador de força bruta; RLS só para o sistema, `financas_app` sem acesso direto); **V5** RLS das tabelas financeiras; **V6** RLS de `users` e das tabelas de autenticação (e revogação do `GRANT INSERT` transitório em `users`).
- `RlsJpaTransactionManager` (em `config/db`) aplica `set_config(..., true)` no início da transação, incluindo `application_name` com o motivo no contexto de sistema. `SystemContext.run(reason, ...)` e `UserContext.runAs(userId, ...)` definem o contexto explícito e **devem ser chamados fora de transação** (a transação começa dentro do bloco; do contrário lançam `IllegalStateException`). `SystemContextCallersTest` fixa as classes autorizadas.
- `RlsStartupGuard` falha o boot se a conexão for superusuário, `BYPASSRLS` ou dona das tabelas. **Não se usa `FORCE ROW LEVEL SECURITY`.**
- ADMIN só acessa `users`; não acessa dados financeiros (outro usuário recebe 404).
- **Lição aprendida:** consulta de repositório executada dentro de `SystemContext.run`/`UserContext.runAs` sem transação não recebe o contexto e retorna zero linhas, sem erro. Toda consulta nesses blocos precisa de transação. Não há teste de arquitetura automático para isso (seria frágil); a regra é coberta pelos ITs de RLS e pela revisão.
- Operação (papéis, `DB_APP_USER`, recriação do `pg_data`, baseline, numeração de migrations por ordem de merge e diagnóstico): `docs/runbook/banco-rls-e-migrations.md`.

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
- Operação da V2: o `GRANT INSERT` em `users` concedido a `financas_app` era transitório e é revogado na migration que liga o RLS em `users` (V6). Em produção, o dono do schema (`DB_USER`) precisa de `CREATEROLE` ou admin option sobre `financas_system` para executar a V2.
- Bancos existentes, criados com `create-drop`, precisam ser recriados ou receber baseline (`baseline-on-migrate` com `baseline-version=1`, uma única vez); o script de init de papéis só roda em volume novo (recriar `pg_data` no compose).
