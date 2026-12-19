# Normalização de e-mail e CPF (cadastro, login e demais entradas)

**Status:** Aprovada
**Issue:** a criar (sugestão: "Normalizar e-mail e CPF em todas as entradas")

**Momento de execução:** depois da onda 2 da Fase 1 (bloco I de RLS, V5/V6, e B3 em `auth/**` mergeados). Não iniciar antes, pelos conflitos de arquivo e de migration descritos abaixo.

## Decisões do usuário

1. Duplicatas após normalizar: a migration **falha listando os conflitos** e a resolução é manual.
2. CPF na API: devolvido **mascarado** (LGPD) em todas as respostas. A entrada continua aceitando CPF com ou sem máscara.
3. Não existe nenhum usuário na base: a migration pode exigir forma canônica **e** dígitos verificadores válidos, falhando se houver dado inválido.
4. O `subject` dos JWT continua sendo o e-mail; o lookup normaliza o subject.
5. Adotadas as propostas do PM para o restante: CPF continua imutável (sem atualização), sem tratamento de plus addressing nem de pontos do Gmail, limite de 254 caracteres para e-mail.

## Objetivo

Garantir que e-mail e CPF tenham uma única forma canônica no sistema inteiro: o mesmo usuário não pode existir duas vezes por diferença de caixa, espaços ou máscara, e login, recuperação de senha, 2FA e limitador de tentativas devem tratar `Ana@X.com`, ` ana@x.com ` e `ana@x.com` como a mesma identidade. O CPF nunca sai completo na API.

## Contexto atual

Verificado na main (V1..V4).

- **Cadastro** (`user/service/UserService.java:49-79`): `existsByCpf/existsByEmail` e `setCpf/setEmail` usam o valor cru do DTO. Nada de trim, lowercase ou remoção de máscara. As constraints `uk_users_email`/`uk_users_cpf` (`V1__baseline.sql:18-19`) são sensíveis a caixa e à máscara, então `A@x.com` e `a@x.com` coexistem, assim como `123.456.789-09` e `12345678909`.
- **DTOs:** `CreateUserDTO` valida `@Email` e `@CPF` (Hibernate, aceita com ou sem máscara). `UpdateUserDTO` (`:10-18`) não valida `email` e tem imports de `@CPF` não usados; CPF não é atualizável. `LoginDTO` tem `@Email`; `RecoveryPasswordDTO` só `@NotBlank`. `UserFilterDTO` recebe `email` e `cpf` crus.
- **Atualização** (`UserService.java:102-141`): unicidade via `findByEmail(data.email())` (sensível a caixa) em `SystemContext`, e `!data.email().equals(user.getEmail())`.
- **Login:** `AuthService.login` (`:72`) monta `UsernamePasswordAuthenticationToken(data.email(), ...)`; `AuthorizationService.loadUserByUsername` (`:22`) faz `findByEmail(username)` cru.
- **Tokens JWT:** o `subject` dos três tokens é o e-mail (`AcessTokenJwt:36`, `RefreshTokenJwt:35`, `PreAuthTokenJwt:40`). `SecurityFilter:36` e `PreAuthTokenFilter:47` chamam `loadUserByUsername(subject)`. `AuthService.refreshToken` (`:116`) usa `findByEmail`.
- **Recuperação de senha:** `AuthService.forgorPassword` (`:134`) usa `findByEmail(email)` cru: `ANA@x.com` não encontra a conta e nenhum e-mail sai.
- **Limitador** (`auth/security/AuthAttemptService.java:168-170`): já tem `normalize` privado (trim + `toLowerCase(Locale.ROOT)`) antes do SHA-256; uma segunda implementação a remover. `AuthController:48-61,73,79,105` passa e-mail cru (login) ou do banco (2FA).
- **Buscas:** `UserRepository` (`findByEmail`, `findByCpf`, `existsBy*`), `UserSpec.hasEmail/hasCpf` (`:21-31`, `builder.equal` cru; filtro de admin).
- **Saída:** `UserResponseDTO` (`:13,23`) devolve o CPF como armazenado, completo.
- **Banco:** `users.email` e `users.cpf` são `varchar(255)`, sem CHECK. O RLS de `users` virá em V6 (bloco I).

## Histórias de usuário

