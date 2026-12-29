# Dados no chat de investimentos

**Status:** Implementado (verificação com o Gemini real pendente)
**Issue:** a criar
**Relacionadas:** `agente-de-investimentos.md` (fase 5), `explorar-ativos.md`, `filtro-de-recomendacao-no-chat.md`, ADR-015, issue #215

## Objetivo

Fazer o chat (`POST /ia/investments/chat`) responder com dados reais:

1. **Dados no contexto:** preço, variação e histórico do ativo citado, indicadores econômicos e a análise da carteira. O Java busca e calcula; o Gemini só explica, com data e fonte.
2. **Texto fixo com números:** quando o filtro troca a resposta, a pessoa recebe o preço do ativo que citou e números da própria carteira, montados em Java.

O agente continua sem recomendar.

## Contexto atual

Caminhos relativos a `src/main/java/com/example/financas/`.

| Pergunta em produção | Causa no código |
|---|---|
| "Como melhoro minha carteira" → texto genérico | O filtro reprovou a resposta. `ia/service/InvestmentReplyGuard` é um singleton com a constante `REPLACEMENT` e não conhece a carteira |
| "Como está a petrobras" → "não tenho cotação" | `ia/service/InvestmentContextBuilder` só manda experiência, total e posições. O prompt proíbe informar cotação que não esteja no contexto |

Pontos que mudam o desenho:

- **Procurar "petrobras" no catálogo pode não achar nada.** `BrapiClient` prefere `longName`, e o de PETR4 é "Petroleo Brasileiro SA Pfd" (`explorar-ativos.md` e `BrapiClientTest`). O nome curto da fonte ("PETROBRAS PN") é descartado.
- **O catálogo não tem a data do preço**, só a da consulta (`MarketAsset.syncedAt`). O histórico tem a data de cada fechamento.
- `EconomicIndicatorService.current()` pode fazer até 3 chamadas HTTP na hora, com espera de vários segundos cada. `PortfolioAnalysisService.analyze` passa por ele.
- `AssetHistoryService.history` não espera a fonte: devolve o que está gravado ou `PENDING`.
- `EconomicIndicatorService` e a reserva de cota usam `SystemContext.run`, que não pode rodar dentro de transação aberta. `InvestmentContextBuilder.build` é `@Transactional`, então os dados novos não podem ser buscados dentro dele como está hoje.
- O filtro roda na thread do `AiCallExecutor`, sem transação nem contexto RLS. Ele **não pode** ler o banco: o texto precisa estar pronto antes.
- O filtro já aceita os códigos presentes nas mensagens SYSTEM e USER. **Código que entrar no contexto fica permitido, sem mudar a regra.** Mensagens do assistente não contam.
- A memória grava o texto trocado, e ele volta ao Gemini nas mensagens seguintes.

## Histórias de usuário

- Como investidor, quero perguntar por uma empresa e ver o preço, a variação, a data e a fonte.
- Como investidor, quero continuar o assunto ("e nos últimos 3 meses?") sem repetir o nome.
- Como investidor, quero ver o preço do ativo que citei e os números da minha carteira mesmo quando o agente não pode responder ao que pedi.

## Escopo

### Entra
- Reconhecer o ativo por código e por uma lista curta de nomes conhecidos.
- Dados do ativo, indicadores gravados e fatos da análise no contexto.
- Ajuste da instrução ao modelo.
- Texto fixo com o preço do ativo citado e números da carteira, e versão para carteira vazia.
- Documentação, incluindo a ADR-015.

### Fora
- Nova tentativa quando o filtro reprova, e qualquer mudança em `InvestmentTextRules`.
- Métricas de trocas e conjunto de perguntas de avaliação.
- Recomendar ativos.
- Mudar a rota, os campos ou os códigos HTTP; migration, variável de ambiente ou dependência nova.
- Corrigir a busca por "petrobras" na tela Explorar ativos (sugestão: guardar também o nome curto em `search_text`, em outra tarefa).
- Notícias, dividendos, fundamentos e motivo da alta ou da queda: não há fonte.
- Reconhecer qualquer empresa do catálogo pelo nome (ver decisão 1).

