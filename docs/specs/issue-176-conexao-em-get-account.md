# Conexão e estado em GET /account

**Status:** Implementado
**Issue:** #176
**Viabilidade:** viável

## Objetivo

Permitir que o front ligue cada conta à sua conexão (`/pluggy/items/{id}`) e identifique contas inativas (financas-ia/financas-ia-frontend#128).

## Contexto atual

- `GET /account` (`AccountController`, linha 42) devolve as contas de todos os itens do usuário, inclusive inativas.
- `AccountResponseDTO` não informa item nem estado. O único construtor a partir da entidade (linha 34) é usado em `AccountService.findMyAccounts` (linha 45) e em `AccountControllerTest`.
- `AccountEntity.item` é obrigatório (`item_id NOT NULL`) e `active` é `boolean` primitivo com `NOT NULL DEFAULT true` (V14). Não há caso nulo a tratar em dados persistidos.
- `AccountRepository.findByUser` (linhas 23 a 26) já carrega `item` com `@EntityGraph`, então não há N+1.
- `ItemResponseDTO.id` é `Item.id`, o mesmo id aceito em `/pluggy/items/{id}` (`PluggyItemService.findOwned`, linha 199).

### Onde `active` é gravado

| Situação | Onde | Valor |
|---|---|---|
| Conta BRL presente na sincronização | `WebhookService.saveAccounts`, linha 206 | `true` |
| Conta que passou a vir em outra moeda, ou que sumiu da Pluggy | `WebhookService.saveAccounts`, linhas 226 e 234 | `false` |
| Usuário desconectou o item | `PluggyItemService.completeLocalDisconnect`, linha 158 | `false` |
| Pluggy removeu o item | `PluggyService.markDeletedByPluggy`, linha 167 | `false` |

Item com desconexão pendente mantém as contas ativas até a desconexão ser concluída.

## Histórias de usuário

- Como usuário, quero ver minhas contas agrupadas por conexão para sincronizar, reconectar ou desconectar o banco certo.
- Como usuário, não quero ver como atuais as contas que já removi.

## Escopo

### Entra
- Campos `itemId` e `active` na resposta de `GET /account`.
- Documentação no OpenAPI.

### Fora
- Mudar quais contas são devolvidas, ou adicionar filtro ou ordenação por `active`.
- Expor `pluggyItemId` ou o status do item (disponível em `GET /pluggy/items`).
- Mudança de schema, regra de ativação ou front-end.

## Regras de negócio

- `itemId` (UUID) é o id interno da conexão, não o id da Pluggy.
- `active` (boolean) é `false` quando a conta foi removida, desconectada ou deixou de ser suportada; o histórico é mantido.
- Os campos atuais não mudam de nome nem de tipo, inclusive `pluggyAcountId` (grafia mantida por compatibilidade).
- Autorização não muda: só as contas do usuário autenticado.

## Plano de tarefas

### Tarefa 1 — Expor e documentar os campos
- Arquivos:
  - `pluggy/domain/dto/AccountResponseDTO.java`: acrescentar `UUID itemId` e `boolean active` ao final do record, com `@Schema` em português, e preenchê-los no construtor.
  - `pluggy/controller/AccountController.java`: citar os campos na descrição do `@Operation` e avisar que contas inativas são incluídas.
  - Testes: `AccountServiceTest` e `AccountControllerTest`.
- Critérios de aceite:
  - Dado uma conta ativa, quando `GET /account`, então a resposta traz `itemId` igual ao id interno do item e `active = true`.
  - Dado uma conta inativa, quando `GET /account`, então ela continua na lista com `active = false`.
  - Dado a resposta, quando serializada, então todos os campos anteriores permanecem com os mesmos nomes, inclusive `pluggyAcountId`.
  - Dado `sort=active`, quando `GET /account`, então continua retornando 400 (teste existente).
  - Dado o esquema `AccountResponseDTO` no OpenAPI, então `itemId` e `active` aparecem com descrição.

## Riscos e perguntas em aberto

### Bloqueiam
Nenhuma.

### Não bloqueiam

1. **Ocultar no front ou filtrar na API.** Como a lista é paginada (10 por página), ocultar inativas no front pode gerar páginas incompletas e total incorreto. Recomendação: entregar os campos agora e abrir issue para um filtro opcional `active` se o front precisar.
2. **Nome do campo de estado.** A issue não define. Recomendação: `active`, igual à entidade e a `CategoryResponseDTO`.
3. **Clientes com validação estrita.** Acrescentar campos só quebra cliente que rejeita propriedades desconhecidas. O repositório do front não foi inspecionado.
