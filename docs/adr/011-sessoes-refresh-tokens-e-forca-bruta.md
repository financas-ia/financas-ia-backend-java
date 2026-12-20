# ADR-011: Sessões por refresh token e proteção contra força bruta

## Status
Aceito

## Contexto
O refresh token era o JWT em claro numa coluna `varchar(255)` (e-mails longos estouravam a coluna), cada login ou refresh invalidava todas as sessões do usuário, não havia logout e a reapresentação de um token já usado era indistinguível de um token inválido. Login, 2FA e recuperação de senha também não tinham limite de tentativas.

## Decisão
**Refresh tokens (V8)**
1. O banco guarda só `token_hash` (SHA-256 hexadecimal, 64 caracteres, índice único); o JWT em claro nunca é gravado. Colunas `token` e `valid` removidas; novas: `family_id`, `expires_at`, `revoked_at`, `last_used_at`, `user_agent`. A migration apaga as sessões existentes (todos refazem login).
2. Multi-sessão: login não revoga as outras sessões. Cada login abre uma **família**; limite de 5 sessões ativas por usuário, e a mais antiga (menor `created_at` ativo) é revogada ao exceder.
3. Rotação: o refresh consome o token (update atômico `revoked_at is null`) e emite outro na mesma família. Token já revogado reapresentado (reuso, inclusive em corrida) revoga a **família inteira** e responde 400; a revogação é commitada antes do 400. Token inválido, desconhecido ou expirado responde 400 sem revogar nada.
4. `POST /auth/logout` (revoga a família do token enviado) e `POST /auth/logout-all` exigem access token. Rodam no contexto do usuário: com o RLS, token de outro usuário simplesmente não é encontrado (400). O access token continua válido até expirar (10 min); aceito.
5. O reset de senha revoga todas as sessões do usuário.
6. Job diário (`RefreshTokenCleanupJob`, 03:30 `America/Sao_Paulo`, `SystemContext` reason `job:refresh-token-cleanup`) remove linhas expiradas há mais de 7 dias ou revogadas há mais de 30 e loga a contagem.
7. O subject do JWT segue sendo o e-mail canônico; o JWT ganha o claim `fid` (família), além do `jti`.

**Limitador de tentativas (V4, trilha B1)**
8. Contadores no PostgreSQL (`auth_attempts`), sem Redis: o Redis do projeto guarda só a memória do chat, e o banco já é dependência obrigatória. Chaves guardam apenas o hash SHA-256 do e-mail normalizado e do IP.
9. Login: 5 falhas por e-mail+IP e 20 por IP em 15 min (429 com `Retry-After`); sucesso zera o par e-mail+IP. Recuperação de senha: 3 pedidos por e-mail e 10 por IP em 1 h, contados exista o e-mail ou não (resposta genérica). 2FA: a cada 5 erros o código vigente é invalidado e 10 bloqueiam o usuário.
10. O limitador roda fora da transação do login (`REQUIRES_NEW` em `SystemContext` reason `auth:rate-limit`), para que a falha continue registrada mesmo com rollback; job horário apaga janelas vencidas. A tabela só é acessível pelo papel de sistema (ADR-010).

## Consequências
- Vazamento do banco não expõe refresh tokens utilizáveis.
- O reuso detectado derruba só a sessão comprometida; as demais continuam.
- Decisão consciente: um refresh duplicado de um cliente legítimo (duplo clique, retry de rede) cai no caminho de reuso e desloga aquele dispositivo. Preferimos segurança a tolerância; o front deve serializar as chamadas de refresh.
- Atrás de proxy reverso o IP vem de `getRemoteAddr()`; sem `forward-headers-strategy` correto todos parecem o mesmo IP.
- Alternativa descartada: JWT sem estado e sem tabela (não permite logout nem detecção de reuso).