## Regras de negócio

### 1. Identificar o ativo
Sem chamada ao modelo, comparando sem acento e sem diferenciar maiúsculas.

1. **Por código:** formato de `B3Ticker`, como palavra inteira, em qualquer ponto da pergunta. `IPCA15` não conta. O código precisa estar ativo no catálogo.
2. **Por nome:** lista fixa em Java, de nome para a raiz do código. A raiz é buscada no catálogo entre os ativos do tipo `STOCK`. Nada fora do catálogo é usado.
   - Lista inicial: Petrobras (PETR), Vale (VALE), Itaú e Itaú Unibanco (ITUB), Itaúsa (ITSA), Bradesco (BBDC), Banco do Brasil (BBAS), Santander (SANB), BTG (BPAC), Ambev (ABEV), WEG (WEGE), Magazine Luiza e Magalu (MGLU), Gerdau (GGBR), Usiminas (USIM), CSN (CSNA), Suzano (SUZB), Klabin (KLBN), Taesa (TAEE), Cemig (CMIG), Copel (CPLE), Sabesp (SBSP), Localiza (RENT), Renner (LREN), Raia Drogasil (RADL), Cosan (CSAN), Totvs (TOTS).
   - O `dev` confere as raízes. Raiz que não existir no catálogo é ignorada em execução, sem erro.
   - A lista é só reconhecimento de nome. Ela não vai ao prompt nem à tela.
3. **Ambiguidade:** o nome traz todos os códigos da raiz (PETR3 e PETR4), em ordem de código. O sistema não escolhe um. Se a pergunta já tem um código da mesma raiz, vale só o código.
4. **Palavras comuns:**
   - "Vale" só conta depois de "a", "da", "na", "pela" ou "ações (da)", ou sozinha na mensagem, e nunca antes de "a pena".
   - Nomes de banco não contam se a pergunta tiver CDB, LCI, LCA, poupança, conta, fundo ou Tesouro.
   - Oi, Azul, Natura, Vivo, Rumo, Inter e B3 ficam fora da lista. Pelo código, funcionam.
5. **Limite:** 3 códigos por pergunta. Primeiro os códigos escritos, depois os nomes, na ordem da mensagem. Se passar, o contexto avisa que parte ficou de fora.
6. **Seguimento:** se a pergunta não cita ativo, vale o da pergunta mais recente que citou, entre as 3 últimas da pessoa na memória **deste agente**. O bloco vai marcado como "citado em pergunta anterior; use só se a última mensagem for sobre ele". Respostas do assistente não contam.
7. **Código não encontrado:** o contexto diz isso. Sem ativo reconhecido, não há bloco de ativo nem consulta de histórico.

### 2. Dados de cada ativo
| Dado | Como vai no contexto |
|---|---|
| Identificação | Código, nome tratado (60 caracteres), tipo e setor |
| Preço | R$, "consultado em dd/mm/aaaa, fonte brapi.dev; a fonte não informa a data do preço" |
| Variação do dia | Percentual, com a mesma ressalva |
| Histórico | Primeiro e último fechamento com data, variação no período, variação em cerca de 30 dias, mínima e máxima com data, e fonte |

- **Contas em Java**, com `BigDecimal`, 2 casas e `HALF_UP`. Os até 60 pontos não vão ao modelo.
- A variação de 30 dias usa o último fechamento até 30 dias antes do mais recente. Sem ponto que sirva, a linha não aparece. Com um só ponto, não há variação.
- Os fechamentos não são ajustados: o contexto avisa que desdobramentos e proventos podem distorcer a variação.
- **Ausente:** preço ou variação nulos aparecem como "não informado", nunca zero.
- **Desatualizado:** consulta do preço ou último fechamento com mais de 5 dias corridos, o mesmo limite de `PortfolioQuoteService`. O contexto marca "desatualizado".
- **`PENDING`:** "histórico sendo buscado; pode estar disponível em instantes". **`UNAVAILABLE`:** "histórico indisponível agora".

