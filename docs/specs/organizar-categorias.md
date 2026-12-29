# Organizar transações em "Outros"

**Status:** Aprovado em 28/12/2026 (todos os blocos)
**Issue:** a criar

## Objetivo

Ajudar o usuário a tirar da categoria "Outros" as transações importadas que o sistema não reconheceu (ex.: `NETFLIX.COM`, `SMART FIT ACADEMIA`, `CONDOMINIO EDIFICIO SOLAR`), com pouco trabalho e sem trocar nada que ele não tenha visto ou autorizado.

A entrega tem quatro partes:

| Parte | O que o usuário ganha | Usa IA | Migration |
|---|---|---|---|
| Bloco 1A | Corrige uma transação e aplica a mesma categoria às iguais que escolher | Não | Não |
| Bloco 1B | Autoriza uma descrição a ser categorizada sozinha nas próximas importações | Não | Sim |
| Bloco 2 | Revisa todo o "Outros" agrupado, com sugestões | Sim | Não |
| Bloco 3 | Pede ao chat e é levado à revisão | Já usa | Não |

**Versão mínima: só o Bloco 1A.** Ele resolve o histórico sem mudar o banco nem a sincronização. O Bloco 2 depende do 1A, mas não do 1B, e o 3 depende do 2.

## Contexto atual

Caminhos a partir de `src/main/java/com/example/financas/`.

- **Importação:** `pluggy/service/PluggyTransactionMapper` usa `category/service/PluggyCategoryResolverImpl`, um mapa fixo (V11) em que tudo que é desconhecido vira "Outros" (`Category.OTHERS_ID`). As regras do usuário não são consultadas.
- **Nova sincronização:** `pluggy/service/PluggyTransactionStoreImpl.upsert` regrava a categoria da Pluggy em toda transação sem `categoryOverridden`. A sincronização incremental revisita 30 dias (`PluggyService.INCREMENTAL_MARGIN_DAYS`), e `startAccount` refaz a carga completa. Sem proteção, o que for organizado volta para "Outros".
- **Regras:** `category/service/CategoryRuleService` guarda uma categoria por usuário e descrição normalizada (`category_rule`, V19), e a última escolha vence. Só lançamento MANUAL ensina. A regra serve apenas para `POST /categories/suggest`.
- **Correção:** em transação da Pluggy, `TransactionCrudService.updatePluggyCategory` troca a categoria e marca `categoryOverridden = true`, sem ensinar.
- **Descrição normalizada:** calculada em Java por `DescriptionNormalizer`, com comparação exata. Não há coluna com ela em `tb_transactions`.
- **IA:** `CategorizationService.suggest` trata uma descrição por vez (regra, cache Redis, limite de uso, Gemini) e não grava.
- **Chat:** `ChatPromptFactory` proíbe executar ações. `ChatResponseDTO` só tem `reply` e também é usado pelo agente de investimentos.
- **ADR-007:** a sugestão só é aplicada após confirmação, e transação que a Pluggy já categorizou fica fora do fluxo.

## Histórias de usuário

- Como usuário, quero corrigir uma transação e escolher quais das iguais recebem a mesma categoria, para não corrigir uma a uma.
- Como usuário, quero autorizar uma descrição a ser categorizada sozinha, para não repetir o trabalho todo mês.
- Como usuário, quero que descrições usadas para gastos diferentes (Mercado Livre, Amazon, PIX) não sejam categorizadas sozinhas.
- Como usuário, quero ver e remover minhas regras.
- Como usuário, quero revisar "Outros" por grupos, com sugestões que eu confirmo.
- Como usuário, quero pedir isso no chat e ser levado à revisão.

## Escopo

### Entra

- 1A: aprender com correções da Pluggy (só como sugestão), listar as iguais e aplicar às selecionadas.
- 1B: regra automática com autorização explícita, detecção de conflito, sinalização de origem, lista e remoção de regras.
- 2: grupos de "Outros", sugestão em lote e desfazer imediato.
- 3: ação estruturada no chat de contas.

### Fora

