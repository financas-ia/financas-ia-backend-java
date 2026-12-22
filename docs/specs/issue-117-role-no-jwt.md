# Claim de role no JWT de acesso

**Status:** Aprovada
**Issue:** #117

## Objetivo

Permitir que o front-end saiba se o usuário autenticado é ADMIN para exibir o item "Painel Admin" (ADR-009), sem que essa informação tenha qualquer peso na autorização do servidor.

## Contexto atual

- `config/jwt/AccessTokenJwt.generateToken` grava `iss`, `sub` (e-mail), `uid`, `iat`, `exp` (TTL padrão de 10 minutos) e `jti`. Não há role.
- `auth/service/AuthService` gera o access token em `login`, `verifyTwoFactorCode` e `refreshToken`.
- `config/security/SecurityFilter` carrega o usuário do banco a cada requisição e usa as authorities da entidade. `TokenIdentity` só leva e-mail e `uid`.
- `GET /users/{id}` já devolve `role` ao dono. Como o token traz `uid`, o front pode obter a role hoje sem mudar o backend.
- Não existe `GET /users/me`.
- A role só muda por alteração direta no banco (não há endpoint).
- O ADR-009 pressupõe que essa informação já está no token, o que não é verdade hoje.

## Decisão recomendada

Adicionar a claim `role` (string única, `"ADMIN"` ou `"USER"`) ao access token, em todos os pontos de emissão. A claim serve apenas para a interface.

| Opção | Avaliação |
|---|---|
| A. Claim `role` no access token | Recomendada. Atende o critério de aceite da issue, não exige requisição extra e é compatível com a leitura que o front já faz |
| B. `GET /users/me` | Dado sempre atual e útil para o header (nome e e-mail), mas exige mudança no front e não atende o critério da issue |
| C. Usar `GET /users/{uid}` | Nenhuma mudança no backend, mas exige mudança no front, mais uma requisição (com CPF mascarado, telefone e data de nascimento só para saber a role) e não atende o critério |
| D. A + B | Sem necessidade agora. B pode virar issue própria se o front precisar |

### Segurança

- **Exposição:** o payload do JWT é legível por quem tiver o token. Ele já contém o e-mail; a role acrescenta pouco, pois o portador do token já pode consultá-la em `GET /users/{uid}`. Em um token vazado e expirado (log, proxy), ela indica que a conta é de administrador. Risco aceito, limitado ao TTL curto para uso efetivo.
- **Adulteração:** o front apenas decodifica, sem validar assinatura. Alterar a claim no cliente só muda o menu; o servidor rejeita o token adulterado e as rotas de admin continuam protegidas.
- **Autorização no servidor:** a claim nunca é lida pelo backend. Teste automatizado garante isso (Tarefa 1).
- **Role desatualizada:** o servidor reflete a mudança na requisição seguinte. A interface pode ficar defasada até o próximo refresh (no máximo o TTL do access token).
- **RLS:** sem impacto. A flag de admin do banco vem das authorities (`config/db/DbContext`), não do token.

## Histórias de usuário

- Como administrador, quero ver o item "Painel Admin" após o login para acessar as funções administrativas.
- Como usuário comum, não devo ver o item nem conseguir acessar rotas de admin.

## Escopo

### Entra
- Claim `role` no access token emitido por login, verify-2fa e refresh.
- Documentação da claim no Swagger.

### Fora
- `GET /users/me`.
- Claim em refresh token e pre-auth token: o refresh token serve só para renovar (a role é relida do banco), e o pre-auth token não dá acesso a nenhuma tela.
- Endpoint para alterar role, múltiplas roles, `scope` ou `authorities`.
- Mudanças no `SecurityFilter`, no RLS, no schema ou no front-end.

## Regras de negócio

- O valor é `RoleUser.name()` do usuário carregado do banco, sem prefixo `ROLE_`.
- No verify-2fa, usar `user.getRole()`, e não as authorities do principal, que contêm apenas `ROLE_PRE_AUTH`.
- Tokens emitidos antes do deploy, sem a claim, continuam válidos. O front os trata como não admin até o próximo refresh.
- O corpo das respostas de login e refresh não muda (`acessToken`, `refreshToken`).

## Plano de tarefas

### Tarefa 1 — Emitir e documentar a claim
- Arquivos:
  - `config/jwt/AccessTokenJwt.java`: `generateToken(String email, UUID userId, RoleUser role)`, sem manter a assinatura antiga.
  - `auth/service/AuthService.java`: passar `getRole()` nas três chamadas.
  - `auth/domain/dto/LoginResponseDTO.java`: `@Schema` e comentário descrevendo a claim e informando que é só para interface.
  - `auth/controller/AuthController.java`: citar a claim nas descrições de login, verify-2fa e refresh.
  - Testes que chamam ou simulam `generateToken`: `AccessTokenJwtTest`, `AuthServiceTest`, `SecurityFilterTest`, `SecurityChainWebTest`, `ActuatorSecurityWebTest`, `PageSizeLimitTest`, `PreAuthTokenFilterTest`.
- Critérios de aceite (Dado / Quando / Então):
  - Dado um ADMIN sem 2FA, quando faz login, então o access token contém `role = "ADMIN"`.
  - Dado um USER, quando faz login, então o access token contém `role = "USER"`.
  - Dado um ADMIN com 2FA, quando confirma o código em `/auth/verify-2fa`, então o access token contém `role = "ADMIN"` (não `PRE_AUTH`).
  - Dado um usuário cuja role mudou no banco, quando faz refresh, então o novo access token contém a role atual.
  - Dado um token com assinatura válida e `role = "ADMIN"` de um usuário que no banco é USER, quando chama `GET /users`, então recebe 403.
  - Dado um token com assinatura válida e `role = "USER"` de um usuário que no banco é ADMIN, quando chama `GET /users`, então recebe 200.
  - Dado um pre-auth token ou refresh token gerado, quando decodificado, então não contém a claim `role`.

## Riscos e perguntas em aberto

- **Formato esperado pelo front:** o repositório do front não foi inspecionado. Confirmar no PR #54 que `getUserRole` compara a claim `role` com `"ADMIN"`.
- **Uso indevido futuro:** a claim não deve ser usada em decisões no servidor. Os testes de 403 e 200 acima protegem essa regra.
- **`GET /users/me`:** decidir se o header do front (nome e e-mail) justifica uma issue separada. Não bloqueia esta entrega.