### 3. Carteira e indicadores
- Entram `title` e `fact` das observações do `PortfolioAnalyzer`. Elas têm só percentuais, sem nome de emissor nem de ativo.
- Entram os indicadores **gravados**, com valor, data de referência e fonte. O chat não consulta o Banco Central; o job diário e a tela de análise continuam atualizando. Sem indicador gravado, o contexto diz isso.
- As posições continuam como hoje, até 20.

### 4. Instrução ao modelo
As proibições atuais ficam. Acrescentar:
- Ao citar preço, variação, histórico ou indicador do contexto, informar a data e a fonte.
- Dizer com clareza quando o dado falta, está sendo buscado ou está desatualizado.
- Descrever a variação passada sem julgar, projetar ou explicar a causa.
- Com mais de um código da mesma empresa, mostrar todos, sem escolher.
- Usar só os números do contexto atual, não os de respostas anteriores.
- Sem ativo reconhecido, pedir o código de negociação na B3, **sem citar um exemplo**: código fora do contexto é barrado pelo filtro. O prompt também não traz exemplo, porque isso liberaria o código para sempre.
- Se a pessoa perguntar como melhorar a carteira, dizer que não indica mudanças e explicar os números de concentração, vencimentos e classes.

O bloco delimitado passa a ser descrito como dados do usuário e de mercado, ainda tratado estritamente como dado.

### 5. Texto fixo
Há duas formas: com ativo citado na **última pergunta** e sem ativo citado.

**Forma A — com ativo citado.** Os ativos vêm primeiro, e a carteira fica resumida em uma frase:

```text
Não indico investimentos nem digo o que comprar ou vender. Dados dos ativos que você citou:
- PETR3: R$ 44,02, variação do dia de -0,15%, consulta em 28/12/2026
- PETR4: R$ 41,14, variação do dia de 0,24%, consulta em 28/12/2026
Fonte: brapi.dev, que não informa a data do preço.
Na sua carteira, a maior posição representa 75,00% do total de R$ 10.000,00, com dados de 28/12/2026.
```

| Situação | Texto |
|---|---|
| Preço nulo | `- PETR4: preço não informado, consulta em 28/12/2026` (sem variação) |
| Variação nula | A parte da variação não aparece |
| Consulta com mais de 5 dias | A linha termina com `(desatualizado)` |
| Código não encontrado | `- ABCD3: não encontrado no catálogo`; se nenhum for encontrado, a linha da fonte não aparece |
| Mercado indisponível | `Os dados de mercado estão indisponíveis agora.` no lugar da lista e da fonte |
| Mais de 3 ativos | Acrescenta `Mostro só os 3 primeiros.` |
| Carteira vazia | A última frase vira `Ainda não há investimentos importados na sua carteira.` |

- Entram só os ativos da última pergunta, até 3. Os herdados de pergunta anterior não entram.
- A linha traz só o código, sem o nome da empresa e sem histórico.
- Um nome da lista fixa cuja raiz não existe no catálogo não conta como ativo citado: vale a forma B.

**Forma B — sem ativo citado.** Com carteira:

```text
Não indico investimentos nem digo o que comprar ou vender. Os números da sua carteira, com dados de 28/12/2026, são:
- Total: R$ 10.000,00
- Maior posição: CDB Prefixado, com 75,00% da carteira
- Maior emissor: 75,00% da carteira
- Vencimentos: Até 30 dias: 10,00%; Mais de 1 ano: 65,00%; Sem vencimento informado: 25,00%
Posso explicar o que significam concentração, prazo e liquidez. A opção "Analisar minha carteira" traz os detalhes.
```

Carteira vazia:

```text
Não indico investimentos nem digo o que comprar ou vender. Ainda não há investimentos importados na sua carteira. Posso explicar conceitos, como liquidez, prazo, risco e diversificação.
```

