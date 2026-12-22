# Finanças

API backend de finanças pessoais: autenticação JWT com 2FA, gestão de usuários, Open Finance via Pluggy (contas, transações, orçamentos e webhook), previsão de gastos e assistente de IA (Google Gemini via Spring AI).

## Stack

- Java 21 e Spring Boot 4 (Web, Data JPA, Security, Validation, Mail), Maven Wrapper
- PostgreSQL 15 (execução) e H2 (somente testes unitários e de slice)
- Redis 8 ou Redis Stack (memória do chat, exige busca e JSON) e MinIO (fotos de perfil)
- Flyway (migrations) e Testcontainers (testes `*IT`)
- Spring AI com Google Gemini e SDK `ai.pluggy:pluggy-java`
- springdoc-openapi (Swagger) e Lombok

## Pré-requisitos

- JDK 21 (para rodar fora do Docker) e Docker com Docker Compose
- Credenciais do GitHub Packages: o SDK `pluggy-java` é baixado de lá. Crie um token pessoal com permissão `read:packages` e declare o servidor `github` no `~/.m2/settings.xml`:

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>SEU_USUARIO_GITHUB</username>
      <password>SEU_TOKEN</password>
    </server>
  </servers>
</settings>
```

Para o build via Docker, `GITHUB_ACTOR` e `GITHUB_TOKEN` entram pelo `.env` ou pelo shell (veja abaixo).

## Configuração

A aplicação lê as variáveis de ambiente ou um arquivo `.env` na raiz.

```bash
cp .env.example .env
```

Preencha os valores no `.env` (nunca o versione). Grupos de chaves de `.env.example`:

| Grupo | Chaves |
|---|---|
| Banco | `DB_URL`, `DB_HOST` (nome do banco), `DB_USER`/`DB_PASS` (dono do schema, usado pelo Flyway), `DB_APP_USER`/`DB_APP_PASS` (login da aplicação; `DB_APP_USER` deve ser `financas_app`) |
| JWT | `acess_jwt_secret`, `refresh_jwt_secret`, `pre_auth_token` (três segredos distintos) |
| IA | `GEMINI_KEY` |
| E-mail | `MAIL_HOST`, `MAIL_PORT`, `MAIL_USER`, `MAIL_PASS` (`MAIL_FROM` é opcional) |
| Pluggy | `CLIENT_ID`, `CLIENT_SECRET`, `PLUGGY_WEBHOOK_SECRET`, `PLUGGY_WEBHOOK_URL` (vazia desabilita o webhook) |
| Redis | `SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT`, `SPRING_DATA_REDIS_PASSWORD` (vazia no Redis local), `SPRING_AI_CHAT_MEMORY_REDIS_TTL` |
| MinIO | `MINIO_URL`, `MINIO_PUBLIC_URL`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` |
| Web | `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS` |
| Build Docker | `GITHUB_ACTOR`, `GITHUB_TOKEN` |

Segredos ausentes derrubam o boot de propósito. Detalhes dos papéis do banco e das migrations estão no [runbook](docs/runbook/banco-rls-e-migrations.md).

## Como rodar

### Com Docker Compose

```bash
docker compose up
```

Sobe PostgreSQL (porta 5434 no host), Redis, MinIO (API em 9000, console em 9001) e a API (porta 8080). O compose é só para desenvolvimento local. O usuário `financas_app` é criado por `docker/postgres/init/01-roles.sh` apenas em volume novo; se você já tinha um volume `pg_data` antigo, recrie-o uma vez.

### Sem Docker para a API

Suba as dependências (`docker compose up db redis minio`) e rode:

```bash
./mvnw spring-boot:run
```

## Profiles (ADR-012)

Sem profile, o comportamento é o seguro: Swagger e CORS desligados. Use `SPRING_PROFILES_ACTIVE`:

| Profile | Efeito |
|---|---|
| (nenhum) / `prod` | Swagger/OpenAPI desligados, CORS e `FRONTEND_URL` vazios até serem configurados, sem detalhes de erro nas respostas |
| `dev` | Liga Swagger, `show-sql` e CORS para `http://localhost:5173`. O `docker compose` já usa `dev` por padrão |

Veja a [ADR-012](docs/adr/012-profiles-e-configuracao-por-ambiente.md).

## Documentação da API

- Swagger UI em `/swagger-ui` e OpenAPI em `/v3/api-docs`, **somente no profile `dev`** (ex.: `http://localhost:8080/swagger-ui`).
- Health em `/actuator/health`.

## Testes

```bash
./mvnw test                               # unitários e de slice (H2), sem Docker e sem *IT
./mvnw -Dtest=AccountServiceTest test     # uma classe
./mvnw clean verify                       # o que o CI roda em PRs; inclui os *IT (exige Docker)
```

## Mapa de pacotes

Código em `src/main/java/com/example/financas/<feature>/`, cada feature com `controller/`, `service/`, `repository/`, `domain/dto/` e `domain/entity/`.

| Pacote | Responsabilidade |
|---|---|
| `auth` | Login, refresh, 2FA, recuperação de senha e checagens de autorização |
| `user` | CRUD de usuário e foto de perfil (MinIO) |
| `pluggy` | Integração Open Finance: itens, contas, transações, orçamentos, previsão e webhook |
| `category` | Categorias padrão e do usuário, sugestão de categoria |
| `ia` | Assistente de IA (chat com memória no Redis) e insights |
| `config` | Segurança (filtros e JWT), relógio e acesso ao banco |
| `shared` | Exceções, e-mail, MinIO, normalização de e-mail/CPF e ciclo de vida da conta |

## Fluxos principais

- **Login:** `/auth/login` devolve access e refresh token, ou um token de pré-autenticação quando o 2FA está ligado; esse token só vale em `/auth/verify-2fa`.
- **Pluggy:** o usuário conecta um banco com o connect token, a API importa contas e transações de forma paginada e idempotente, e o webhook `/pluggy/webhook` (público, autenticado por segredo) dispara novas sincronizações.

## Documentação do projeto

- [Decisões de arquitetura (ADRs)](docs/adr/)
- [Runbook de banco, RLS e migrations](docs/runbook/banco-rls-e-migrations.md)
- [Especificações das fases](docs/specs/)
