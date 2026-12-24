# ADR-004: Estratégia de autenticação via JWT com duplo fator (2FA) e tokens de pré-autenticação

## Status
Aceito

## Contexto
O escopo original (RF-01) exigia apenas um fluxo convencional de login (e-mail/senha) com recuperação de senha por token enviado por e-mail (Mailtrap), sem mencionar autenticação de dois fatores. O código do back-end, em 16/12/2026, contém a estrutura de um fluxo mais sofisticado que o previsto originalmente, ainda não operacional de ponta a ponta no caso do 2FA (ver "Custos e limitações aceitas"): além de login e recuperação de senha, há estrutura para autenticação de dois fatores (2FA) com código enviado por e-mail (`TwoFactorCodeService`, `TwoFactorCode` entity, endpoint `/auth/verify-2fa`), um token de pré-autenticação de curta duração para validar a etapa intermediária do 2FA (`PreAuthTokenJwt`, `PreAuthTokenFilter`), e um mecanismo de refresh token persistido em banco (`RefreshToken` entity, `RefreshTokenService`, endpoint `/auth/refresh-token`).

A configuração de segurança (`SecurityConfig`) define duas cadeias de filtros (`SecurityFilterChain`) distintas, uma para a rota de verificação de 2FA (que usa o `PreAuthTokenFilter` para validar o pre-auth token) e outra para as demais rotas (autenticada via `SecurityFilter`/token de acesso), ambas stateless.

## Decisão
A autenticação do sistema seguirá o modelo JWT stateless com três tipos de token distintos, cada um com responsabilidade e tempo de vida próprios:
1. **Pre-auth token:** emitido após validação de e-mail/senha, antes da confirmação do segundo fator; válido apenas para a rota `/auth/verify-2fa`.
2. **Access token:** emitido após confirmação do 2FA (ou diretamente, para usuários sem 2FA habilitado), usado para autorizar as demais chamadas à API.
3. **Refresh token:** persistido em banco (tabela de `RefreshToken` vinculada ao usuário), permitindo renovação do access token sem reautenticação completa.

A recuperação de senha segue um fluxo próprio, com código numérico de 6 dígitos (válido por 10 minutos, uso único, no máximo 5 tentativas; só o hash BCrypt é persistido na entity `PasswordRecovery`; a redefinição tem ainda teto de 20 erros em 24 h por e-mail e 30 chamadas por hora por IP) e envio por e-mail via `MailService`/`spring-boot-starter-mail`.

Com o Row Level Security no PostgreSQL (ADR-010), a carga do usuário por e-mail (filtros JWT, login, refresh, recuperação de senha) e o cadastro executam em contexto de sistema do banco, pois ainda não há usuário autenticado nesses pontos. O `PreAuthTokenFilter` define o usuário (mas não o papel ADMIN) para o contexto de `/auth/verify-2fa`.

## Consequências
**Ganhos:**
- Superfície de ataque reduzida: tokens de curta duração e de propósito único (pre-auth vs. access) limitam o impacto de um token vazado em cada etapa do fluxo.
- Suporte a 2FA eleva o nível de segurança além do que o escopo original exigia, o que é positivo para um sistema que lida com dados financeiros sensíveis.
- Revogação de sessão viabilizada pela persistência do refresh token em banco (ao contrário de um JWT refresh puramente stateless).

**Custos e limitações aceitas:**
- O subject do JWT é o e-mail do usuário (não o id): a carga do usuário na autenticação roda em contexto de sistema do banco a cada requisição (ADR-010).
- Maior complexidade de implementação e de testes em relação ao fluxo simples previsto no PDF original (login direto após e-mail/senha).
- Necessidade de gerenciar expiração e rotação de três segredos distintos (`acess_jwt_secret`, `refresh_jwt_secret`, `pre_auth_token`), configurados via variáveis de ambiente — exige disciplina operacional de gestão de segredos em produção.
- O 2FA é um campo opcional por usuário (`twoFactorEnabled`), portanto a maior parte dos critérios de aceite do RF-01 original (login simples, redirecionamento por perfil) continua válida e deve ser testada também no caminho sem 2FA.
- Estado do 2FA em 16/12/2026: o fluxo está decidido, mas não é funcional. O `PreAuthTokenFilter` valida o token e apenas registra o e-mail como atributo da requisição (`preAuthEmail`), sem popular o `SecurityContext`; como a cadeia de `/auth/verify-2fa` exige autenticação e o controller espera o usuário via `@AuthenticationPrincipal`, a verificação do código não chega a ser concluída. Além disso, `twoFactorEnabled` é sempre `false` (valor padrão, forçado no cadastro, sem endpoint ou DTO que o habilite), de modo que, na prática, todos os usuários seguem o caminho de login direto. O pre-auth token permanece restrito à rota `/auth/verify-2fa` (filtro aplicado apenas a essa rota e segredo distinto do access token). Habilitar e corrigir o fluxo é débito pendente de implementação.