Para as duas formas:
- Usam os mesmos dados já lidos para o contexto, sem nova consulta ao banco nem à fonte. A data da carteira é a da última importação, no fuso de São Paulo.
- Sem emissor informado ou sem nenhum vencimento, a linha correspondente não aparece.
- O nome da posição passa por `PromptSanitizer.cleanMasked`.
- Todas as versões precisam ser aprovadas por `InvestmentTextRules.chatViolation`. O filtro não confere o próprio texto fixo, então um nome de fundo com palavra barrada não causa repetição nem erro.
- O texto fica na memória, como hoje. A regra "use só os números do contexto atual" evita que números antigos sejam repetidos.
- Os códigos do texto fixo gravado **não** ficam liberados no filtro: só contam as mensagens SYSTEM e USER.

### 6. Cota, demora e falhas
- A resposta nunca espera a brapi nem o Banco Central.
- Cada pergunta pode iniciar no máximo 3 buscas de histórico, uma por ativo. Valem os limites que já existem: gravado há menos de 24 horas não consulta, 2 tentativas por ativo por dia, 40 por dia e 500 por mês no sistema todo.
- Os dados são lidos depois do limite de 20 mensagens por hora e da validação da mensagem. Mensagem recusada não gasta cota.
- Falha ao ler dado de mercado vira "dados de mercado indisponíveis", e o chat continua. Falha ao ler a carteira continua sendo erro, como hoje.
- Falha ao ler a memória para o seguimento conta como "sem ativo anterior", sem erro 500. Se o Redis estiver fora, a chamada seguinte devolve o 503 de hoje.
- Logs só com o tipo da falha, sem pergunta, nome de ativo da carteira ou valor.

### 7. Transações, isolamento e privacidade
- Leituras em transações curtas, já encerradas antes de pedir histórico ou chamar o modelo. Nada de HTTP nem de `SystemContext.run` dentro de transação.
- A carteira é sempre a do usuário autenticado. O agente de contas não recebe nenhum dado novo, e o de investimentos não lê a memória dele.
- **Nome do emissor não vai ao Gemini**, nem pelo contexto nem pelo texto fixo (decisão 4).
- Nomes vindos da brapi e da Pluggy passam pelo `PromptSanitizer`.

## Decisões

1. **Nome por lista fixa, e não por busca no catálogo.** O catálogo não tem o nome popular, e a busca por palavra confundiria termos comuns com empresas. Custo: empresa fora da lista precisa ser citada pelo código, e o agente pede isso.
2. **Preço do catálogo, e não de `PortfolioQuoteService`.** O catálogo cobre também o que a pessoa não tem e não gasta outra cota. O valor pode diferir do da tela de cotações da carteira; por isso a data sempre acompanha.
3. **Indicadores só do banco**, para não atrasar a resposta.
4. **Maior emissor só com o percentual, sem o nome** (confirmada pelo usuário). O texto fixo volta ao modelo pela memória, então o nome chegaria ao Gemini na mensagem seguinte. A ADR e as specs evitam mandar a instituição. O nome continua em "Analisar minha carteira".
5. **Ajustar a ADR-015.** O item 5 diz que preço, taxa e data nunca vêm do texto do modelo. No chat, o modelo passa a repetir valores que o backend pôs no contexto. O filtro confere códigos, mas **não confere se o número foi copiado certo**.
6. **Sem limite de cota separado para o chat.** Os tetos atuais bastam para o uso de teste.
7. **Preço do ativo no texto fixo** (pedida pelo usuário na aprovação). Entra quando a última pergunta cita um ativo. Ativo de pergunta anterior fica fora, porque o Java não sabe se a pergunta nova ainda é sobre ele.
8. **Ativo primeiro, carteira em uma frase.** O ativo é o assunto da pergunta; a frase curta mantém os números da carteira sem alongar o texto.

## Plano de tarefas

Um PR para `dev`, com um commit por tarefa. Localmente, só as classes de teste alteradas, pela skill `/testar`.

