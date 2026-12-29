# Explorar ativos da B3

**Status:** Aprovado para a primeira parte (busca e página do ativo). Backend implementado; falta o front. Comparação e favoritos ficam para depois
**Relacionadas:** `agente-de-investimentos.md`, ADR-010 (migrations e RLS)
**Front:** issues do épico financas-ia-frontend#165

## Objetivo

Permitir que a pessoa procure ações, FIIs, ETFs e BDRs da B3, inclusive os que ela não tem, e veja o que é cada um, o preço e o gráfico dos últimos 3 meses. O sistema **mostra e explica, sem recomendar**: a escolha é da pessoa e a compra acontece na corretora dela.

## Contexto atual (verificado no código)

- `BrapiClient.quote(code)` lê o preço de **um** ativo em `/api/quote/{code}`. O token vai só no cabeçalho `Authorization`.
- `QuoteRefreshService` atualiza as cotações dos ativos que estão nas carteiras. Cada consulta reserva uma unidade em `market_data_usage` com `AssetQuoteRepository.reserve(counter, period, max)`, com teto de 900 por mês (`investment.quotes.monthly-limit`).
- `investment_asset` **não existe mais** (removida na V33). Não reutilizar o nome.
- Última migration: **V36**. A próxima é a V37; conferir antes de criar.
- `@Scheduled` não basta: a instância gratuita do Render pode estar desligada na hora do job. Por isso há também atualização sob demanda.

## O que a brapi oferece (conferido em 28/12/2026)

| Recurso | Situação |
|---|---|
| Cota gratuita | 1.000 consultas por mês, 1 ativo por consulta, 1 consulta simultânea, histórico de até 3 meses com intervalo de 1 dia |
| `GET /api/v2/tickers?limit=2000&page=N&sortBy=symbol&sortOrder=asc` | Testado: 2.504 códigos em 2 páginas, cerca de 1 MB a primeira |
| `GET /api/quote/{code}?range=3mo&interval=1d` | Testado com PETR4: 60 pontos em `results[0].historicalDataPrice` |

Campos usados de cada item de `results[]` em `/api/v2/tickers`: `symbol`, `name`, `longName`, `subType`, `b3Classification.sector` (em português; nulo em fundos), `isActive`, `quote.lastPrice`, `quote.changePercent`. Paginação: `pagination.totalItems`, `pagination.totalPages`, `pagination.hasNextPage`. O campo `sector` vem em inglês: não usar.

Campos de cada ponto do histórico: `date` (segundos desde 1970) e `close`. Usar `close`, e não `adjustedClose`: é o preço que foi negociado no dia.

**A confirmar com o token real, antes da tarefa 3:** o histórico de um ativo fora da lista livre de teste (PETR4, VALE3, MGLU3, ITUB4), por exemplo MXRF11 e BOVA11. A documentação do plano gratuito indica que funciona, mas não foi testado.

## Regras de negócio

1. **Sem recomendação.** Nada de "melhores", "em alta", nota, selo, sugestão ou comparação com o perfil. A ordem é sempre pelo código, de A a Z. A API **não** aceita ordenar por preço, variação ou volume.
2. **Tipos.** `subType` → tipo do sistema: `stock` e `unit` → `STOCK`; `fii` → `REAL_ESTATE_FUND`; `etf` → `ETF`; `bdr` → `BDR`. Qualquer outro (`fi-agro`, `fi-infra`, `fip`, `fidc`, `warrant`, nulo) é ignorado.
3. **Códigos.** Só entra código no formato já usado em `B3Ticker` (`(?:[A-Z]{4}|[A-Z]\d[A-Z]{2})\d{1,2}`). Isso descarta o mercado fracionário (`PETR4F`), que repetiria o ativo.
4. **Nome.** `longName`; se vazio, `name`; se vazio, o código. Cortar em 160 caracteres.
5. **Nulo não é zero.** Preço ausente ou menor que zero é gravado como nulo.
6. **Data honesta.** A lista da brapi não informa a data do preço. A API devolve `syncedAt`, o momento em que consultamos, e não "cotação de".
7. **A leitura nunca espera a brapi.** As rotas leem do banco; a atualização roda em segundo plano, como em `PortfolioQuoteService`.
8. **Catálogo.** Atualiza em dia útil às 19h30 (depois do job de cotações, para não haver duas consultas simultâneas) e, sob demanda, quando a última carga tem mais de 24 horas ou não existe. No máximo 3 cargas por dia no sistema todo.
9. **Ativo que sumiu da lista** vira `active = false`, sem apagar. Só quando **todas** as páginas vieram e o total válido é de pelo menos 1.000; senão, nada é desativado.
10. **Histórico.** Buscado só quando alguém abre o ativo e o gravado tem mais de 24 horas. No máximo 2 tentativas por ativo por dia.
11. **Cota.** Toda consulta, inclusive cada página do catálogo, reserva 1 em `requests` (teto de 900). O histórico também respeita 40 por dia e 500 por mês, para não consumir a cota das carteiras. As reservas de uma consulta ficam na mesma transação: se uma faltar, todas são desfeitas.
12. **Token vazio:** nenhuma consulta, como hoje. As rotas respondem 200 com o que houver no banco.
13. **401, 402, 403 ou 429 da brapi:** interrompe a carga (`QuoteSourceBlockedException`) e mantém os dados anteriores.
14. **Só para quem está logado.** O token e a URL da brapi nunca chegam ao front. Citar a fonte (`source: "brapi.dev"`).

