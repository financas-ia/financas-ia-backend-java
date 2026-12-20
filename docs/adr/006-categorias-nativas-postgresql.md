# ADR-006: Categorias nativas no PostgreSQL em substituição ao Prismic CMS

## Status
> Complementado pelo [ADR-013](013-modelo-unificado-de-transacoes-e-categorias.md): `Category` nativa e lançamento manual passaram a existir no modelo unificado de transações; a coluna texto `category` foi removida (migration V16).

Aceito

## Contexto
O escopo original (RF-03) previa que as categorias de gastos fossem cadastradas e geridas via Prismic CMS, incluindo ícone, nome, estratégia de cache controlado e tratamento de erro de API do CMS externo.

Em 16/12/2026, o back-end não possui entidade `Category`/`Categoria`: a categoria é apenas um campo de texto livre em `Transactions` (`category`, preenchido com o valor recebido da Pluggy ou "Others" quando ausente), e os orçamentos (`Budget`) não referenciam categoria. Também não há dependência de Prismic no back-end nem indício de decisão já tomada nessa direção (a ausência no front-end consta da ADR-002). Como o projeto já divergiu da proposta original tanto no back-end (ADR-001) quanto no front-end (ADR-002), optando por soluções mais simples e totalmente sob controle do time, cabe a mesma análise para a camada de categorias: introduzir uma dependência externa de CMS adiciona complexidade operacional (gestão de cache, tratamento de indisponibilidade da API do Prismic, acoplamento a um serviço terceirizado) para um domínio de dados que é, em essência, uma lista estruturada por usuário.

## Decisão
As categorias de gastos e receitas serão modeladas de forma nativa no banco PostgreSQL já utilizado pelo back-end Java, sem dependência do Prismic CMS, da seguinte forma:

1. **Categorias padrão do sistema:** um conjunto inicial de categorias (ex.: Alimentação, Transporte, Moradia, Salário, Lazer) é inserido via script de seed/migration (migration Flyway, ADR-010), disponível para todos os usuários, sem necessidade de cadastro manual.
2. **Categorias customizadas por usuário:** cada usuário pode criar, editar e inativar suas próprias categorias (nome e ícone), isoladas por `owner`/usuário, conforme já especificado nas Tasks Técnicas e Edge Cases da US-01 do Marco 1 (Núcleo de Transações e Categorias). A tabela de categorias terá Row Level Security por dono (ADR-010): `SELECT` permitido para linhas com `owner_id IS NULL` (categorias do sistema) ou `owner_id = app.current_user_id()`; `INSERT`/`UPDATE`/`DELETE` apenas para linhas do próprio usuário; categorias do sistema só são alteradas por migration.
3. O ícone é armazenado como uma referência textual (nome do ícone em uma biblioteca já utilizada pelo front-end, por exemplo um ícone de um pacote como Lucide/Heroicons), e não como upload de arquivo, evitando a necessidade de um serviço de mídia dedicado para este domínio.
4. A integração com Prismic CMS prevista no escopo original permanece restrita exclusivamente ao módulo de Educação Financeira/Blog (RF-08), caso essa decisão seja mantida para conteúdo editorial — tema fora do escopo deste ADR.

## Consequências
**Ganhos:**
- Elimina a dependência de disponibilidade e latência de uma API externa (Prismic) para uma funcionalidade central e de alta frequência de uso (categorização de lançamentos).
- Simplifica a stack de infraestrutura: categorias passam a ser uma tabela relacional comum, com as mesmas garantias transacionais e de isolamento por usuário já aplicadas a `Transactions` e `User`.
- Reduz custo e complexidade de cache: não há necessidade de estratégia de invalidação de cache de CMS para um dado que já vive no banco transacional da aplicação.

**Custos e limitações aceitas:**
- Diverge do escopo original do RF-03, que prestava para categorias geridas por um time de conteúdo fora do time de engenharia (sem deploy); com o modelo nativo, qualquer mudança nas categorias padrão do sistema exige alteração de dado via migration ou painel administrativo a ser construído.
- Não resolve, por si só, a decisão sobre o Prismic CMS para o módulo de Blog/Educação Financeira (RF-08), que continua pendente de um ADR específico antes do Marco 4 do roadmap.

---

## Revisão (16/12/2026)

Uma inspeção direta do pacote `com.example.financas.pluggy` no back-end, motivada pela descoberta de que a integração com Open Finance (Pluggy) já é o caminho primário de ingestão de transações (ver ADR-008), mostrou uma divergência concreta em relação ao que este ADR previa:

- A entidade `Transactions` (`com.example.financas.pluggy.domain.entity.Transactions`) armazena a categoria no campo `category`, do tipo `String` simples, preenchido com o valor devolvido pelo próprio provedor Pluggy no momento da sincronização.
- Não existe, e nunca chegou a ser implementada, nenhuma entidade `Category` gerenciada pelo PredictIA associada às transações. O modelo de "categorias padrão do sistema + categorias customizadas por usuário" descrito na Decisão deste ADR não foi construído para o fluxo real de transações, porque o fluxo real de transações não é um CRUD manual — é a sincronização via Pluggy.

Isso não significa que a decisão original estivesse errada no momento em que foi tomada: ela respondia corretamente ao escopo então conhecido (RF-03, cadastro manual de categorias). O que mudou foi a descoberta, só evidenciada ao inspecionar o código do módulo Pluggy, de que o fluxo de transações do produto já segue outro caminho, no qual a categorização é responsabilidade do provedor de Open Finance, não do usuário nem do PredictIA.

**Avaliação de aplicabilidade:**
- Para o fluxo de **transações sincronizadas via Pluggy**, este ADR está **superado parcialmente**: a modelagem de `Category` nativa aqui descrita não se aplica, pois a categoria já chega pronta (string) do provedor, e qualquer mudança nesse ponto exigiria uma camada de mapeamento/enriquecimento sobre a categoria do Pluggy, não uma tabela de categorias cadastrada pelo usuário.
- Para um cenário futuro de **categorização própria do PredictIA desacoplada da transação sincronizada** — por exemplo, agrupamento de categorias do Pluggy em macro categorias definidas pelo usuário para fins de orçamento/meta, ou uma eventual reintrodução de lançamento manual como fluxo secundário (ver tensão registrada no ADR-008) — o modelo aqui proposto (categorias padrão do sistema + customizadas por usuário, nativas no PostgreSQL) continua sendo uma decisão de arquitetura válida e reaproveitável, caso o time decida construir essa camada.

**Conclusão desta revisão:** o Status deste ADR permanece "Aceito" como registro histórico da decisão de não usar Prismic CMS para categorias (ponto que continua válido e não é contestado). Porém, para fins de rastreabilidade do escopo atual, este ADR deve ser lido em conjunto com o ADR-008: a modelagem de `Category` aqui descrita está **superada parcialmente** no que diz respeito ao fluxo de transações real do produto, e **ainda em aberto** quanto a um eventual uso futuro fora desse fluxo. Não há, até o momento, nenhuma entidade `Category` implementada no código.