1. Como usuário, quero entrar com meu e-mail em qualquer combinação de maiúsculas/minúsculas ou com espaço sobrando e ainda assim autenticar.
2. Como usuário, quero recuperar a senha digitando o e-mail de qualquer forma e receber o e-mail de recuperação.
3. Como usuário, quero que o cadastro aceite CPF com ou sem pontuação e rejeite CPF com dígitos verificadores inválidos.
4. Como responsável pelo sistema, quero que não existam duas contas para o mesmo e-mail ou CPF por diferença de formatação, garantido também pelo banco.
5. Como admin, quero filtrar usuários por e-mail ou CPF digitando em qualquer formato.
6. Como titular dos dados, quero que meu CPF nunca seja devolvido completo pela API.
7. Como sistema, quero que o limitador de tentativas conte as falhas da mesma identidade como uma só chave, sem depender de cada chamador.

## Escopo

### Entra

- Classe utilitária única em `shared/` com a forma canônica (e-mail e CPF), validação de CPF e máscara de saída.
- Aplicação em toda entrada: cadastro, atualização, login, refresh (lookup por subject), recuperação de senha, 2FA, limitador, filtros de busca e filtro de admin.
- Validação: `@Email` também em `UpdateUserDTO` e `RecoveryPasswordDTO`; `@CPF` mantido no cadastro.
- CPF mascarado em todas as respostas da API.
- Migration que verifica e normaliza os dados existentes, falha em duplicata ou dado inválido e cria CHECKs.
- Retirada do `normalize` privado do `AuthAttemptService`.
- Testes unitários, de controller e IT da migration.

### Fora

- Troca de CPF (não existe e continua não existindo).
- Verificação de posse do e-mail (confirmação por link), alteração de e-mail com reautenticação.
- Normalização de telefone e demais campos.
- Mudança do `subject` dos JWT para o `id` do usuário.
- Plus addressing do Gmail, remoção de pontos, IDN/punycode: a forma canônica é só trim + lowercase.
- Criptografar ou fazer hash do CPF em repouso (o armazenamento continua em 11 dígitos em claro; a LGPD é atendida na saída da API e nos logs; evolução futura).

## Regras de negócio

**Forma canônica**

- E-mail: `trim()` + `toLowerCase(Locale.ROOT)`. Sem remoção de `+tag` nem de pontos. Máximo 254 caracteres.
- CPF: remover tudo que não é dígito; exatamente 11 dígitos, não ser sequência repetida (`00000000000`..`99999999999`) e ter dígitos verificadores corretos. Armazenado sem máscara, 11 caracteres.
- Entrada nula ou em branco: o normalizador devolve `null`; a obrigatoriedade continua da Bean Validation (`@NotBlank`). O normalizador nunca lança em entrada nula.
- E-mail e CPF inválidos viram 400 pelo `RestExceptionHandle`, nunca 500.

**CPF na saída (LGPD)**

- Formato: `***.DDD.DDD-**`, com os dígitos das posições 4 a 9 visíveis. Exemplo: `52998224725` vira `***.982.247-**`.
- Aplicado em **todas** as respostas que hoje devolvem CPF: `UserResponseDTO` (`GET /users/{id}`, listagem admin, resposta de cadastro e de atualização). Hoje é o único DTO com CPF; o dev confirma com `grep` que nenhuma outra resposta (inclusive Pluggy e IA) expõe o campo.
- A máscara é feita no construtor `UserResponseDTO(User)` via `IdentityNormalizer.maskCpf`, nunca na entidade. Logs e mensagens de erro/exceção também não podem conter o CPF completo.
- O filtro de admin por CPF continua recebendo o CPF completo (com ou sem máscara) e comparando com o valor canônico armazenado. Não há filtro por CPF parcial.
- O campo do JSON continua com o mesmo nome (compatibilidade); o valor muda de 11 dígitos/forma crua para o mascarado. Mudança de contrato a registrar no PR e comunicar ao front.

**Onde normalizar**

- Ponto único: `shared/normalization/IdentityNormalizer` (nome sugerido), classe final com métodos estáticos `normalizeEmail`, `normalizeCpf`, `isValidCpf`, `maskCpf`. Sem estado e sem Spring, para ser chamada de qualquer camada, inclusive `AuthAttemptService`.
- Normalização na **borda do service** (primeira linha do método), para valer também para quem chama o service direto. Lookups por e-mail (`findByEmail`, `existsByEmail`) sempre recebem valor normalizado. `AuthorizationService.loadUserByUsername` normaliza o `username` (inclui o subject dos tokens).
- Preferência: normalizar também no compact constructor dos DTOs de entrada (`CreateUserDTO`, `UpdateUserDTO`, `LoginDTO`, `RecoveryPasswordDTO`, `UserFilterDTO`), para o `@Valid` validar o valor canônico. A validação do CPF no service usa `isValidCpf`, igual à do banco, para não divergir do `@CPF` do Hibernate.
- Setters da entidade `User` não normalizam; o service garante e o CHECK do banco é a rede de segurança.