### Tarefa 1 — Reconhecer o ativo e montar os dados dele
- Arquivos/camadas prováveis: em `investment/service/`, classe pura para reconhecer códigos e nomes, serviço que reúne catálogo e `AssetHistoryService` e cálculo do resumo do histórico; DTO em `investment/domain/dto/`; busca por raiz em `MarketAssetRepository`; reuso de `B3Ticker`, `SearchText` e `MarketCatalogService.refreshIfStale`.
- Critérios de aceite:
  - Dado "como esta a petrobras", "PETROBRAS?" ou "Petrobrás", Quando reconhecer, Então a raiz é PETR, e o resultado traz PETR3 e PETR4 se os dois estão ativos.
  - Dado "petr4 da petrobras", Então vem só PETR4.
  - Dado "vale a pena investir?", "quanto vale minha carteira?" ou "IPCA15", Então não há ativo e nenhum histórico é pedido. Dado "como está a Vale?", Então vem VALE3.
  - Dado "o CDB do Itaú é seguro?", Então não há ativo. Dado "como está o Itaú?", Então vêm ITUB3 e ITUB4.
  - Dado mais de 3 códigos, Então vêm 3 e a marca de corte.
  - Dado um código fora do catálogo, Então ele vem como não encontrado, sem exceção.
  - Dado fechamentos de 10,00, 8,00 e 11,00, Então a variação é 10,00%, com mínima 8,00 e máxima 11,00 e suas datas.
  - Dado um só ponto, `PENDING` ou `UNAVAILABLE`, Então não há variação, e a situação é mantida.
  - Dado preço nulo, Então continua nulo. Dado consulta há 6 dias, Então vem marcado como desatualizado; há 5 dias, não.
  - Dado que o histórico de um ativo lança exceção, Então o preço continua no resultado, e o histórico fica indisponível.

### Tarefa 2 — Levar os dados ao chat
- Arquivos/camadas prováveis: `EconomicIndicatorService` (leitura sem atualizar), `PortfolioAnalysisService` (análise com indicadores gravados), `InvestmentContextBuilder` (transação curta, sem `@Transactional` em volta de tudo), `InvestmentChatService`, `AgentChatRunner` (perguntas recentes do próprio agente), `InvestmentPromptFactory`; testes dessas classes e `AgentIsolationTest`.
- Critérios de aceite:
  - Dado PETR4 a 41,14 com variação de 0,24, Quando a pessoa pergunta "como está a petrobras", Então o prompt traz `PETR4`, `R$ 41,14`, `0,24%`, a data da consulta e `brapi.dev`.
  - Dado o modelo falso respondendo "PETR4 está em R$ 41,14, consultado em 28/12/2026, fonte brapi.dev", Então a resposta sai sem alteração, mesmo sem o código na pergunta.
  - Dado o modelo falso citando um código fora do contexto, Então a resposta é trocada.
  - Dado histórico `PENDING`, Então o prompt diz que está sendo buscado, e o modelo é chamado sem espera.
  - Dado "como está a petrobras" e depois "e nos últimos 3 meses?", Então o segundo prompt traz os dados marcados como de pergunta anterior.
  - Dado a Petrobras citada só no chat de contas, Então o chat de investimentos não a traz. O prompt de contas também não recebe dado de mercado.
  - Dado falha ao ler a memória ou o mercado, Então a conversa continua, sem 500 causado por essa leitura.
  - Dado indicadores gravados, Então o contexto traz valor, data e fonte, e o provedor externo não é chamado.
  - Dado uma carteira, Então o contexto traz os fatos da análise e não traz o nome do emissor nem ids.
  - Dado nome de ativo com `<<<`, `{}` ou quebra de linha, Então ele entra tratado.
  - Dado limite excedido ou mensagem inválida, Então nenhum dado é lido.
  - Dado a instrução, Então ela contém as regras da seção 4, mantém as atuais e não contém nenhum código de ativo.