## Modelo de dados (V37)

Sem dado de usuário. Seguir o padrão da `asset_quote` na V30: RLS ligada, `SELECT` para `financas_app` com política `USING (true)`, e `SELECT, INSERT, UPDATE` para `financas_system` com política própria. `asset_price_history` precisa também de `DELETE` para `financas_system`.

**`market_asset`**

| Coluna | Tipo | Observação |
|---|---|---|
| `code` | varchar(12) | chave primária |
| `name` | varchar(160) not null | |
| `search_text` | varchar(180) not null | código + nome, em maiúsculas e sem acento, calculado em Java |
| `type` | varchar(20) not null | check com os 4 tipos |
| `sector` | varchar(80) | |
| `price` | numeric(19,6) | check: nulo ou maior que zero |
| `change_percent` | numeric(12,4) | variação do dia |
| `active` | boolean not null | |
| `synced_at` | timestamptz not null | |
| `history_fetched_at` | timestamptz | nulo: histórico nunca buscado |

**`asset_price_history`**: `asset_code` (chave estrangeira para `market_asset`), `trade_date` date, `close` numeric(19,6) maior que zero; chave primária (`asset_code`, `trade_date`). A cada carga, em uma transação, apaga e regrava os pontos daquele ativo.

`market_data_usage.counter` tem 20 caracteres. Contadores novos: `catalog` (por dia), `history` (por dia e por mês) e `history:<código>` (por dia, até 20 caracteres com código de 12).

## Contrato da API