**Banco**

- Normalizar `users.email` e `users.cpf` em migration; depois CHECK `email = lower(btrim(email))` e `cpf ~ '^[0-9]{11}$'`. As UNIQUE existentes passam a bastar, pois o valor armazenado é canônico. Sem índice funcional.
- Os dígitos verificadores são validados **pela aplicação** (CHECK em SQL ficaria complexo e difícil de manter) **e pela migration**, uma única vez, sobre os dados existentes (ver Tarefa 4).
- RLS: a migration roda como `financas_migrator`, dono da tabela, que ignora RLS (ADR-010, sem `FORCE`); o `UPDATE` funciona mesmo com V6 aplicada. Nenhuma tabela nova, logo nenhuma policy ou grant novo. `financas_app` só tem DML e não é afetado por CHECK.

**Compatibilidade de tokens existentes**

- Access, refresh e pre-auth em circulação têm o e-mail antigo (possivelmente com maiúsculas) no `subject`. `loadUserByUsername` e `AuthService.refreshToken` normalizam o subject antes do lookup; tokens antigos continuam válidos. A troca de e-mail continua invalidando tokens antigos (comportamento atual).

**Erros**

- 400: e-mail ou CPF inválido.
- 409: e-mail ou CPF já em uso após normalização, no cadastro e na atualização (mensagens atuais).
- Login, 2FA e recuperação continuam com respostas genéricas (sem enumeração), mesmo com caixa diferente.

## Plano de tarefas

Ordem sequencial, cada tarefa testável sozinha.

### Tarefa 1 — Normalizador único, validação e máscara de CPF

- Arquivos/camadas prováveis: `shared/normalization/IdentityNormalizer.java` (novo); `src/test/.../shared/normalization/IdentityNormalizerTest.java`.
- Critérios de aceite:
  - Dado `"  Ana@Exemplo.COM "`, quando `normalizeEmail`, então `"ana@exemplo.com"`.
  - Dado `null` ou `"   "`, quando `normalizeEmail`/`normalizeCpf`/`maskCpf`, então `null`, sem exceção.
  - Dado `"529.982.247-25"`, quando `normalizeCpf`, então `"52998224725"`; `isValidCpf("52998224725")` é verdadeiro.
  - Dado `"11111111111"`, `"1234567890"` (10 dígitos) ou `"52998224726"` (DV errado), quando `isValidCpf`, então falso.
  - Dado `"52998224725"`, quando `maskCpf`, então `"***.982.247-**"`; dado entrada com máscara, o resultado é o mesmo; dado valor que não tem 11 dígitos, devolve `"***.***.***-**"` (nunca o valor original).
  - Dado locale default `tr-TR`, quando `normalizeEmail("I@X.COM")`, então `"i@x.com"` (usa `Locale.ROOT`; o teste restaura o locale).

### Tarefa 2 — Aplicar na borda de entrada e mascarar a saída (usuários)

- Arquivos/camadas prováveis: `user/domain/dto/{CreateUserDTO,UpdateUserDTO,UserFilterDTO,UserResponseDTO}.java`, `auth/domain/dto/{LoginDTO,RecoveryPasswordDTO}.java`, `user/service/UserService.java` (`createUser`, `updateUser`, `findAllUsers`), `user/repository/spec/UserSpec.java`, `user/controller/UserController.java` (Swagger). **Conflita com B3 (`auth/**`) e com o bloco I (`UserService`)**: iniciar só após ambos mergeados.
- Mudanças: `@Email` e `@Size(max = 254)` em `UpdateUserDTO.email`; `@Email` em `RecoveryPasswordDTO`; remover imports não usados de `UpdateUserDTO`; `UserResponseDTO` usa `maskCpf`; documentar no Swagger que o CPF é mascarado e o e-mail é case-insensitive.
- Critérios de aceite:
  - Dado cadastro com `" ANA@X.com "` e CPF `"529.982.247-25"`, quando `createUser`, então `save` recebe e-mail `"ana@x.com"` e CPF `"52998224725"` (ArgumentCaptor), e `existsByEmail/existsByCpf` foram chamados com os valores canônicos.
  - Dado e-mail já cadastrado como `ana@x.com`, quando cadastro com `ANA@X.COM`, então 409.
  - Dado CPF já cadastrado, quando cadastro com o mesmo CPF com máscara, então 409.
  - Dado CPF com DV inválido, quando `POST /users`, então 400.
  - Dado a resposta de `POST /users`, `GET /users/{id}`, `PUT` e listagem, então `cpf = "***.982.247-**"` e o CPF completo não aparece em nenhum ponto do JSON.
  - Dado `updateUser` com e-mail `"  Novo@X.com"`, quando outro usuário tem `novo@x.com`, então 409; se for o próprio usuário, atualiza sem conflito.
  - Dado `PUT` com e-mail `"nao-e-email"`, então 400.
  - Dado filtro admin com `email="ANA@X.com"` e `cpf="529.982.247-25"`, quando `findAllUsers`, então a Specification compara `"ana@x.com"` e `"52998224725"`.