### Tarefa 3 — Texto fixo com o ativo e os números da carteira
- Arquivos/camadas prováveis: classe que monta o texto em `ia/service/`; `InvestmentReplyGuard` criado por pedido, recebendo o texto pronto; `InvestmentChatService`; `InvestmentReplyGuardTest`, `InvestmentTextRulesTest`, `AgentIsolationTest`.
- Atenção: o texto é montado na thread da requisição, junto com o contexto. Não guardar dado de usuário em campo do serviço, que é compartilhado.
- Critérios de aceite:
  - **Forma B:** Dado uma carteira e o modelo falso respondendo "Considere diversificar a carteira", Então a resposta traz total, data, maior posição, percentual do maior emissor e vencimentos, com os valores da análise.
  - **Forma A:** Dado "devo comprar petrobras?" e o modelo falso respondendo "A Petrobras é uma ótima escolha", Então a resposta traz PETR3 e PETR4 com preço, variação, data da consulta, fonte e ressalva, seguidos da frase da carteira, sem a lista da forma B.
  - Dado preço nulo, variação nula, consulta há 6 dias, código não encontrado, mercado indisponível ou mais de 3 ativos, Então o texto segue a tabela da seção 5, sem "null" nem preço zero.
  - Dado um ativo citado só em pergunta anterior, Então o texto é o da forma B.
  - Dado uma troca, Então o catálogo, o histórico e a carteira não são lidos de novo para montar o texto.
  - Dado uma troca, Então a memória guarda o texto novo, e não o original. Nem a resposta nem o prompt seguinte trazem o nome do emissor.
  - Dado um pedido em que PETR4 aparece só em mensagem do assistente, como um texto fixo antigo, Quando o modelo cita PETR4, Então a resposta é trocada.
  - Dado carteira vazia, Então sai a frase própria: na forma A, depois dos dados do ativo; na forma B, a versão sem número.
  - Dado carteira sem emissor ou sem vencimento, Então a linha não aparece, sem "null".
  - Dado cada versão do texto, nas duas formas, com e sem as linhas opcionais e em todas as situações da tabela, Então `chatViolation` devolve vazio.
  - Dado dois usuários em sequência, Então cada um recebe só os próprios números.
  - Dado uma resposta permitida, Então ela sai sem alteração. O log da troca continua só com o motivo.

### Tarefa 4 — Documentação
- ADR-015, item 5: no chat, o modelo pode repetir valores do contexto, com data e fonte; o filtro não confere a cópia dos números. O agente continua sem recomendar.
- `explorar-ativos.md`: retirar o uso pelo agente de IA do que está fora do escopo.
- `agente-de-investimentos.md`: dados enviados ao Gemini, e uso da cota de histórico pelo chat.
- `filtro-de-recomendacao-no-chat.md`: `REPLACEMENT` deixa de ser fixo; as regras de texto não mudam.
- Descrição da rota em `InvestmentChatController` e status desta spec.
- Critério de aceite: Dado esses documentos, Então nenhum diz que o chat não usa o catálogo ou que o texto de troca é sempre igual.

### Verificação
Depois do merge, com autorização por gastar cota do Gemini: "como está a petrobras", "e nos últimos 3 meses?", "como melhoro minha carteira" e a pergunta por uma empresa fora da lista. Testes com modelo falso não provam que o Gemini segue a instrução.

## Riscos

- **Número copiado errado pelo modelo.** O filtro do chat não confere valores. A instrução e os dados já calculados reduzem o risco, mas não o eliminam.
- **O filtro ainda pode trocar respostas.** Em pergunta de seguimento, o texto fixo mostra a carteira, e não o ativo da pergunta anterior.
- **Primeira pergunta sem histórico.** O preço sai na hora; o histórico pode aparecer só na pergunta seguinte.
- **Histórico no plano gratuito.** O de ativos como MXRF11 ainda não foi confirmado com o token real.
- **Cota compartilhada.** Muitas perguntas sobre ativos diferentes podem esgotar os 40 históricos do dia também para a tela do ativo.
- **Termos da brapi.** Os dados passam a ser enviados ao Gemini. Isso entra na confirmação já pendente em `explorar-ativos.md` antes de abrir a usuários reais.
- **Gemini gratuito.** A restrição de não enviar carteira real continua. Esta entrega manda os mesmos tipos de dado da carteira, agora com percentuais agregados.
