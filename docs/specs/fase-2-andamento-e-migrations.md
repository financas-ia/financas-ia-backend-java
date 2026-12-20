# Fase 2: blocos em andamento e reserva de migrations (prevalece sobre a spec principal)

**Status:** Em andamento (complementa `docs/specs/fase-2-open-finance-e-conta.md`)

Este documento ajusta a spec principal depois que o usuário mandou lançar os devs. Onde houver conflito, **vale este documento**. A seção "Reserva de migrations" e a "Onda 0/1" da spec principal devem ser lidas com as alterações abaixo.

## Blocos em andamento

| Bloco | Trilha | Branch | Escopo |
|---|---|---|---|
| **#62** | A | `fix/fase2-a-monthyear` | `monthYear` passa a ser derivado da data da transação em `America/Sao_Paulo`, mantendo o formato `MM/yyyy`. O tipo da coluna e a eliminação dela ficam para o #70 (C1). Migration `V9__fix_transactions_month_year.sql` (corrige as linhas existentes, sem mudar o schema) |
| **#69** | B | `feat/fase2-b-2fa-password` | 2FA liga/desliga com senha + código por e-mail; troca de senha autenticada revogando as outras sessões; troca de e-mail com verificação no novo e-mail. Migration `V10__email_change_requests.sql` só se precisar de tabela |

Critérios de aceite sugeridos para os dois blocos (verificáveis por teste):
- #62: dado transação com data `2026-03-01T01:00:00Z` (28/02 em São Paulo), quando mapeada, então `monthYear = "02/2026"`; dado a V9 rodando sobre linhas com `monthYear` divergente da data, então todas ficam consistentes (`*IT`); dado data nula, então a transação continua ignorada.
- #69: valem os critérios da tarefa B1 da spec principal. Acrescentar: dado troca de senha com senha atual correta, então as demais sessões (refresh tokens) são revogadas e a atual permanece; senha atual errada, então 403 sem efeito. Dado troca de e-mail, então o e-mail novo só passa a valer após confirmar o código/link enviado ao novo endereço (normalizado por `IdentityNormalizer`); e-mail já em uso, então 409; token expirado ou reusado, então 400; limitador de tentativas da Fase 1 aplicado.
- Se #69 criar tabela (`email_change_requests`), a mesma migration traz `ENABLE ROW LEVEL SECURITY`, policies e grants (ADR-010), guarda só o hash do token e usa `SystemContext`/`UserContext` com transação dentro do bloco, com a linha no teste de arquitetura.

## Reserva de migrations (substitui a tabela da spec principal)

Numeração pela ordem de merge; quem mergear depois renumera a sua ainda não mergeada. A `main` está em V1..V8 (confirmar; o checkout lido mostrou até V7).

| Número | Dono | Conteúdo |
|---|---|---|
| **V9** | A, #62 (em andamento) | `fix_transactions_month_year`: só correção de dados em `tb_transactions.month_year` |
| **V10** | B, #69 (em andamento, se usar tabela) | `email_change_requests` com RLS, policies e grants. Se não precisar de tabela, o número fica livre e a próxima migration o assume |
| **V11** | C1, #70 | Modelo unificado (conteúdo da V9 antiga da spec principal): `category`, `pluggy_category_map`, seed, colunas novas em `tb_transactions`, backfill, unique parcial, policy por `user_id`. Já deve considerar que `month_year` foi corrigido na V9 |
| **V12** | B2 (#67) | `users`: `deleted_at`, `purge_after`, `anonymized_at`, índices únicos parciais, CPF anulável com CHECK ajustado |
| **V13** | A1 (#63) | `tb_items`/`account`: `last_synced_at`, `disconnected_at`, uniques, `active` |
| V14 em diante | reservas | ajustes pós `EXPLAIN`, remoção da coluna `category` texto (Q3), estado `DISCONNECT_PENDING` |

Regras: V11, V12 e V13 mexem em tabelas diferentes e mergeiam em qualquer ordem (só muda o número). Se V10 não for usada, renumerar sem lacuna só é necessário para o que ainda não foi mergeado.

## Efeitos nos blocos da spec principal

- **A0 e A1:** o #62 vira o primeiro PR da trilha A; o mapper extraído na A0 deve **reutilizar** a regra de `monthYear` do #62 (um método único, `America/Sao_Paulo`, formato `MM/yyyy`). Se o #62 mergear antes da A0, a A0 parte dele; caso contrário, o #62 edita `WebhookService.toEntity` e a A0 rebaseia. Conflito esperado só nessas linhas.
- **B1:** absorvido pelo #69 em andamento (2FA) e ampliado com troca de senha e de e-mail. Os blocos B2 a B4 seguem como na spec principal. Ao mergear o #69, atualizar a linha do 2FA no `CLAUDE.md` (seção B).
- **C1 (prioridade agora):** pode começar sem esperar A nem B; é o caminho crítico da Fase 2 (C2 a C6 e A-int dependem dela). Merge retido até confirmar Q1 a Q3 da spec principal (recomendações: sem conta obrigatória no lançamento manual, seed proposto pelo PM no PR, drop da coluna `category` em migration posterior).
- **Onda 0 revisada:** #62 (A), #69 (B) e C1 em desenvolvimento; depois B0 (SPI), A2 e A0. Onda 1 de migrations: V9, V10 (se houver), V11, V12, V13.

## Decisões do usuário (2026-12-20)

- **Q5, cancelamento na carência:** permitido. Login durante a carência de 30 dias reativa a conta (limpa `deleted_at`/agendamento de anonimização); após a carência a anonimização é irreversível. Isso substitui a recomendação "não nesta fase" e muda o B2: o login de conta com exclusão pendente não é bloqueado, e sim reativa a conta (as sessões continuam revogadas no pedido de exclusão).
- **Q4, desconectar item:** mantém o histórico (contas e transações) e para de sincronizar; tudo é apagado só na purga da conta.
- **Q12 e Q7, `DELETE /users/{id}`:** vira o fluxo com carência (soft delete + anonimização), usado pelo próprio usuário e pelo ADMIN; ADMIN não vê dados financeiros.
- **Q8, data futura em lançamento manual:** até 1 ano à frente.
- **Q1 a Q3, Q6 e Q9:** adotadas as recomendações da spec (lançamento manual sem conta obrigatória; seed de categorias revisado no PR da C1; drop da coluna `category` em migration posterior; `/transactional` deprecado até o front migrar; faixa de valor em valor absoluto).
- **Q11:** a `main` está em V1..V8.