### Tarefa 3 — Login, refresh, recuperação, 2FA e limitador

- Arquivos/camadas prováveis: `auth/service/AuthService.java` (`login`, `refreshToken`, `forgorPassword`), `auth/service/AuthorizationService.java` (normaliza `username` antes de `findByEmail`), `auth/controller/AuthController.java`, `auth/security/AuthAttemptService.java` (troca o `normalize` privado por `IdentityNormalizer.normalizeEmail`). **Conflita diretamente com B3 (em andamento) e depois com B4** (`AuthService.refreshToken`, `RefreshTokenService`): quem mergear depois rebaseia.
- Critérios de aceite:
  - Dado usuário `ana@x.com`, quando login com `" ANA@x.com"` e senha correta, então 200, e o subject do token é `ana@x.com`.
  - Dado o mesmo usuário, quando login com senha errada em `ANA@x.com`, então 401 genérico e `recordLoginFailure` usa a mesma chave de `ana@x.com`.
  - Dado `forgorPassword("ANA@X.com")` e usuário `ana@x.com`, então `findByEmail("ana@x.com")` e o e-mail de recuperação é enviado.
  - Dado e-mail inexistente em qualquer grafia, então comportamento idêntico ao atual (resposta genérica, sem e-mail enviado).
  - Dado access token antigo com subject `Ana@X.com` (usuário `ana@x.com`), quando request autenticada, então autentica (`AuthorizationServiceTest` e `SecurityChainWebTest` ou equivalente); idem para refresh token antigo em `AuthService.refreshToken`.
  - Dado 5 falhas de login alternando `ana@x.com` e `ANA@x.com` do mesmo IP, então a seguinte recebe 429 (mesma chave).
  - Dado 2FA, quando o erro é registrado, então a chave do limitador é a mesma para qualquer grafia do e-mail.
  - Testes existentes de `AuthServiceTest`, `AuthControllerTest`, `AuthorizationServiceTest` e `AuthAttemptServiceTest` continuam passando.

### Tarefa 4 — Migration de dados, verificação e constraints

- Arquivos/camadas prováveis: `src/main/resources/db/migration/V<N>__normalize_email_cpf.sql`; `src/test/.../db/NormalizeEmailCpfMigrationIT.java` (Testcontainers, `*IT`).
- **Numeração:** o **próximo número livre no momento do merge** (regra geral de "Reserva de migrations" de `docs/specs/fase-1-seguranca-infra.md`: quem mergeia primeiro fica com o menor). Provavelmente após V7/V8. Se já estiver numerada e a ordem mudar, o dev renumera enquanto não estiver na main e roda `./mvnw clean verify` de novo.
- Passos (transação única do Flyway, ordem importa; usar bloco `DO $$ ... $$` com `RAISE EXCEPTION`):
  1. **Verificar dados**, sem alterar nada, calculando o e-mail e o CPF canônicos:
     - Duplicatas de e-mail canônico (`lower(btrim(email))`) e de CPF canônico (`regexp_replace(cpf, '\D', '', 'g')`): falha com `RAISE EXCEPTION` listando, para cada grupo, os **ids** dos usuários envolvidos e o tipo do conflito. Não incluir e-mail nem CPF completos na mensagem (LGPD); ids bastam para localizar à mão.
     - CPF que, depois de remover a máscara, não tem 11 dígitos, é sequência repetida ou tem DV incorreto: falha listando os ids. O cálculo de DV é feito em SQL dentro do `DO` (soma ponderada `10..2` e `11..2`, resto `* 10 % 11`, 10 vira 0), sem criar função permanente no schema.
     - E-mail vazio ou com mais de 254 caracteres após o trim: falha listando os ids.
     - Qualquer falha aborta a migration inteira (rollback do Flyway); a resolução é manual e o deploy é refeito.
  2. `UPDATE users SET email = lower(btrim(email)), cpf = regexp_replace(cpf, '\D', '', 'g') WHERE email <> lower(btrim(email)) OR cpf !~ '^[0-9]{11}$'`.
  3. `ALTER TABLE users ADD CONSTRAINT ck_users_email_canonical CHECK (email = lower(btrim(email)))` e `ADD CONSTRAINT ck_users_cpf_digits CHECK (cpf ~ '^[0-9]{11}$')`.
  4. `uk_users_email` e `uk_users_cpf` já existem e passam a valer sobre o valor canônico; nada a recriar.
  - Comentar na migration que o DV é validado só pela aplicação para dados novos.