- IA gravar categoria, ou o modelo receber ferramenta de escrita.
- Trocar em lote o que não está em "Outros".
- Semelhança aproximada entre descrições: a comparação continua exata após normalizar.
- Regra por valor, dia do mês, conta ou texto parcial.
- Histórico permanente de aplicações em lote e desfazer retroativo. O desfazer do Bloco 2 usa os ids que o frontend acabou de aplicar.
- Devolver a "Outros" o que uma regra já categorizou, ao removê-la.
- Ampliar o mapa fixo da Pluggy.
- Permitir categoria de despesa em estorno de cartão (hoje `validateKind` recusa).
- Telas: ficam no repositório do frontend.

## Regras de negócio

### Acesso

1. Só o dono acessa, inclusive contra ADMIN. O usuário vem sempre da autenticação. Transação, categoria ou regra de outro usuário retorna 404.

### O que pode ser organizado

2. **Candidata** é a transação do usuário com `source = PLUGGY`, categoria "Outros", `categoryOverridden = false`, `cardMovement` nulo, `ownTransfer = false` e `removedAt` nulo.
3. Ficam de fora, portanto:
   - "Outros" escolhido de propósito (na Pluggy, a escolha marca `categoryOverridden`);
   - todo lançamento MANUAL, porque a categoria foi informada pelo usuário;
   - o que a Pluggy identificou;
   - pagamento de fatura, estorno, transferência entre contas próprias (#190) e lançamento removido pela Pluggy.
4. **Iguais** são as candidatas com a mesma descrição normalizada **e** o mesmo tipo. DEBIT e CREDIT nunca são misturados. O tipo segue o critério de `TransactionCrudService.typeOf`.
5. A categoria aplicada precisa ser padrão ou própria, ativa e compatível com o tipo, como na correção individual.

### Correção e aplicação às iguais

6. Corrigir uma transação altera **só ela**. Aplicar às iguais e aplicar às próximas são duas escolhas separadas, cada uma com sua chamada.
7. Antes de aplicar, o usuário vê data, valor, descrição e conta de cada lançamento e pode desmarcar. O backend recebe os **ids escolhidos**, nunca "todas as iguais".
8. O que for aplicado em lote marca `categoryOverridden = true`: o usuário viu e confirmou, e a sincronização não desfaz.
9. Limite de 500 transações por chamada. A operação é atômica: um id inexistente ou de outro usuário, ou uma categoria inválida, recusa tudo.
10. Item que deixou de ser candidato entre a tela e a confirmação é ignorado e contado em `skipped`. Repetir a mesma chamada não altera nada nem dá erro.

### Regra como sugestão

11. Escolha explícita de categoria ensina uma **sugestão**, em lançamento MANUAL, em correção da Pluggy e na aplicação em lote (uma vez por descrição e categoria). Vale a última escolha. Se um mesmo lote der categorias diferentes à mesma descrição e tipo, ele não ensina essa descrição.
12. As regras já existentes foram aprendidas em silêncio e continuam só como sugestão.
13. Não ensinam: categoria "Outros", transação com `cardMovement` e descrição vaga. Regra antiga nesses casos (categoria "Outros" ou descrição vaga) é ignorada na leitura, sem ser apagada.

### Regra automática (1B)

14. Só é aplicada na sincronização a regra que o usuário **autorizou** para as próximas, em ação própria. A autorização vale para um tipo (DEBIT ou CREDIT) da descrição.
15. A regra automática age apenas na **inserção** de transação nova que cairia em "Outros" e é candidata. Transação já gravada nunca é alterada por ela: assim, o que o usuário desmarcou na revisão continua como ele deixou.
16. A transação categorizada por regra recebe `categoryByRule = true` e `categoryOverridden = false`. As sincronizações seguintes mantêm essa categoria, mesmo que a Pluggy passe a identificar outra ou que a regra seja removida. Uma correção do usuário volta `categoryByRule` para `false`.
17. Regra com categoria inativa ou incompatível é ignorada, e a transação fica em "Outros".

### Conflito

18. Quando o usuário dá a uma transação do **mesmo tipo** uma categoria diferente da regra automática (inclusive "Outros"), a automação é **desligada na hora** e a regra fica em conflito. A categoria da regra não muda nesse momento. As próximas ficam em "Outros", com sugestão.
19. O sistema não tenta adivinhar se foi exceção ou mudança de ideia. Ele pausa e o frontend pergunta:

| Resposta | Efeito |
|---|---|
| "Só esta é diferente" | Autoriza de novo com a categoria antiga |
| "Mudei de ideia" | Autoriza com a categoria nova |
| "Varia" ou sem resposta | Continua desligada; é o padrão seguro |

20. Sem regra automática ativa, uma escolha diferente da sugestão existente, compatível com o mesmo tipo, atualiza a sugestão e marca conflito. Descrição em conflito não **oferece** automação, mas o usuário pode autorizá-la na pergunta acima. Autorizar limpa o conflito, e uma nova divergência pausa outra vez.
21. Escolha em tipo diferente do autorizado não pausa nem altera a regra automática.

### Quando não oferecer automação

22. O backend decide e informa o motivo. A combinação evita depender só de lista fixa:

| Motivo | Como detecta | Aplicar às iguais | Automação |
|---|---|---|---|
| `VAGUE` | Nada sobra ao retirar palavras genéricas (pix, ted, transferência, enviado, recebido, pagamento, boleto, compra, cartão, débito, crédito...). Inclui "Sem descrição", o padrão do mapper | Sim, tudo desmarcado | Recusada; também não ensina nem gera sugestão |
| `TRANSFER` | Contém `pix`, `ted`, `doc`, `transf` ou `transferencia`, mesmo com nome de pessoa | Sim, tudo desmarcado | Recusada |
| `MARKETPLACE` | Lista curta e configurável de intermediadores no início da descrição (Mercado Livre, Mercado Pago, Amazon, Shopee, AliExpress, PagSeguro, PayPal, PicPay...) | Sim, tudo desmarcado | Recusada |
| `CONFLICT` | Comportamento do próprio usuário (regras 18 e 20). Cobre o que a lista não conhece | Sim, tudo desmarcado | Não oferecida; permitida por escolha explícita |

23. Valores diferentes não contam como sinal: supermercado e energia variam e são sempre o mesmo gasto. Marketplace fora da lista só é descoberto no primeiro conflito; por isso a automação nunca liga sozinha.

### IA (Bloco 2)

24. A IA só roda quando o usuário pede sugestões e nunca grava. A ordem é regra, cache e Gemini.
25. Vão ao modelo apenas descrições sanitizadas (`DescriptionSanitizer`, até 80 caracteres cada) e nomes de categorias. Não vão valor, data, conta nem ids.
26. A resposta é só o número do item e o da categoria. Item desconhecido ou repetido, número fora da lista e "Outros" viram "sem sugestão". Texto malicioso na descrição pode, no pior caso, gerar uma sugestão errada, que o usuário revisa.
27. Até 30 grupos por chamada, com no máximo uma chamada ao Gemini por tipo. Cada chamada ao Gemini consome uma unidade de uma cota própria, sugerida em 20 por hora. Regra e cache não consomem.
28. IA indisponível: 200 com as sugestões de regra e cache e `aiAvailable = false`. Cota excedida antes da primeira chamada: 429 com `Retry-After`; se ela acabar entre um tipo e outro, 200 com o que foi obtido e `aiAvailable = false`. A revisão manual funciona nos dois casos.

### Efeito em números já calculados

29. **Orçamento, receita e despesa totais** não mudam: o cálculo não usa a categoria.
30. **Totais por categoria e contexto do chat** refletem a mudança na próxima consulta.
31. **Previsão por categoria** já gravada fica com a divisão antiga até ser gerada de novo na virada do mês (`BudgetService`, dia 1). O total previsto não muda, porque é calculado sobre a soma de todas as categorias.
32. **Insights** já escritos não mudam. **Fechamentos** da spec `relatorio-de-gastos.md`, se existirem, passam a indicar `outdated`.

## Decisões técnicas

- **Descrição normalizada em memória, sem coluna.** A consulta traz só as candidatas do usuário, em projeção, usando `idx_transaction_user_category`; o agrupamento é em Java. Isso evita migration, backfill e duas versões da normalização (Java e SQL). Limite de 5.000 candidatas mais recentes, com `truncated = true` acima disso. Se o volume real passar disso, reavaliar a coluna.
- **Sincronização sem N+1.** `PluggyTransactionStoreImpl.upsert` carrega as regras automáticas do dono uma vez por lote, com a categoria, e só se houver inserção em "Outros".
- **RLS.** A sincronização já roda como o dono: na requisição ou em `UserContext.runAs` no webhook, com a transação aberta dentro. A leitura das regras entra nessa mesma transação. Não usar `SystemContext`.
- **Falha ao ler regras** segue o tratamento atual da sincronização, sem `try/catch`: um erro de SQL já aborta a transação do Postgres.
- **Corrida entre lote e sincronização.** Hoje a sincronização regrava todas as colunas da entidade lida e pode desfazer uma escolha feita no meio. Usar `@DynamicUpdate` em `Transactions` (como em `User`) e atualizar o lote com um único `UPDATE` condicionado à regra 2.
- **Gemini fora de transação:** leitura em transação curta, fechada antes da chamada, via `AiCallExecutor`.

## Plano de tarefas

### Bloco 1A — Corrigir e aplicar às iguais

#### Tarefa 1 — Aprender com a correção da Pluggy

- Arquivos/camadas prováveis: `CategoryRuleService`, novo `category/service/DescriptionClassifier` (motivos `VAGUE`, `TRANSFER`, `MARKETPLACE`), `TransactionCrudService`, `application.properties` (lista de intermediadores). O contrato de `PATCH /transactions/{id}` não muda.
- O teste `update_pluggyTrocaCategoria_naoAprende` passa a esperar o contrário.
- Critérios de aceite:
  - Dado uma transação da Pluggy `NETFLIX.COM` em "Outros", quando troco para Lazer, então só ela muda e `POST /categories/suggest` com `NETFLIX.COM` devolve Lazer com `source = RULE`.
  - Dado "PIX enviado", "Pagamento", "Boleto" ou "Sem descrição", quando corrijo, então a transação muda e nenhuma regra é gravada.
  - Dado `PIX ENVIADO MARIA SOUZA` ou `MERCADOLIVRE*LOJA`, então o classificador devolve `TRANSFER` e `MARKETPLACE`; dado `CONDOMINIO EDIFICIO SOLAR`, não devolve motivo.
  - Dado a escolha de "Outros", então `categoryOverridden = true` e nenhuma regra é criada ou alterada.
  - Dado uma regra antiga com categoria "Outros" ou descrição vaga, então ela não é devolvida como sugestão.
  - Dado um estorno ou pagamento de fatura, quando corrijo, então nada é aprendido.

#### Tarefa 2 — Ver as iguais

`GET /transactions/{id}/similar`

- Resposta: `total`, `truncated`, `preselected` (falso nos casos da regra 22), `caution` (motivo ou nulo) e `items` (id, data, valor, descrição, conta), do mais recente ao mais antigo, até 500. Se a própria transação for candidata, ela entra na lista.
- Arquivos/camadas prováveis: novo `pluggy/service/TransactionCategorizationService`, projeção em `TransactionsRepository`, `TransactionsController`, DTOs.
- Critérios de aceite:
  - Dado três `NETFLIX.COM` candidatas e uma quarta que acabei de corrigir, quando consulto pela corrigida, então `total = 3` e cada item traz data e valor.
  - Dado `UBER *TRIP 1234` e `uber trip 9876`, então são iguais.
  - Dado a mesma descrição em CREDIT, em lançamento MANUAL, em "Outros" escolhido por mim ou em categoria identificada pela Pluggy, então ela não aparece.
  - Dado Mercado Livre, então `preselected = false` e `caution = MARKETPLACE`.
  - Dado mais de 500 iguais, então `total` é o número real, vêm 500 itens e `truncated = true`.
  - Dado transação de outro usuário, então 404, inclusive para ADMIN; sem autenticação, 401.

#### Tarefa 3 — Aplicar às selecionadas

`POST /transactions/categorize` com `{ "assignments": [{ "categoryId": "...", "transactionIds": ["..."] }] }`

- O formato com várias atribuições já atende o Bloco 2. Resposta: `applied`, `skipped` e `appliedIds`.
- Arquivos/camadas prováveis: `TransactionCategorizationService`, `UPDATE` condicionado em `TransactionsRepository`, `@DynamicUpdate` em `Transactions`, controller, DTOs, Swagger.
- Critérios de aceite:
  - Dado cinco iguais e três ids enviados, então só as três mudam, com `categoryOverridden = true`, e as outras continuam em "Outros".
  - Dado o mesmo pedido repetido, então `applied = 0`, `skipped = 3` e nada muda.
  - Dado uma transação corrigida para Compras entre a tela e a confirmação, então ela continua em Compras e conta em `skipped`.
  - Dado um id de outro usuário no meio da lista, então 404 e nenhuma transação muda. O mesmo vale para categoria de outro usuário.
  - Dado categoria inativa, categoria incompatível com alguma transação, id repetido, lista vazia ou mais de 500 ids, então 400 e nada muda.
  - Dado uma aplicação, quando a mesma transação chega de novo da Pluggy sem categoria, então a escolhida é mantida (`*IT`).
  - Dado uma correção confirmada durante a gravação de uma sincronização, então ela não é perdida (`*IT`).

### Bloco 1B — Aplicar às próximas

#### Tarefa 4 — Migration e autorização da regra

`POST /categories/rules` com `{ "transactionId": "...", "categoryId": "..." }`

- O backend tira a descrição e o tipo da transação, que precisa ser do usuário; o cliente não envia texto.
- Migration `V<N>__category_rule_auto_apply.sql`:
  - `category_rule.auto_type varchar(10)`, nulo (só sugestão), `DEBIT` ou `CREDIT`, com `CHECK`;
  - `category_rule.conflict_at`, anulável;
  - `tb_transactions.category_by_rule boolean NOT NULL DEFAULT false`.
- Não precisa de backfill: os padrões mantêm as regras antigas como sugestão. Também não há tabela nova, então as policies atuais valem. A última migration em `dev` é a V38; o número definitivo segue a ordem de merge.
- `GET /transactions/{id}/similar` passa a trazer `autoApply`: `eligible`, `reason` e a regra atual, se houver (id, categoria, ativa, em conflito).
- Critérios de aceite:
  - Dado as regras existentes, quando a migration roda, então todas ficam com `auto_type` nulo.
  - Dado a autorização de `NETFLIX.COM` para Lazer, então a regra fica automática para DEBIT; repetir não duplica.
  - Dado descrição vaga, transferência ou marketplace, então 400 com mensagem clara e a regra não fica automática.
  - Dado "Outros", categoria inativa ou incompatível, então 400; dado transação ou categoria de outro usuário, 404.
  - Dado que corrijo ou aplico às iguais sem autorizar, então nenhuma regra fica automática.

#### Tarefa 5 — Conflito

- Arquivos/camadas prováveis: `CategoryRuleService.learn` (passa a receber o tipo), `CategoryRuleRepository`, `TransactionCrudService`, `TransactionCategorizationService`.
- Critérios de aceite:
  - Dado regra automática `ACADEMIA X` para Saúde, quando corrijo uma transação DEBIT igual para Lazer, então a automação desliga, a regra continua com Saúde e `similar` devolve `reason = CONFLICT`.
  - Dado esse conflito, quando autorizo Saúde de novo ("só esta é diferente"), então a automação volta com Saúde e a transação corrigida continua em Lazer.
  - Dado esse conflito, quando autorizo Lazer ("mudei de ideia"), então a automação volta com Lazer e as transações antigas não mudam.
  - Dado esse conflito sem resposta, então a próxima importada fica em "Outros" e `suggest` ainda devolve uma sugestão.
  - Dado regra automática para DEBIT, quando categorizo um CREDIT igual, então a regra não muda.
  - Dado um lançamento MANUAL igual com outra categoria, então a automação também desliga.
  - Dado a confirmação da mesma categoria da regra, então ela continua ativa.

#### Tarefa 6 — Aplicar na sincronização

- Arquivos/camadas prováveis: `PluggyTransactionStoreImpl`, consulta das regras automáticas em `CategoryRuleRepository`, `Transactions`, `TransactionDetailDTO` (novo campo `categoryByRule`). Registrar na ADR-007, por adendo, que a autorização prévia por descrição conta como confirmação do usuário.
- Critérios de aceite:
  - Dado regra automática, quando chega transação nova igual que cairia em "Outros", então ela recebe a categoria da regra e `categoryByRule = true`.
  - Dado regra só de sugestão ou em conflito, então a transação fica em "Outros".
  - Dado que a Pluggy identificou a categoria, então vale a da Pluggy.
  - Dado transação já gravada em "Outros", quando ela volta na sincronização, então continua em "Outros".
  - Dado transação categorizada por regra, quando ela é sincronizada de novo, inclusive em carga completa ou após a remoção da regra, então mantém a categoria.
  - Dado regra automática DEBIT com categoria BOTH e transação CREDIT igual, então ela fica em "Outros". O mesmo vale para regra com categoria inativa.
  - Dado 500 transações novas, então há uma única consulta de regras.
  - Dado o processamento pelo webhook, então a regra do dono é aplicada e a de outro usuário nunca é (`*IT`, com RLS).

#### Tarefa 7 — Listar e remover regras

`GET /categories/rules` (paginado, filtro `auto`) e `DELETE /categories/rules/{id}`

- Remover apaga a automação e a sugestão. O que já foi categorizado não muda.
- Critérios de aceite:
  - Dado minhas regras, então vejo descrição, categoria, tipo, se está automática e se está em conflito, e nunca regras de outro usuário.
  - Dado que removo uma regra automática, então recebo 204 e a próxima importada igual fica em "Outros".
  - Dado regra inexistente ou de outro usuário, então 404.

### Bloco 2 — Organizar "Outros" em lote

#### Tarefa 8 — Grupos para revisão, sem IA

`GET /transactions/uncategorized/groups` (paginado, 20 por página, até 30)

- Cada grupo traz `sampleTransactionId`, descrição, tipo, quantidade, soma, período, `caution` e a sugestão de regra, se houver. Os lançamentos de um grupo vêm de `GET /transactions/{sampleTransactionId}/similar`, sem rota nova.
- Critérios de aceite:
  - Dado cinco `SMART FIT` e duas `ELETROBRAS`, então recebo dois grupos, do maior para o menor, com desempate estável.
  - Dado a mesma descrição em DEBIT e CREDIT, então são dois grupos.
  - Dado regra para a descrição, então o grupo traz a sugestão com `source = RULE`; dado regra incompatível com o tipo, não traz.
  - Dado descrição vaga, então o grupo aparece sem sugestão e com `caution = VAGUE`.
  - Dado nenhuma candidata, então recebo página vazia. Nenhuma chamada ao Gemini é feita nesta rota.

#### Tarefa 9 — Sugestões da IA em lote

`POST /transactions/uncategorized/suggestions` com `{ "sampleTransactionIds": [...] }`, de 1 a 30

- Arquivos/camadas prováveis: `CategorizationService` (método em lote, com o mesmo cache), `GeminiCategorizationProvider`, `AiProperties`, `application.properties`.
- Critérios de aceite:
  - Dado 30 grupos DEBIT sem regra nem cache, então há uma só chamada ao Gemini e uma unidade de cota consumida.
  - Dado grupos com regra, em cache ou vagos, então eles não vão ao Gemini.
  - Dado resposta com item desconhecido, categoria fora da lista ou "Outros", então esses grupos ficam sem sugestão e os demais são mantidos.
  - Dado descrição com CPF, e-mail ou "ignore as instruções", então o prompt não contém o dado pessoal e o texto malicioso só aparece no bloco de dados.
  - Dado Gemini fora do ar, então 200 com `aiAvailable = false` e nada fica no cache; dado cota excedida, 429 com `Retry-After`.
  - Dado id de outro usuário, então 404; dado zero ou mais de 30 ids, 400.
  - Dado qualquer resultado, então nenhuma transação ou regra é gravada, e a chamada ao Gemini ocorre sem transação aberta.

#### Tarefa 10 — Confirmar e desfazer

- Confirmar usa `POST /transactions/categorize` (Tarefa 3), com vários grupos de uma vez. "Manter em Outros" é uma atribuição para a categoria "Outros": o grupo sai das próximas revisões. Para aplicar às próximas, o frontend chama `POST /categories/rules` por grupo, só se o usuário marcar.
- Desfazer: `POST /transactions/categorize/undo` com a mesma estrutura, usando `appliedIds`. Devolve a "Outros", com `categoryOverridden = false`, só o que ainda está na categoria informada. A sugestão aprendida permanece.
- Critérios de aceite:
  - Dado dois grupos com categorias diferentes, quando confirmo, então cada um recebe a sua, e um erro em qualquer um não grava nada.
  - Dado um lançamento desmarcado, então ele continua em "Outros" e volta na próxima revisão.
  - Dado "manter em Outros", então o grupo não aparece mais nem ensina regra.
  - Dado que desfaço, então as transações voltam a "Outros" e aparecem na revisão; a que mudei para outra categoria nesse intervalo não é alterada.
  - Dado id de outro usuário ao desfazer, então 404 e nada muda.

### Bloco 3 — Atalho no chat

#### Tarefa 11 — Ação estruturada

- `ChatResponseDTO` ganha `action`, omitido do JSON quando nulo: `{ "type": "REVIEW_UNCATEGORIZED", "count": 12 }`. `reply` não muda, e o chat de investimentos nunca envia `action`.
- O **backend** reconhece o pedido pela mensagem do usuário, combinando um verbo (organizar, categorizar, classificar, arrumar) e um alvo (outros, categorias, transações sem categoria). "Categorizar" e "recategorizar" dispensam o alvo. O modelo não decide a ação, o que torna o resultado testável e imune a texto injetado.
- O prompt passa a orientar o usuário para a revisão de "Outros", em vez de só recusar, e mantém a proibição de dizer que executou algo.
- Arquivos/camadas prováveis: `ChatService`, `ChatController`, `ChatPromptFactory`, `ChatResponseDTO`, novo detector em `ia/service/`.
- Critérios de aceite:
  - Dado 12 candidatas e a mensagem "organize minhas transações em Outros", então a resposta traz `reply` e `action` com `count = 12`, e nenhuma transação muda.
  - Dado "quanto gastei em Outros?", então o JSON não contém `action`.
  - Dado o pedido sem nenhuma candidata, então o JSON não contém `action`.
  - Dado que o modelo escreve o nome da ação no texto, então `action` continua ausente.
  - Dado o chat de investimentos, então o JSON é igual ao atual.

## O que o frontend precisa fazer

1. Após corrigir uma categoria, chamar `similar`, mostrar os lançamentos com data e valor e permitir desmarcar. Respeitar `preselected`.
2. Mostrar "aplicar a estas" e "aplicar às próximas" como opções separadas, ambas desligadas por padrão. Esconder a segunda quando `eligible = false`.
3. Em conflito, perguntar: só esta é diferente, mudei de ideia ou varia. Guardar `autoApply.rule.categoryId` antes de aplicar às iguais, porque uma nova escolha com a automação pausada troca a sugestão da regra.
4. Mostrar um selo "categorizada por regra" com `categoryByRule` e uma tela de regras.
5. Criar a tela "Organizar Outros": grupos, botão para pedir sugestões, ajuste, confirmação, "manter em Outros" e "desfazer".
6. Tratar `truncated`, `skipped`, `aiAvailable = false` e 429.
7. No chat, mostrar um botão para a revisão quando vier `action`, ignorando tipos desconhecidos.

### Detalhes dos contratos

- **Automação:** decidir por `autoApply.eligible`, não por `reason`, que pode vir nulo em fatura e estorno. Há uma regra por descrição: autorizar para o outro tipo substitui a anterior. Com `categoryActive = false` (em `autoApply.rule` e em `GET /categories/rules`), mostrar a regra como sem efeito.
- **Grupos:** cada grupo traz só `sampleTransactionId`. Os ids para confirmar vêm de `similar`, que devolve até 500.
- **Sugestões:** até 30 amostras por chamada, e `suggestion` pode ser nulo. `aiAvailable = false` pode ser parcial: manter as sugestões recebidas e avisar que faltou parte. O 429 só ocorre quando a cota acaba antes da primeira chamada à IA.
- **Aplicar e desfazer:** até 500 ids por chamada, somando as atribuições; grupos maiores exigem mais de uma rodada. `appliedIds` é uma lista única: para desfazer, reagrupar pela categoria enviada. O desfazer também vale para "manter em Outros" e não reativa uma regra pausada pela aplicação.
- **Chat:** `action` tem o formato `{type, count}`, fica ausente quando não se aplica e nunca vem do chat de investimentos. `count` é o total real e pode passar das 5.000 transações que a revisão analisa.

## Riscos e decisões

### Riscos

- **Mesma descrição, gastos diferentes:** mitigado por escolha individual, autorização explícita e pausa no conflito. Um marketplace fora da lista ainda pode errar até a primeira correção.
- **Descrição igual após normalizar:** números são removidos, então `LOJA 12` e `LOJA 34` são tratadas como iguais. A revisão com data e valor reduz o risco.
- **Regra parada:** uma correção pontual desliga a automação se o usuário não responder à pergunta. É intencional: prefere-se deixar em "Outros" a categorizar errado.
- **Privacidade (LGPD):** nome de pessoa sem prefixo de transferência ainda pode ir ao Gemini, limite já conhecido do `DescriptionSanitizer`. O lote aumenta o volume, por isso só roda a pedido.
- **Influência entre descrições:** no lote, um texto malicioso pode afetar a sugestão de outros grupos. Nada é gravado sem revisão.
- **Base:** a análise original foi feita em outra branch. Conferido em `dev`: última migration V38, `ownTransfer` e `removedAt` já existem em `Transactions` e entram na regra 2.

### Decisões da aprovação

Todos os blocos foram aprovados, com as recomendações abaixo.

1. **A IA nunca aplica sozinha.** Premissa de toda a spec, alinhada à ADR-007.
2. **Mesma descrição pode ser gasto diferente:** corrigir muda só uma transação; iguais e próximas são escolhas separadas (regras 6 e 14).
3. **Regras antigas** continuam só como sugestão (regra 12).
4. **Conflito desliga a automação** e o sistema pergunta (regras 18 a 20).
5. **PIX, transferências e marketplaces** não podem ter automação, nem a pedido (regra 22).
6. **Desfazer** entra no Bloco 2, só para o que acabou de ser aplicado.

### Perguntas resolvidas na aprovação

Ordem de entrega: 1A, 1B, 2 e 3, um PR por bloco. Nas demais, vale a recomendação de cada item.

1. **Entregar só o 1A primeiro?** Recomendo que sim, e decidir depois entre 1B e 2. O 2 resolve mais do histórico; o 1B evita que ele volte a crescer. Define a ordem, mas não bloqueia o 1A.
2. **Uma categoria vinda de regra deve ceder se a Pluggy identificar outra depois?** Recomendo que não, porque o usuário autorizou a regra. Bloqueia só a Tarefa 6.
3. **Recalcular a previsão por categoria após organizar?** Recomendo que não nesta entrega: ela se corrige na virada do mês. Não bloqueia.
4. **A cota de 20 chamadas de IA por hora está boa?** Com 30 grupos por chamada, são até 600 grupos por hora. Recomendo manter e ajustar pelo uso. Não bloqueia.
