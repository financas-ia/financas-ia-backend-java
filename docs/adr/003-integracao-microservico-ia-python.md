# ADR-003: Estratégia de integração do microsserviço de Inteligência de Dados (Python/FastAPI)

## Status
Aceito, parcialmente substituído pela [ADR-007](007-forecast-e-autocategorizacao-no-java.md) nos itens RF-06 (autocategorização) e RF-07 (forecast): as decisões 2 e 3 deste ADR (microsserviço Python) deixam de valer. A decisão 1 (chatbot RF-09 no back-end Java via Spring AI) permanece vigente.

## Contexto
O escopo original prevê um microsserviço dedicado em Python (FastAPI), responsável por três capacidades de IA: (1) autocategorização de transações via Scikit-Learn, (2) forecasting/projeção de gastos via Statsmodels, e (3) motor conversacional de chatbot via OpenAI API/LangChain ou modelo open-source via Hugging Face.

Inspecionando o workspace atual, não existe nenhum diretório, repositório ou código-fonte referente a esse microsserviço Python. O único indício de direção estratégica relacionada a IA encontrado no código é a dependência `spring-ai-starter-model-google-genai` (Spring AI 2.0.0, modelo Google Gemini) já declarada no `pom.xml` do back-end Java, com a chave de API configurada via variável de ambiente (`GEMINI_KEY`) em `application.properties`. Contudo, em 16/12/2026 o código de produção apenas configura a infraestrutura: `ChatMemoryConfig` declara os beans `ChatMemory` (com repositório Redis) e `ChatClient`, e existem a entidade `Ia` e o `IaRepository`, mas nenhum controller ou service injeta esse `ChatClient`, e nenhum endpoint relacionado a chatbot, autocategorização ou forecasting foi localizado. Há apenas a entidade `Forecast`/`ForecastRepository`, sem uso, e um cálculo simples de `monthForecast` em `BudgetService` (soma das despesas do usuário no período dividida por 3), que não constitui um modelo de projeção.

A divisão de responsabilidades entre o back-end Java e o microsserviço Python fica definida por este ADR, encerrando a ambiguidade: o chatbot é responsabilidade exclusiva do back-end Java (via Spring AI), e o microsserviço Python fica restrito às tarefas de dados tabulares que exigem bibliotecas de ciência de dados maduras, sem maturidade equivalente no ecossistema Java.

## Decisão
Fica definida a seguinte divisão de responsabilidades, sem sobreposição entre back-end Java e microsserviço Python:

1. **Chatbot conversacional (RF-09):** é responsabilidade exclusiva do back-end Java, integrado diretamente via Spring AI, consumindo o modelo Google Gemini (substituindo a opção original OpenAI API/LangChain/Hugging Face). O microsserviço Python **não participa** do fluxo de chatbot em nenhuma hipótese. O back-end Java atua como orquestrador, repassando ao modelo o contexto do usuário autenticado (saldo, transações, metas) obtido do próprio banco PostgreSQL, preservando o isolamento de contexto por sessão exigido pelo critério de aceite do RF-09.
2. **Autocategorização de transações (RF-06) e Forecasting de gastos (RF-07):** são responsabilidade exclusiva de um microsserviço Python (FastAPI), a ser criado, restrito a estas duas capacidades: autocategorização via Pandas/Scikit-Learn (classificação de categoria a partir da descrição da transação) e forecasting via Statsmodels (projeção de curva de gastos). Este microsserviço não expõe nenhuma funcionalidade de chatbot ou LLM conversacional. O back-end Java consumirá esse microsserviço via chamada HTTP síncrona (REST), usando `spring-boot-starter-restclient` (já presente no `pom.xml` e hoje sem uso identificado), expondo os resultados ao front-end através dos mesmos endpoints principais da API.
3. O microsserviço Python não terá acesso direto ao banco de dados principal; receberá e devolverá apenas os dados estritamente necessários via contrato HTTP versionado, documentado em Swagger/OpenAPI, para preservar baixo acoplamento e permitir substituição futura do motor de ML sem impacto no back-end Java. Se o microsserviço Python vier a precisar de dados, não receberá credenciais do banco; qualquer acesso direto futuro usará um papel próprio, sujeito às policies de RLS (ADR-010).

## Consequências
**Ganhos:**
- Reaproveita a maturidade comprovada do ecossistema Python para tarefas de dados tabulares, sem forçar reimplementação dessas capacidades em Java.
- Simplifica o fluxo do chatbot (menor número de saltos de rede), delegando a complexidade do motor conversacional a um provedor de LLM gerenciado (Gemini), reduzindo custo operacional de manter infraestrutura própria de inferência.
- Mantém o desacoplamento recomendado no escopo original (arquitetura de microsserviços) apenas onde há real ganho técnico (modelos estatísticos/ML clássicos), evitando overhead de um segundo serviço apenas para orquestrar prompts de chatbot.

**Custos e limitações aceitas:**
- A divisão de responsabilidades está decidida, mas o microsserviço Python ainda não existe no workspace: é um débito técnico pendente de implementação completa (RF-06 e RF-07 permanecem [Não Iniciado], estado do código em 16/12/2026).
- A troca de provedor de IA conversacional (de OpenAI/LangChain/Hugging Face, conforme o PDF, para Google Gemini via Spring AI) é uma divergência de escopo que deve ser validada com os stakeholders de produto, especialmente quanto a custo por token e política de dados do provedor.
- Introduz dependência de disponibilidade externa (API do Gemini) para uma funcionalidade crítica de experiência do usuário (chatbot), exigindo tratamento de fallback ("resposta padrão de suporte", já previsto como critério de aceite do RF-09).
