# Auditoria de Escopo — Predictia (Sistema WEB para Gestão de Finanças Pessoais)

Data da auditoria: 15/12/2026
Data da revisão: 16/12/2026 (ver seção "Revisão de 16/12/2026 — Open Finance, Figma e shell de navegação" ao final de cada bloco afetado)
Data da reconciliação: 16/12/2026, à noite — ver nota abaixo.

Este documento consolida a análise comparativa entre o escopo original do projeto (documento `Sistema WEB para Gestão de Finanças Pessoais.pdf`) e o estado atual do código nos repositórios `financas-ia-backend-java` e `financas-ia-frontend`, as decisões arquiteturais já tomadas (registradas em ADR) e o roadmap proposto para os próximos marcos.

**Nota de reconciliação (16/12/2026, à noite):** este documento e os ADR-008/ADR-009 abaixo foram produzidos e mantidos apenas localmente, sem nunca terem sido commitados em nenhum dos dois repositórios — gap já identificado de forma independente pela issue `financas-ia-backend-java#80` ("ADR-006 referencia docs/auditoria-escopo.md, que não está no repositório"). Nesse intervalo, o backend recebeu um roadmap próprio e mais abrangente, estruturado em épicos de fase (`financas-ia-backend-java#28` a `#33`), incluindo uma **ADR-007 própria** ("Forecast e autocategorização no back-end Java", já commitada em `docs/adr/007-forecast-e-autocategorizacao-no-java.md`, tratando de um tema diferente do nosso ADR original de mesmo número). Por isso, nesta reconciliação:
- Nosso ADR-007 ("Open Finance/Pluggy como estratégia primária") foi renumerado para **ADR-008** (arquivo `008-open-finance-pluggy-ingestao-primaria.md`).
- Nosso ADR-008 ("Shell de navegação autenticado") foi renumerado para **ADR-009** (arquivo `009-shell-navegacao-autenticado.md`).
- A decisão oficial registrada em `financas-ia-backend-java#70` ("Unificar transações Pluggy e lançamentos manuais num único modelo com `Category`") resolve a favor da reintrodução do lançamento manual (unificado com a sincronização Pluggy via campo `source`) — ou seja, o CRUD manual que esta auditoria havia classificado como "não aplicável"/"obsoleto" nas issues antigas do Marco 1 está, na verdade, confirmado como direção futura do produto, só que com um modelo de dados diferente do originalmente planejado (entidade unificada, não duas tabelas separadas).
- O front-end já implementou um modal de "Novo Lançamento" (`financas-ia-frontend` PR #53) sobre um mock tipado, antecipando essa direção — quando `#70` for implementado no back-end, a camada de serviço do front-end precisa ser atualizada para consumir o endpoint real unificado, mantendo a mesma assinatura.

**Nota sobre a revisão de 16/12/2026:** uma exploração mais completa do arquivo Figma do projeto (que havia sido inspecionado até então apenas nas telas de autenticação) e uma leitura direta do pacote `com.example.financas.pluggy` no back-end revelaram que boa parte da leitura original deste documento subestimava o que já existe implementado (núcleo de transações via Open Finance) e não considerava telas já desenhadas (Dashboard, Transações, Orçamento) nem a ausência de um shell de navegação autenticado no front-end. As seções abaixo foram atualizadas para refletir essas descobertas, mantendo o histórico original e acrescentando o que mudou — não se trata de um documento reescrito do zero.

---

## 1. Gap Analysis — Requisitos Funcionais

| RF | Requisito (escopo original) | Status | Evidência / Justificativa |
|----|------------------------------|--------|----------------------------|
| RF-01 | Tela de Login e Cadastro (login Admin/Usuário, "esqueci minha senha", recuperação de senha via token por e-mail, responsivo) | **Parcial / Divergente** | Back-end implementa login (`AuthController.login`), recuperação de senha (`request-password-recovery`, `reset-password`) e ainda adiciona 2FA (`verify-2fa`) e refresh token (`refresh-token`), não previstos no escopo — ver ADR-004. Front-end possui `LoginPage`, `CadastroPage`, `ForgotPage` e rotas públicas em `AppRoutes.tsx`. Falta, porém, qualquer tela ou rota de dashboard pós-login (redirecionamento para "Dashboard do usuário" ou "Painel do Admin" citado no critério de aceite) — `AppRoutes.tsx` só contém `/login`, `/cadastro`, `/recuperar-senha`, com fallback para `/login`. Não há evidência de verificação de responsividade mobile (sem testes ou CSS dedicado identificado além do Tailwind padrão). As telas de Login, Cadastro e Recuperar Senha (1/2/3) já desenhadas no Figma batem com o que foi implementado, incluindo as variantes de estado dos componentes de input/botão (padrão `error` prop já usado em código). |
| RF-02 | Cadastro de Usuário (Nome, Idade, E-mail, Foto, Senha; validações de e-mail duplicado, senha mínima 8 caracteres, upload JPG/PNG) | **Parcial / Divergente** | Entidade `User.java` possui `name`, `email`, `password`, `dateOfBirth` (em vez de idade direta), `cpf` (campo extra, não previsto no PDF), `phoneNumber` (extra) e `photoUrl`. Upload de foto implementado via `PATCH /users/{id}/photo` (`UserController`, `SavePhotoService`) armazenado em MinIO (ver ADR-005), divergindo da simples "URL ou arquivo" do escopo. Não foi possível confirmar nos arquivos lidos se há validação de formato de imagem (JPG/PNG) ou de tamanho mínimo de senha no `CreateUserDTO` (não inspecionado em detalhe) — recomenda-se validação específica na próxima sprint. Front-end possui `CadastroForm.tsx` e `useCadastro.ts` consumindo `authService.cadastro`. |
| RF-03 | Cadastrar Categorias de Gastos via Prismic CMS (ícone, nome, cache controlado, tratamento de erro de API do CMS) | **Reclassificado — Não Aplicável ao fluxo real de transações / Em aberto para uso futuro** | Status original ("Não Iniciado") revisado em 16/12/2026. A decisão do ADR-006 (categorias nativas no PostgreSQL, com conjunto padrão + customizadas por usuário) assumia que o núcleo de transações seria um CRUD manual, no qual o usuário escolhe a categoria de cada lançamento. A inspeção do pacote `com.example.financas.pluggy` mostrou que o fluxo real de transações é via Open Finance (Pluggy — ver RF-06 e ADR-008), e que a entidade `Transactions` armazena a categoria como `String` livre vinda pronta do provedor no momento da sincronização. Não existe, e não foi implementada, nenhuma entidade `Category` no código. Por isso, o RF-03 deixa de ser lido como "ainda não iniciado dentro de um plano válido" e passa a ser **não aplicável ao fluxo de transações tal como ele foi construído** — a modelagem de categorias nativas do ADR-006 permanece como uma decisão correta apenas para um cenário futuro e ainda não decidido (ex.: macro categorias definidas pelo usuário para orçamento, independentes da categoria que vem da Pluggy). Ver revisão detalhada no próprio ADR-006 e a tensão registrada no ADR-008. |
| RF-04 | Página Inicial do Admin (estatísticas, moderação de usuários, responsivo, carregamento < 2s) | **Parcial** | Back-end possui suporte parcial à moderação de usuários: `UserController.findAllUsers` (paginado, restrito a `@PreAuthorize("hasRole('ADMIN')")`), `updateUser` e `deleteUser` genéricos — mas não há endpoint de bloqueio/ativação de usuário (ação de moderação explícita com "confirmação visual") nem endpoint de estatísticas agregadas (total de usuários, volume financeiro). Não existe nenhuma página/rota de painel administrativo no front-end (`AppRoutes.tsx` não possui rota `/admin` ou equivalente). O item "Painel Admin" já aparece desenhado no sidebar do Figma (ver observação sobre shell de navegação, ao final desta tabela), mas sem nenhuma tela de conteúdo do admin propriamente desenhada até o momento desta revisão. |
| RF-05 | Dashboard Principal do Usuário (resumo financeiro, gráfico de pizza por categoria, alerta de orçamento preditivo via IA) | **Não Iniciado no código** (design já pronto) | Nenhuma entidade de transação, saldo ou orçamento é consumida por nenhuma rota/página de dashboard no front-end além das rotas de autenticação listadas em `AppRoutes.tsx`. **Revisão de 16/12/2026:** a exploração completa do Figma mostrou que a tela de Dashboard já está 100% desenhada — 4 cards de resumo (Saldo Atual, Receitas, Despesas, Economia), lista "Últimas transações", gráfico de linha "Receita mensal", gráfico de barras "Orçamento Preditivo" (débito/crédito por dia da semana) e donut "Gastos por categoria". No back-end, parte dos dados que alimentariam esse dashboard já existe de forma independente: `TransactionalController.calculateAvgAndSUM` (soma/média por categoria) e a entidade `Budget`/`BudgetService` (previsão mensal, atualização diária de gasto via jobs agendados — ver RF-07). Ainda não há, porém, nenhum endpoint agregador único de dashboard nem nenhuma página de front-end consumindo esses dados. Este RF é um candidato natural para o marco seguinte ao shell de navegação, por já ter design pronto e parte dos dados de apoio disponíveis no back-end. |
| RF-06 | Página de Lançamentos/Transações (CRUD, filtros, busca, autocategorização via Python/ML) | **Divergente — Implementação real via Open Finance (Pluggy), sem CRUD manual nem ML própria** | Status original ("Não Iniciado") revisado em 16/12/2026 após leitura direta do código: existe uma implementação real e não trivial no pacote `com.example.financas.pluggy`. Entidades: `AccountEntity` (conta bancária sincronizada) e `Transactions` (transação sincronizada, com `category` como string vinda do provedor). Controllers com endpoints reais: `AccountController` (`GET /account/{id}`, `GET /account`), `TransactionalController` (`GET /transactional`, `GET /transactional/{id}`, `GET /transactional/calculate`) e `PluggyController` (`GET /pluggy/connect-token`, `POST /pluggy/save-item`, `POST /pluggy/webhook`). Services: `AccountService`, `PluggyService`, `WebhookService`, `TransactionsService`. Filtros via `Specification` (`TransactionSpec`) já cobrindo usuário, conta, categoria, descrição, id Pluggy, valor mínimo/máximo, intervalo de datas e tipo — paginados. **O que não existe:** nenhum endpoint de criação/edição/exclusão manual de transação (não há CRUD, só leitura/sincronização), e nenhuma autocategorização via microsserviço Python/ML própria — a categoria já vem pronta do provedor Pluggy. Ver formalização completa em ADR-008 e a tela de Transações já desenhada no Figma (tabela com colunas Descrição, ID da Transação, Tipo, Banco, Data, Custo, Comprovante com botão "Download", abas "Todas as transações / Renda / Despesa" em estilo sublinhado, busca e paginação numerada — sem nenhum botão "Novo Lançamento" ou CTA de criação manual, reforçando que o fluxo desenhado também não prevê lançamento manual). |
| RF-07 | Orçamentos e Metas (limite mensal por categoria, forecasting via Python, metas de economia com aporte) | **Divergente / Parcial — forecasting simples já existe no back-end; telas de front-end ainda não desenhadas em detalhe** | Status original ("Não Iniciado") revisado em 16/12/2026. No back-end, já existem a entidade `Budget` (orçamento mensal por usuário: `monthBudget`, `monthForecast`, `monthExpenses`, `monthYear`, `expectedReturns`) e a entidade `Forecast`, além de `BudgetController` (`POST /budget`, `GET /budget`, `GET /budget/{id}`) e `BudgetService`, que inclui dois jobs agendados (`@Scheduled`): criação mensal de orçamento por usuário com previsão calculada pela média dos últimos 3 meses de transações, e atualização diária do gasto do mês (`updateBudget`). Isto é, já existe um forecasting simples (baseado em média histórica, não em microsserviço Python/Statsmodels como o ADR-003 planejava) rodando no back-end hoje. No Figma, as abas "Minhas Contas" e "Economia" da tela de Orçamento estão desenhadas apenas como shell vazio (tabs sem conteúdo projetado dentro do card branco) — ainda não há layout definido para essas telas. Encontraram-se, soltos no arquivo Figma, dois cards de "conta bancária conectada" (visual de cartão: Saldo, Titular, Banco: Inter / Banco: Bradesco, número mascarado, ícone de chip), que indicam a direção pretendida para a aba "Minhas Contas": exibição das contas conectadas via Pluggy (`AccountEntity`), não um formulário de orçamento manual tradicional. A aba "Economia" permanece sem nenhuma pista de design até o momento. |
| RF-08 | Educação Financeira / Blog via Prismic CMS (galeria de cards, paginação/infinite scroll, lazy loading, tempo de leitura automático) | **Não Iniciado** | Mesma ausência de integração com Prismic já registrada no RF-03. Nenhuma página de blog no front-end. Não foi encontrada, na exploração mais completa do Figma realizada em 16/12/2026, nenhuma tela de Educação Financeira desenhada até o momento, apesar do item "Educação" já aparecer no sidebar das demais telas — permanece pendente de design e de decisão de ADR (ver Síntese do Gap Analysis). |
| RF-09 | Assistente Virtual Financeiro (Chatbot em tempo real, consulta de dados do usuário, dicas de educação financeira, resposta < 3s, isolamento de contexto por sessão) | **Não Iniciado / Divergente em planejamento** | Nenhum endpoint, controller ou componente de chat encontrado. Entretanto, há sinal concreto de direção arquitetural: dependência `spring-ai-starter-model-google-genai` já declarada no `pom.xml` do back-end, com chave de API (`GEMINI_KEY`) configurada em `application.properties`, mas sem nenhum `ChatClient`/`ChatModel` efetivamente consumido em código — é uma dependência presente, porém ociosa. Ver estratégia de integração formalizada em ADR-003. O item "Chatbot" já aparece no sidebar comum às telas pós-login desenhadas no Figma, sem tela de conversa própria desenhada até o momento desta revisão. |

### Observação transversal — Shell de navegação autenticado (ausente do código)

**Adicionada em 16/12/2026.** Todas as telas pós-login já desenhadas no Figma — Dashboard, Transações e Orçamento — compartilham o mesmo shell de layout: um sidebar fixo (fundo escuro `#181321`) com os itens Dashboard, Transações, Orçamentos, Educação, Chatbot e Painel Admin, e um header com nome/e-mail do usuário autenticado e botão de logout. Uma inspeção do front-end (`financas-ia-frontend/src`) confirmou que esse shell **não existe em nenhum lugar do código atual**: a única estrutura de layout presente é `components/layout/AuthLayout.tsx`, usada exclusivamente pelas telas públicas de auth, e `routes/AppRoutes.tsx` não possui nenhuma rota protegida.

Isso não é um gap amarrado a um único RF — é um pré-requisito transversal a RF-04 (Painel Admin), RF-05 (Dashboard), RF-06 (Transações) e RF-07 (Orçamentos): nenhuma dessas telas pode ser implementada de forma consistente sem esse shell existir antes. Foi formalizado no **ADR-009** (Proposto) e deve ser tratado como o primeiro marco a ser endereçado no front-end, por ser pequeno e desbloquear todo o restante (ver Roadmap revisado, seção 3).

### Síntese do Gap Analysis

**Texto original (15/12/2026), mantido como registro histórico:**
- Dos 9 RFs do escopo original, nenhum está [Concluído] em sua totalidade; 2 estão [Parcial] (RF-01, RF-02), 1 está [Parcial] com lacunas de painel administrativo (RF-04), e 5 estão [Não Iniciado] (RF-03, RF-05, RF-06, RF-07, RF-08, RF-09 — seis, na verdade, contando RF-09 como não iniciado em implementação apesar do sinal de planejamento).
- O módulo mais maduro é o de autenticação (Módulo 1), que inclusive foi além do escopo original (2FA, refresh token) — ver ADR-004.
- Toda a espinha dorsal de dados financeiros do produto (transações, orçamentos, metas, categorias) ainda não existe no modelo de dados do back-end. Este é o maior risco de entrega e deve nortear a priorização do próximo marco (ver Etapa 3).
- A integração com Prismic CMS para categorias (RF-03) foi decidida: optou-se por um modelo nativo no PostgreSQL (ver ADR-006), dado que o time já divergiu da proposta original em outras duas camadas. Permanece em aberto apenas a decisão equivalente para o módulo de Blog/Educação Financeira (RF-08), a ser formalizada em ADR dedicado antes do Marco 4.

**Atualização (16/12/2026):** a afirmação de que "toda a espinha dorsal de dados financeiros do produto ainda não existe no modelo de dados do back-end" estava incorreta — ela refletia uma inspeção que não havia chegado ao pacote `com.example.financas.pluggy`. Na realidade:
- O núcleo de transações (RF-06) já está implementado via Open Finance (Pluggy), com entidades, controllers, services e filtros reais — porém sem CRUD manual e sem ML própria de categorização (ver ADR-008).
- Um forecasting simples de orçamento (RF-07, baseado em média histórica) já roda no back-end via jobs agendados, embora sem nenhuma tela de front-end associada ainda desenhada em detalhe.
- O maior risco de entrega deixou de ser "ausência de dados financeiros no back-end" e passou a ser a ausência de um shell de navegação autenticado no front-end (ver observação acima) — sem ele, nenhuma das telas já desenhadas no Figma (Dashboard, Transações, Orçamento) pode ser entregue de forma coerente, mesmo com o back-end pronto para alimentá-las.
- A decisão de categorias nativas (ADR-006) não reflete mais a realidade do fluxo de transações real do produto — ver revisão no próprio ADR-006 e reclassificação do RF-03 acima.
- Permanece válida a recomendação de um ADR dedicado para a decisão sobre Prismic CMS no módulo de Blog/Educação Financeira (RF-08) antes do marco correspondente.

---

## 2. ADRs registrados

Todos os arquivos estão em `docs/adr/` (caminhos relativos a partir da raiz do workspace):

| ADR | Título | Status | Arquivo |
|-----|--------|--------|---------|
| ADR-001 | Adoção de Java/Spring Boot como back-end principal | Aceito | [docs/adr/001-backend-spring-boot-java.md](./adr/001-backend-spring-boot-java.md) |
| ADR-002 | Adoção de React + Vite + TypeScript no front-end | Aceito | [docs/adr/002-frontend-react-vite-typescript.md](./adr/002-frontend-react-vite-typescript.md) |
| ADR-003 | Estratégia de integração do microsserviço de Inteligência de Dados (Python/FastAPI) | Proposto | [docs/adr/003-integracao-microservico-ia-python.md](./adr/003-integracao-microservico-ia-python.md) |
| ADR-004 | Estratégia de autenticação via JWT com duplo fator (2FA) e tokens de pré-autenticação | Aceito | [docs/adr/004-estrategia-autenticacao-jwt-2fa.md](./adr/004-estrategia-autenticacao-jwt-2fa.md) |
| ADR-005 | Uso de MinIO para armazenamento de arquivos de usuário (foto de perfil) | Aceito | [docs/adr/005-armazenamento-objetos-minio.md](./adr/005-armazenamento-objetos-minio.md) |
| ADR-006 | Categorias nativas no PostgreSQL (padrão do sistema + customizadas por usuário) em substituição ao Prismic CMS | Aceito (revisado em 16/12/2026 — superado parcialmente para o fluxo real de transações, ver revisão no próprio arquivo) | [docs/adr/006-categorias-nativas-postgresql.md](./adr/006-categorias-nativas-postgresql.md) |
| ADR-008 | Adoção de Open Finance (Pluggy) como estratégia primária de ingestão de contas e transações | Aceito (retroativo) | [docs/adr/008-open-finance-pluggy-ingestao-primaria.md](./adr/008-open-finance-pluggy-ingestao-primaria.md) |
| ADR-009 | Shell de navegação autenticado (sidebar + header) | Proposto | [docs/adr/009-shell-navegacao-autenticado.md](./adr/009-shell-navegacao-autenticado.md) |

O ADR-003 foi revisado e teve seu status alterado para Aceito, eliminando a ambiguidade original: o chatbot (RF-09) é responsabilidade exclusiva do back-end Java (Spring AI + Gemini), e o microsserviço Python fica restrito a autocategorização (Scikit-Learn) e forecasting (Statsmodels), sem nenhuma sobreposição entre os dois. **Nota de 16/12/2026:** a parte de autocategorização deste ADR perde parte de sua justificativa original à luz do ADR-008 (a categoria já vem pronta do provedor Pluggy); a parte de forecasting via Statsmodels também precisa ser lida em conjunto com o forecasting simples (baseado em média histórica) já implementado em `BudgetService` — não se recomenda alterar o ADR-003 nesta revisão, apenas sinalizar a sobreposição para avaliação do time.

A integração com Prismic CMS para categorias (RF-03) foi descartada pelo ADR-006 em favor de um modelo nativo — decisão que, como detalhado na revisão do próprio ADR-006, continua válida como registro histórico, mas está superada parcialmente quanto ao fluxo real de transações (ver RF-03 acima e ADR-008). Permanece em aberto apenas a decisão sobre o módulo de Educação Financeira/Blog (RF-08) — recomenda-se um ADR dedicado antes do marco correspondente, decidindo entre manter Prismic ou adotar o mesmo caminho nativo.

---

## 3. Roadmap de Sprints

### Critério de priorização (original, 15/12/2026)
O maior risco do produto hoje é a ausência total do núcleo financeiro (transações, saldo, categorias, orçamentos). Sem isso, nenhum outro módulo de IA (autocategorização, forecasting, chatbot) tem dados para operar, e o produto não entrega o valor central prometido ao usuário final ("Mobills/Organizze/Olivia"). Autenticação (Módulo 1) já está em estágio avançado e não deve consumir mais capacidade de sprint além de ajustes pontuais (validações de RF-02 e tela de dashboard pós-login).

### Critério de priorização revisado (16/12/2026)
A premissa acima mudou: o núcleo financeiro **já existe** no back-end via Open Finance (Pluggy), incluindo um forecasting simples de orçamento. O risco real de entrega deslocou-se para o front-end: não existe shell de navegação autenticado, e as telas de Dashboard/Transações/Orçamento (com exceção do design, já pronto para Dashboard e parcial para Orçamento) ainda não foram construídas. A prioridade passa a ser **conectar o front-end ao que já existe no back-end**, começando pelo pré-requisito estrutural (shell de navegação).

Ordem recomendada dos próximos marcos (revisada):
1. **Marco A — Shell de Navegação Autenticado** (novo, pequeno, pré-requisito imediato): implementar o `AppLayout` com sidebar e header descrito no ADR-009 e a proteção de rotas em `AppRoutes.tsx`. Sem dependência de back-end novo — desbloqueia todos os marcos seguintes.
2. **Marco B — Contas Conectadas e Transações Sincronizadas**: conectar o front-end ao que já existe no back-end via Pluggy — fluxo de conexão de conta (Connect Token → widget Pluggy → `save-item`), tela "Minhas Contas" (cards de conta conectada, conforme elementos soltos encontrados no Figma) e tela de Transações (tabela com abas Todas/Renda/Despesa, busca e paginação, consumindo `GET /transactional` e seus filtros já implementados).
3. **Marco C — Dashboard do Usuário** (pode rodar em paralelo ao Marco B, se houver capacidade): o design já está 100% pronto no Figma e parte dos dados de apoio (soma/média por categoria, `Budget`) já existe no back-end; falta endpoint agregador e a página de front-end.
4. **Marco D — Orçamentos e Metas (aba "Economia") + Painel Admin**: completar a aba "Economia" (ainda sem design definido — recomenda-se protótipo no Figma antes de iniciar) e as estatísticas/moderação do Painel Admin (RF-04).
5. **Marco E — Educação Financeira (Blog)**: RF-08, com decisão prévia de ADR sobre manter Prismic CMS ou modelo nativo (ainda sem nenhuma tela desenhada no Figma).
6. **Marco F — Assistente Virtual (Chatbot)**: RF-09, consumindo Spring AI/Gemini já configurado no back-end, com contexto real de transações/orçamentos (agora disponível via Pluggy/`Budget`, antecipando a dependência de dados reais que antes só existiria após um Marco 1 manual).

**Recomendação explícita sobre as issues já abertas do Marco 1 atual** (sem executar nenhuma ação sobre elas nesta revisão): as issues `financas-ia-backend-java` #13 a #27 e `financas-ia-frontend` #16 a #24, abertas a partir do Marco Prioritário "Núcleo de Transações e Categorias" descrito originalmente abaixo, precisam ser revisadas pelo time à luz das descobertas desta revisão:
- Itens que assumem CRUD manual de categoria e de lançamento (ex.: criação de `Category`/`Transaction` próprias, formulário "Novo Lançamento") tendem a ficar obsoletos ou precisam ser redesenhados como fluxo secundário, já que o fluxo primário real é a sincronização via Pluggy (ver ADR-008) e a tela de Transações do Figma não tem nenhum CTA de criação manual.
- Itens de infraestrutura reaproveitáveis independentemente do fluxo de dados (paginação, isolamento de dados por usuário, padrão de testes com H2, proteção de rota 403) continuam válidos e podem ser reaproveitados nos Marcos B e D acima.
- Esta decisão (fechar, redesenhar ou manter cada issue) não foi tomada nesta auditoria — fica registrada como pendência explícita para o time antes de continuar a trabalhar nessas issues.

---

### Marco Prioritário (texto original, 15/12/2026, mantido como registro histórico — ver recomendação de revisão acima): Núcleo de Transações e Categorias

#### Épico
**[ÉPICO] Núcleo de Lançamentos Financeiros e Categorização**

**Objetivo de Negócio:** Permitir que o usuário registre, visualize e filtre suas receitas e despesas categorizadas, estabelecendo a base de dados real sobre a qual dependem o Dashboard, os Orçamentos/Metas, o Forecasting e o Chatbot. Sem este núcleo, nenhum insight de IA é viável.

**Fora de Escopo (Non-Goals) deste marco:**
- Autocategorização via Machine Learning (fica para o marco de Forecasting/IA, quando o microsserviço Python estiver disponível — a transação poderá ser salva com categoria escolhida manualmente neste marco).
- Lançamentos recorrentes (diferencial opcional do PDF, não crítico ao MVP).
- Exportação de dados em CSV/PDF (diferencial opcional).
- Integração com Prismic CMS para categorias: descartada (ver ADR-006); as categorias são nativas no PostgreSQL, com conjunto padrão via seed/migration e categorias customizadas por usuário.

---

#### User Stories

**US-01: Como usuário comum, quero cadastrar categorias de gastos, para organizar meus lançamentos por tipo de despesa/receita.**

Critérios de Aceite:
- Dado que estou autenticado como usuário comum
  Quando crio uma categoria informando nome e ícone
  Então a categoria é salva e passa a estar disponível para seleção em novos lançamentos
- Dado que já existe uma categoria com o mesmo nome para o meu usuário
  Quando tento criar outra categoria com nome duplicado
  Então o sistema rejeita a criação com mensagem de erro clara

Edge Cases & Regras de Negócio:
- Nome da categoria é obrigatório; ícone pode ter um valor padrão caso não informado.
- Categorias não podem ser excluídas se houver transações vinculadas a elas (exigir arquivamento/inativação em vez de exclusão física).

**US-02: Como usuário comum, quero registrar um novo lançamento (receita ou despesa), para manter meu histórico financeiro atualizado.**

Critérios de Aceite:
- Dado que estou na página de lançamentos
  Quando preencho descrição, valor, data, tipo e categoria e confirmo
  Então o lançamento é salvo e aparece imediatamente na listagem
- Dado que informo uma data de competência entre hoje e o último dia do mês corrente
  Quando confirmo o lançamento
  Então o sistema aceita e salva normalmente, permitindo registrar lançamentos programados para o restante do mês
- Dado que informo um valor negativo ou uma data de competência posterior ao último dia do mês corrente
  Quando tento salvar o lançamento
  Então o sistema impede o salvamento e exibe mensagem de validação

Edge Cases & Regras de Negócio:
- Valor deve ser positivo; o sinal (entrada/saída) é determinado pelo campo "tipo", não pelo valor.
- Data de competência é permitida até o último dia do mês corrente (inclusive datas futuras dentro do mês atual); datas de competência além do mês corrente são rejeitadas.
- Lançamento sempre pertence a um único usuário (isolamento de dados obrigatório em todas as queries).

**US-03: Como usuário comum, quero consultar e filtrar meu histórico de lançamentos, para entender meus gastos por período, categoria ou tipo.**

Critérios de Aceite:
- Dado que possuo lançamentos cadastrados
  Quando aplico um filtro por categoria, tipo ou intervalo de datas
  Então a listagem exibe apenas os lançamentos que atendem aos critérios
- Dado que busco por um termo no campo de descrição
  Quando o termo corresponde a parte do texto de um lançamento
  Então esse lançamento aparece nos resultados

Edge Cases & Regras de Negócio:
- Lista vazia (sem lançamentos ou sem resultados de filtro) deve exibir estado vazio explícito, não uma tela em branco.
- Paginação obrigatória para evitar carregar todo o histórico de uma vez (reaproveitar padrão `Pageable` já usado em `UserController.findAllUsers`).

**US-04: Como usuário comum, quero editar ou excluir um lançamento, para corrigir erros de digitação ou duplicidade.**

Critérios de Aceite:
- Dado que sou o dono de um lançamento
  Quando edito seus dados e salvo
  Então os novos valores são persistidos e refletidos na listagem
- Dado que tento editar ou excluir um lançamento de outro usuário
  Quando a requisição é processada
  Então o sistema retorna erro de autorização (403), sem expor dados do outro usuário

Edge Cases & Regras de Negócio:
- Toda operação de escrita deve validar que o lançamento pertence ao usuário autenticado (reaproveitar padrão de `@AuthenticationPrincipal` já usado em `AuthController`).

---

#### Tasks Técnicas (texto original — ver recomendação de revisão no início da seção 3)

**`financas-ia-backend-java`:**
- `[Backend] Criar entidade Category (id, nome, ícone, owner/usuário, timestamps de auditoria)`
- `[Backend] Criar entidade Transaction (id, descrição, valor, data de competência, tipo ENUM RECEITA/DESPESA, categoria, usuário, timestamps)`
- `[Backend] Criar CategoryRepository, CategoryService e CategoryController com endpoints CRUD (POST/GET/PATCH/DELETE /categories)`
- `[Backend] Criar TransactionRepository, TransactionService e TransactionController com endpoints CRUD (POST/GET/PATCH/DELETE /transactions)`
- `[Backend] Implementar filtros de listagem de transações (categoria, tipo, intervalo de datas, busca por descrição) via Specification/Query Methods paginados`
- `[Backend] Adicionar validações de Bean Validation (valor positivo, data de competência até o último dia do mês corrente) nos DTOs de criação/edição de transação`
- `[Backend] Garantir isolamento por usuário em todas as queries de Transaction/Category (verificação de ownership antes de update/delete)`
- `[Backend] Escrever testes unitários e de integração para TransactionService e CategoryService (seguir padrão de AuthServiceTest/UserServiceTest com H2)`

**`financas-ia-frontend`:**
- `[Frontend] Criar rota e página de listagem de lançamentos (/transacoes) com tabela responsiva`
- `[Frontend] Criar componente de formulário "Novo Lançamento" (descrição, valor, data, tipo, categoria)`
- `[Frontend] Criar componente de filtros (chips) por categoria, tipo e intervalo de datas, com atalhos "Mês Atual" e "Últimos 7 dias"`
- `[Frontend] Criar serviço transaction.service.ts consumindo os endpoints /transactions (seguir padrão de auth.service.ts)`
- `[Frontend] Criar serviço category.service.ts consumindo os endpoints /categories`
- `[Frontend] Criar hook useTransactions para orquestrar listagem, criação, edição e exclusão com estado de loading/erro`
- `[Frontend] Adicionar proteção de rota autenticada em AppRoutes.tsx (hoje só existem rotas públicas de auth) para /transacoes e demais páginas futuras`

**`[Design]`:**
- `[Design] Prototipar no Figma a tela de lançamentos (header com busca/filtros, tabela com badges de cor para entrada/saída), conforme especificação de layout do PDF`
- `[Design] Prototipar modal/formulário de novo lançamento e de cadastro de categoria`

**`[QA]`:**
- `[QA] Escrever casos de teste end-to-end para criação, filtro e exclusão de lançamento, cobrindo os edge cases de valor negativo e data futura`
- `[QA] Validar isolamento de dados entre usuários distintos (teste de segurança de autorização 403)`

---

### Visão geral dos marcos seguintes (texto original, 15/12/2026 — substituída em prioridade pela ordem revisada no início da seção 3, mantida aqui como registro histórico do racional anterior)

| Marco | Escopo principal | Dependências |
|-------|------------------|--------------|
| 2 — Dashboard & Painel Admin | RF-04 (estatísticas, moderação) e RF-05 (resumo financeiro, gráfico de pizza, alerta preditivo — este último inicialmente com regra simples, sem IA) | Depende do Marco 1 (dados de transação/categoria) |
| 3 — Orçamentos, Metas e Forecasting | RF-07 completo + criação do microsserviço Python (FastAPI) para forecasting (Statsmodels) e autocategorização (Scikit-Learn), retomando RF-06 | Depende do Marco 1; inaugura o repositório/serviço Python (ver ADR-003) |
| 4 — Educação Financeira (Blog) | RF-03 e RF-08, com decisão prévia de ADR sobre manter Prismic CMS ou modelo nativo | Independente dos demais; pode ser paralelizado por um dev front-end dedicado |
| 5 — Assistente Virtual (Chatbot) | RF-09, consumindo Spring AI/Gemini já configurado no back-end, com contexto real de transações/metas | Depende dos Marcos 1 e 3 (dados reais para consulta) |

---

## Observações finais

**Texto original (15/12/2026):**
- Débitos técnicos identificados fora do escopo direto dos RFs, mas relevantes para a saúde do produto: ausência de documentação de API (Swagger/OpenAPI) no back-end, ausência de rotas autenticadas no front-end além das públicas de auth, e uso de `ddl-auto=update` no Hibernate (adequado para desenvolvimento, não recomendado para produção).
- Antes de iniciar o Marco 4 (Educação Financeira), recomenda-se abrir um ADR dedicado decidindo definitivamente entre Prismic CMS (conforme PDF original) ou um modelo de conteúdo nativo, dado que o projeto já divergiu da proposta original em back-end e front-end.
- Este relatório e os ADRs anexos devem ser revisados pelo time antes da criação de issues no GitHub, conforme definido no processo de trabalho.

**Atualização (16/12/2026):**
- O débito técnico "ausência de rotas autenticadas no front-end" deixou de ser um item solto e foi formalizado como pré-requisito estrutural no ADR-009 (Marco A do roadmap revisado).
- A recomendação de documentar via ADR a decisão sobre Prismic CMS no módulo de Educação Financeira (RF-08) continua de pé e sem nenhum avanço adicional identificado nesta revisão.
- Novo débito técnico identificado: o forecasting de orçamento hoje implementado em `BudgetService` (jobs agendados, média histórica simples) não usa o microsserviço Python/Statsmodels previsto no ADR-003 — é uma heurística direta em Java. Isso não invalida o ADR-003, mas deve ser considerado ao decidir o escopo real do futuro microsserviço Python (evitar reconstruir algo que já funciona de forma simples em produção, sem necessidade comprovada).
- Este relatório e os ADRs anexos (incluindo os novos ADR-008 e ADR-009, e a revisão do ADR-006) devem ser revisados pelo time antes de qualquer alteração nas issues já abertas no GitHub referentes ao Marco 1 atual, conforme recomendação explícita registrada no início da seção 3.