- Critérios de aceite (IT com Testcontainers, migrando uma base na versão anterior com dados semeados, sem precisar de `financas_app`):
  - Dado `Ana@X.com` com CPF válido `529.982.247-25`, quando a migration roda, então ficam `ana@x.com` e `52998224725`; `id`, `password` e as demais colunas não mudam.
  - Dado base vazia (situação real), então a migration roda sem erro e cria os CHECKs.
  - Dado `a@x.com` e `A@X.com`, então falha, a mensagem cita os dois ids, e nenhum registro é alterado.
  - Dado dois usuários com o mesmo CPF (um mascarado e outro não), então falha com os ids.
  - Dado CPF com 10 dígitos, sequência repetida ou DV inválido, então falha citando o id.
  - Dado schema migrado, quando `INSERT` com `Ana@X.com` ou CPF mascarado, então viola o CHECK (`SQLSTATE 23514`).
  - Dado `financas_app` em contexto de sistema (fluxo de cadastro), quando insere e-mail e CPF canônicos, então funciona.
  - `SchemaMigrationIT` e `DbContextIT` continuam verdes; o CI de imutabilidade de migrations passa.
  - Em H2 (profile `test`, `create-drop`) a migration não roda; o CHECK só é exercitado nos `*IT`. Não usar `@Check` na entidade.

### Tarefa 5 — Teste de ponta a ponta e documentação

- Arquivos/camadas prováveis: IT de fluxo (MockMvc com filtros reais e Postgres): cadastro, login, refresh e recuperação com grafias diferentes; textos de `@Operation` em `/users` e `/auth/login`. O coordenador registra a regra (e a máscara do CPF) em `CLAUDE.md` e `docs/specs/README.md`.
- Critérios de aceite:
  - Dado cadastro `Ana@X.com` / `529.982.247-25`, quando `GET /users/{id}`, então `email = ana@x.com` e `cpf = ***.982.247-**`.
  - Dado esse usuário, quando login com `ANA@X.COM`, então 200; refresh com o token, 200; recuperação com `ana@x.COM`, e-mail enviado (`MailService` mockado).
  - Dado segundo cadastro com `ana@x.com` ou com o CPF mascarado de outra forma, então 409.

## Conflitos de arquivo e ordem de merge

| Bloco | Arquivos em comum | Resolução |
|---|---|---|
| Bloco I (A2, V5/V6) | `UserService`, `UserRepository`; V6 altera `users` | Iniciar depois do merge; a migration desta spec vem depois de V6 |
| B3 (auth, em andamento) | `AuthController`, `AuthService`, `AuthAttemptService`, DTOs de `auth/` | Iniciar a Tarefa 3 só depois do merge de B3 |
| B4 (refresh tokens, V7) | `AuthService.refreshToken`, `RefreshTokenService`, `RefreshTokenJwt` | Quem mergear depois rebaseia; número de migration pela ordem de merge |
| Trilha A, V8 | reserva | Não ocupar V8 sem confirmar com o coordenador |

A Tarefa 1 não conflita com nada e pode ir antes; a Tarefa 4 é a mais sensível à numeração e deve ser a última a ser numerada.

## Riscos e perguntas em aberto

**Riscos**

- **Mudança de contrato do CPF:** o campo `cpf` passa a vir mascarado; qualquer cliente que dependa do valor completo quebra. Comunicar ao front no PR.
- **Duplicatas ou dados inválidos pré-existentes:** a migration falha no deploy. Mitigação: hoje não há usuários; em outro ambiente, rodar a verificação antes do deploy.
- **Tokens em circulação:** cobertos pela normalização do subject.
- **Divergência entre `@CPF` do Hibernate e o normalizador:** mitigada validando com `isValidCpf` no service e testando os mesmos casos.
- **LGPD:** mensagens de erro, logs e saída da migration não contêm e-mail nem CPF completos; o limitador continua guardando só hash. O CPF segue em claro em repouso (ver "Fora").
- **Locale:** coberto por teste com `tr-TR`.
- **Conflito de merge** em `AuthService` com B3/B4.
- **Reversão:** a migration não é reversível (a máscara original se perde); aceitável, pois não é dado de negócio.

**Perguntas em aberto**

- Nenhuma bloqueia a implementação. Única confirmação operacional: o número final da migration é definido no momento do merge, pela ordem real (provavelmente após V7/V8).