### `GET /investments/market/assets?search=&type=&page=0&size=20`
`search`: opcional, até 60 caracteres, sem diferenciar acento ou maiúscula, em qualquer parte do código ou do nome; `%`, `_` e `\` são texto comum. `type`: opcional, um dos 4 tipos. `size`: 1 a 50. Só ativos com `active = true`.
```json
{
  "content": [
    { "code": "PETR4", "name": "Petroleo Brasileiro SA Pfd", "type": "STOCK", "sector": "Petróleo, Gás e Biocombustíveis", "price": 41.14, "changePercent": 0.24 }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1,
  "syncedAt": "2026-12-28T22:30:05Z",
  "source": "brapi.dev",
  "disclaimer": "Informação educativa. Não é recomendação de compra ou venda."
}
```
`syncedAt` nulo: o catálogo ainda não foi carregado. Parâmetro inválido: 400.

### `GET /investments/market/assets/{code}`
```json
{
  "code": "MXRF11", "name": "Maxi Renda Fundo de Investimento Imobiliario Cotas", "type": "REAL_ESTATE_FUND", "sector": null,
  "price": 8.84, "changePercent": 0.45, "syncedAt": "2026-12-28T22:30:05Z",
  "typeDescription": "Fundo que investe em imóveis ou em títulos ligados a eles...",
  "typeRisks": "O preço da cota sobe e desce, e o rendimento não é garantido...",
  "owned": false,
  "source": "brapi.dev",
  "disclaimer": "Informação educativa. Não é recomendação de compra ou venda."
}
```
`typeDescription` e `typeRisks`: texto fixo por tipo, escrito e revisado no código, **sem IA**. `owned`: a pessoa logada tem esse código em uma posição ativa. O código é aceito em minúsculas. Ativo desconhecido ou inativo: 404.

### `GET /investments/market/assets/{code}/history`
```json
{ "code": "MXRF11", "status": "READY", "points": [ { "date": "2026-09-28", "close": 9.01 } ], "fetchedAt": "2026-12-28T14:40:00Z", "source": "brapi.dev" }
```
- `READY`: há pontos gravados, mesmo que antigos (neste caso, a atualização começa em segundo plano).
- `PENDING`: não há pontos e a busca está em andamento. Consultar de novo em alguns segundos.
- `UNAVAILABLE`: não há pontos e não é possível buscar agora (sem token, cota esgotada, falha repetida ou fonte sem o dado).

`points` em ordem de data. Ativo desconhecido ou inativo: 404.

## Plano de tarefas (backend)

Um PR para `dev`, com um commit por tarefa.

### 1. Banco e cliente
- V37, entidades, repositórios e enum `MarketAssetType`.
- Interface `MarketCatalogProvider` (`page(int)`, `history(String)`), implementada em `BrapiClient`. Reaproveitar o tratamento de status bloqueado.
- **Dado** uma resposta com item inválido, **Quando** ler a página, **Então** só esse item é ignorado.

### 2. Catálogo
- `MarketCatalogService` (carga e sob demanda) e `MarketCatalogJob` com `JobMetrics`, no padrão de `QuoteRefreshJob`.
- Processar uma página por vez e gravar com `JdbcTemplate.batchUpdate` e `ON CONFLICT`: o servidor tem 192 MB de heap e 0,1 CPU. Não carregar o catálogo inteiro como entidades JPA.
- **Dado** que a segunda página falha, **Então** a primeira fica gravada, nada é desativado e `syncedAt` não avança como carga completa.
- **Dado** duas requisições ao mesmo tempo com o catálogo vencido, **Então** só uma carga começa.

### 3. Histórico
- `AssetHistoryService`, com os códigos em andamento guardados em memória para responder `PENDING`.
- **Dado** 40 históricos já buscados hoje, **Quando** abrir um ativo sem histórico, **Então** `UNAVAILABLE` e nenhuma consulta externa.
- **Dado** a reserva de `history` aceita e a de `requests` recusada, **Então** nenhum contador muda.

### 4. Rotas
- `MarketAssetController` com as 3 rotas, DTOs, OpenAPI e validação.
- **Dado** a busca `petróleo` ou `PETROLEO`, **Então** o resultado é o mesmo.
- **Dado** a busca `%`, **Então** não vem a lista inteira.
- **Dado** `sort=price`, **Então** a ordem continua sendo pelo código.
- **Dado** uma requisição sem login, **Então** 401.
- **Dado** um ativo que só outra pessoa tem, **Então** `owned` é `false`.

### 5. Testes e documentação
- Unitários: mapeamento de tipos, filtro de códigos, nulos, cotas, status do histórico e cliente com respostas simuladas. Nenhum teste chama a brapi de verdade.
- `*IT`: V37, RLS das tabelas novas (`financas_app` não grava), busca, concorrência da carga e `owned` entre dois usuários. Rodam no CI do PR.
- Conferir no CI o passo de subida com 0,1 CPU: o limite é de 120 s.
- Atualizar o status desta spec e a tabela de rotas em `agente-de-investimentos.md`.

Configuração nova em `application.properties`, sem variável de ambiente nova: `investment.catalog.cron=0 30 19 * * MON-FRI`, `investment.catalog.max-per-day=3`, `investment.history.daily-limit=40`, `investment.history.monthly-limit=500`.

## Decisões da implementação

- **Publicação só com a carga completa.** Ativo novo entra com `active = false` e só aparece quando todas as páginas vieram. Assim, uma primeira carga parcial não aparece como completa: a lista continua vazia e com `syncedAt` nulo. Ativo que já estava visível é atualizado página a página.
- **Intervalo entre cargas sob demanda.** Depois de uma tentativa, a instância só tenta de novo após 30 minutos, mesmo que ela tenha falhado. Assim uma falha curta da brapi não gasta as 3 cargas do dia em segundos. O job das 19h30 ignora o intervalo, mas usa o mesmo limite diário: se a brapi ficar fora por mais de uma hora com a tela em uso, as 3 cargas podem acabar antes dele, e a próxima fica para o dia seguinte.
- **Uma consulta por vez à brapi.** `BrapiClient` tem uma trava única para cotação, catálogo e histórico.
- **Códigos que começam com número**, como `03BK11`, ficam fora do catálogo pela regra 3.
- **Histórico fora da lista livre.** O histórico de MXRF11 e BOVA11 com o token real **continua sem confirmação**.

## Consumo estimado da cota

Catálogo: 2 consultas por carga, cerca de 44 por mês só com o job e no máximo 186 com 3 cargas todos os dias. Histórico: até 500. O que sobrar até 900 fica para as cotações das carteiras.

## Fora do escopo

Comparação entre ativos, favoritos, alertas, tempo real, dividendos e indicadores (não estão no plano gratuito), Tesouro Direto e renda fixa, e logotipos (viriam de um servidor externo).

O chat do agente de investimentos usa o catálogo e o histórico dos ativos que a pessoa citar (`dados-no-chat-de-investimentos.md`).

## Condições para abrir a usuários reais

1. **Termos da brapi.** Proíbem redistribuir os dados e indicam os planos pagos para uso em produção. Exibir os dados em um sistema aberto precisa ser confirmado com o suporte deles. No uso atual, só entre a equipe e em teste, o risco é baixo.
2. A validação sobre as regras da CVM, já descrita em `agente-de-investimentos.md`, vale também para esta tela.
