# Runbook: banco de dados, RLS e migrations

Complementa a ADR-010. Público: quem sobe o ambiente, cria migrations ou investiga consultas que voltam vazias.

## 1. Papéis e variáveis do banco

| Papel | Uso | Variáveis |
|---|---|---|
| dono do schema (`financas_migrator` ou o usuário admin do ambiente) | só o Flyway | `DB_USER` / `DB_PASS` |
| `financas_app` | pool da aplicação; sem `SUPERUSER`, sem `BYPASSRLS`, não é dono das tabelas | `DB_APP_USER` / `DB_APP_PASS` |
| `financas_system` | `NOLOGIN`; assumido por `SET LOCAL ROLE` dentro de `SystemContext` | nenhuma |

- **`DB_APP_USER` deve ser exatamente `financas_app`.** A V2 concede os grants a esse nome; outro valor faz a aplicação subir sem permissão em nenhuma tabela.
- `DB_APP_PASS` precisa ser definida (não há valor padrão seguro). Chaves em `.env.example`; nunca commite o `.env`.
- Em produção, o dono do schema (`DB_USER`) precisa de `CREATEROLE` ou admin option sobre `financas_system` para executar a V2.
- O `RlsStartupGuard` derruba o boot se a conexão da aplicação for superusuário, tiver `BYPASSRLS` ou for dona das tabelas. Se o boot falhar com essa mensagem, confira `DB_APP_USER`.
- Não se usa `FORCE ROW LEVEL SECURITY`: a proteção depende de a aplicação não ser dona das tabelas.

## 2. Subir o ambiente do zero

```bash
docker compose down -v   # só se o volume pg_data já existe
docker compose up
```

O script `docker/postgres/init/01-roles.sh` cria os papéis **apenas em volume novo**. Quem já tinha o compose rodando antes do RLS precisa **recriar o volume `pg_data` uma vez** (`docker compose down -v`); isso apaga os dados locais.

Em produção, os papéis são criados manualmente (equivalente ao `01-roles.sh`) antes do primeiro deploy com esta versão.

## 3. Banco existente (baseline)

Bancos criados antes do Flyway (via `create-drop`/`update`) já têm o schema da V1. Faça o baseline **uma única vez**:

```
SPRING_FLYWAY_BASELINE_ON_MIGRATE=true
SPRING_FLYWAY_BASELINE_VERSION=1
```

O Flyway marca a V1 como aplicada sem executá-la e roda da V2 em diante. Depois do primeiro boot, remova as duas variáveis (o perfil `prod` mantém `baseline-on-migrate=false` por segurança). Antes, confirme que o schema real corresponde à V1; em dúvida, restaure um backup num banco novo e deixe o Flyway criar tudo.

## 4. Criar uma migration

1. Nome `V<N>__descricao_em_snake_case.sql`, `N` inteiro sequencial.
2. **Numeração pela ordem de merge:** `N` é o próximo número livre em `dev` no momento do merge. Se duas PRs disputam o mesmo número, a que mergear depois **renumera** (rebase e renomeie o arquivo antes de mergear). Migration já em `dev` ou `main` nunca é editada, renomeada nem apagada (o CI reprova); correção é migration nova.
3. Tabela nova: na mesma migration, `ENABLE ROW LEVEL SECURITY`, policies (usando `app.current_user_id()` e `app.is_admin()` da V3; policies do sistema são `TO financas_system`; `WITH CHECK` igual a `USING`) e grants para `financas_app`/`financas_system`. Tabela filha verifica o dono pela cadeia de FKs com `EXISTS`. O `RlsSchemaGuardIT` reprova tabela sem RLS.
4. ADMIN acessa só `users`; dados financeiros são do dono (outro usuário recebe 404).

## 5. Diagnosticar "zero linhas" ou "nada foi gravado"

Com RLS, falta de contexto não gera erro: as policies resolvem para falso e a consulta devolve **zero linhas** (ou o `INSERT` falha em `WITH CHECK`). O contexto (`app.current_user_id`, `app.current_role`) é definido pelo `RlsJpaTransactionManager` **no início de cada transação**.

Causas, em ordem de frequência:

1. **Consulta de repositório fora de transação dentro de `SystemContext.run`/`UserContext.runAs`.** Sem transação, o Spring Data usa uma conexão sem `set_config` e o RLS filtra tudo. **Lição aprendida: toda consulta de repositório chamada dentro de `SystemContext.run`/`UserContext.runAs` precisa de transação** (`@Transactional` no método do service chamado dentro do bloco, ou `TransactionTemplate` dentro do bloco). O contexto abre-se **fora** da transação e a transação começa **dentro** do bloco: `SystemContext.run` lança `IllegalStateException` se já houver transação ativa, porque o contexto só é lido ao iniciar a transação.
2. Thread diferente (`@Async`, `CompletableFuture`, job agendado): o `SecurityContext` não se propaga. Abra `UserContext.runAs(userId, ...)` ou `SystemContext.run(reason, ...)` na própria thread.
3. Rota sem usuário autenticado (login, refresh, recuperação, cadastro, webhook): precisa de `SystemContext` explícito.
4. Usuário errado: ADMIN não lê dados financeiros de ninguém.

Como confirmar: ative `logging.level.com.example.financas.config.db=DEBUG` e veja `Transacao em contexto de sistema: <reason>`; no Postgres, `SELECT application_name FROM pg_stat_activity` mostra `financas:<reason>` nas transações de sistema. Reproduza no `psql` como `financas_app`:

```sql
BEGIN;
SELECT set_config('app.current_user_id', '<uuid>', true), set_config('app.current_role', 'USER', true);
SELECT count(*) FROM account;
ROLLBACK;
```

## 6. Executar como sistema (com motivo)

```java
SystemContext.run("job:minha-tarefa", () -> servico.executa());   // servico.executa() é @Transactional
UserContext.runAs(userId, () -> servico.processa());               // processa como o dono
```

- `reason` é obrigatório; vai para o log e para `application_name`. Prefixo `auth:` loga em DEBUG (roda a cada requisição); demais em INFO.
- As classes autorizadas a chamar `SystemContext` são fixadas por `SystemContextCallersTest`. Incluir uma classe nova exige justificar na PR e atualizar a lista.
- Em SQL manual (suporte): `SET LOCAL ROLE financas_system;` dentro de uma transação, registrando o motivo em `SET LOCAL application_name = 'financas:<motivo>'`. Só com aprovação, e nunca por fora de transação.

## 7. Variáveis de produção pendentes

`FRONTEND_URL` e `CORS_ALLOWED_ORIGINS` ficam vazias por padrão em produção: a verificação de e-mail não envia o link e o front não consegue chamar a API até serem preenchidas. É intencional; preencha antes do deploy.

## Falha de TLS no boot

`SSL error: Remote host terminated the handshake` aparece de forma intermitente ao conectar pelo session pooler. O perfil `prod` repete a conexao (`spring.flyway.connect-retries` e `spring.datasource.hikari.initialization-fail-timeout`). Se todas as tentativas falharem, confira `DB_URL`, restricoes de rede e bloqueios de IP no provedor do banco.

## 8. Regra registrada: transação em contexto

Não há teste de arquitetura automático para "repositório chamado em contexto sem transação" (a análise estática de fluxo seria frágil). A defesa é: `SystemContextCallersTest` limita os chamadores, os ITs de RLS (`RlsHttpIT` e afins) rodam como `financas_app` e falham com zero linhas, e a revisão de PR verifica esta regra.
