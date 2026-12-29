# ADR-007: Forecast e autocategorização de transações implementados no back-end Java

## Status
Aceito em 20/12/2026. Substitui parcialmente a ADR-003 nos itens RF-06 e RF-07; o chatbot RF-09 continua conforme a ADR-003.

## Contexto
A ADR-003 definiu que a autocategorização de transações (RF-06) e o forecasting de gastos (RF-07) seriam responsabilidade de um microsserviço Python (FastAPI) com Scikit-Learn e Statsmodels, consumido pelo back-end Java via HTTP. Em 16/12/2026, esse microsserviço continua inexistente: não há diretório, repositório ou código dele no projeto, e RF-06 e RF-07 permanecem não iniciados.

O estado atual do código relevante para esta decisão é:
- O back-end Java já tem o Spring AI 2.0.0 com o modelo Google Gemini configurado (`spring-ai-starter-model-google-genai`, `ChatMemoryConfig`), embora ainda sem consumidor em controller ou service.
- A entidade `Forecast` e o `ForecastRepository` existem em `pluggy/domain/entity`, mas não têm uso. Hoje `Forecast` referencia um `Budget` (obrigatório), e o único cálculo de previsão é o `monthForecast` de `BudgetService`: a soma das despesas do usuário no período dividida por 3.
- As transações vindas da Pluggy já chegam categorizadas (`Transactions.category`, texto livre), e não existe entidade de categoria nativa (ver ADR-006).
- O projeto roda hoje com um único serviço de API (`docker-compose.yml`), e a decisão de produto é manter a implantação em instância única.
- Não existe dataset rotulado de transações categorizadas para treinar um classificador Scikit-Learn.

Manter o microsserviço Python adicionaria um segundo serviço para implantar, monitorar e versionar (contrato HTTP), além de um novo ponto de falha, num momento em que a equipe tem familiaridade com o ecossistema Spring (ADR-001) e o volume de dados por usuário é pequeno.

## Decisão
A autocategorização (RF-06) e o forecasting (RF-07) serão implementados no próprio back-end Java, atrás de interfaces (por exemplo, `ForecastProvider` e `CategorizationProvider`), de forma que uma implementação baseada em microsserviço Python possa ser introduzida no futuro sem mudar os endpoints expostos ao front-end.

1. **Forecast (RF-07):** modelo estatístico em Java puro, usando média móvel ponderada dos últimos meses com maior peso para os mais recentes, somada a um ajuste sazonal simples (comparação com o mesmo mês do ano anterior, quando existir). O cálculo usa `BigDecimal`, em BRL. O resultado é persistido na entidade `Forecast` existente, por usuário e por mês, no total; por categoria, apenas quando existir o modelo unificado de transações com `Category` (ADR-006). Como `Forecast` hoje exige um `Budget`, a modelagem deverá ser ajustada na implementação.
2. **Autocategorização (RF-06):** em duas etapas.
   - Primeiro, regras aprendidas com as escolhas anteriores do próprio usuário (mesma descrição normalizada leva à mesma categoria).
   - Sem regra aplicável, fallback para o Gemini via Spring AI, com saída estruturada restrita às categorias disponíveis para o usuário (padrão do sistema e customizadas, conforme ADR-006).
   - Nenhum dado pessoal é enviado ao modelo: apenas a descrição da transação, sem identificadores do usuário, e a lista de categorias.
   - O resultado é uma sugestão, aplicada somente após confirmação do usuário. As transações da Pluggy que já chegam categorizadas não passam por esse fluxo.
3. As interfaces `ForecastProvider` e `CategorizationProvider` são o ponto de troca: os services dependem apenas delas, e uma futura implementação remota (microsserviço Python) deve respeitar o mesmo contrato, preservando endpoints e DTOs da API.
4. O chatbot (RF-09) permanece conforme a ADR-003: responsabilidade do back-end Java via Spring AI e Gemini.

## Consequências
**Ganhos:**
- Um único artefato para implantar e monitorar, sem segundo serviço, contrato HTTP versionado ou ponto de falha adicional, coerente com a implantação em instância única.
- Aproveita a familiaridade da equipe com Spring (ADR-001) e a infraestrutura de IA já configurada (Spring AI + Gemini).
- Não depende de um dataset rotulado inexistente: o aprendizado vem das escolhas do próprio usuário e o fallback usa um modelo generativo já disponível.
- As interfaces mantêm aberta a opção de um microsserviço Python no futuro, sem mudar os endpoints.
- A entidade `Forecast`, hoje sem uso, passa a ter finalidade.

**Custos e limitações aceitas:**
- O ecossistema de ML e estatística em Java é menos maduro que o de Python, e modelos mais sofisticados (séries temporais com Statsmodels, classificadores treinados) ficam mais difíceis de adotar; a precisão do forecast estatístico simples é limitada, principalmente com poucos meses de histórico.
- O fallback com Gemini implica custo por token, latência e dependência de disponibilidade externa, exigindo tratamento de falha (sem sugestão, o usuário categoriza manualmente).
- O envio de descrições de transações ao Gemini exige validar a política de dados do provedor e a adequação à LGPD, e nenhum dado pessoal deve ser incluído nas requisições.
- `spring-boot-starter-restclient`, que a ADR-003 previa usar para chamar o microsserviço, deixa de ter esse uso previsto e pode ser revisto como dependência.
- A autocategorização depende de um modelo de categorias nativo (ADR-006) ainda não implementado; até lá, a sugestão só pode operar sobre o campo textual `category` existente, e o forecast por categoria fica fora do escopo inicial.

## Relação com outras ADRs
- **ADR-010:** as tabelas do forecast/budget estão sob RLS; os jobs que calculam previsões rodam em contexto de sistema e a leitura pelo usuário segue o RLS.
- **ADR-003:** substituída parcialmente por esta ADR nos itens RF-06 e RF-07 (decisões 2 e 3 da ADR-003, relativas ao microsserviço Python). A decisão 1 (chatbot RF-09 no back-end Java via Spring AI) permanece válida. Com a aceitação desta ADR, o status da ADR-003 passou a: "Aceito, parcialmente substituído pela ADR-007 nos itens RF-06 (autocategorização) e RF-07 (forecast): as decisões 2 e 3 deste ADR (microsserviço Python) deixam de valer. A decisão 1 (chatbot RF-09 no back-end Java via Spring AI) permanece vigente."
- **ADR-006:** define as categorias nativas (padrão do sistema e customizadas por usuário) que restringem a saída da autocategorização e viabilizam o forecast por categoria.
- **ADR-001:** a decisão reforça a adoção de Java/Spring Boot como back-end principal e a familiaridade da equipe com o ecossistema Spring.

## Adendo: regra automática autorizada por descrição
A autorização prévia por descrição conta como a confirmação exigida pela decisão 2. Só é automática a regra que o usuário autorizou em ação própria, para um tipo (DEBIT ou CREDIT); as demais continuam apenas como sugestão, e a IA nunca aplica categoria.

- Age somente na inserção de transação importada que cairia em "Outros"; a transação fica marcada com `categoryByRule` e mantém a categoria nas sincronizações seguintes, mesmo que a Pluggy passe a identificar outra ou que a regra seja removida.
- Uma escolha divergente do usuário desliga a automação (conflito) até nova autorização.
- Descrições genéricas, transferências e intermediadores de compra não podem ter automação.

Especificação: `docs/specs/organizar-categorias.md`.
