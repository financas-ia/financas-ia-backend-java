# ADR-006: Categorias nativas no PostgreSQL em substituição ao Prismic CMS

## Status
Aceito

## Contexto
O escopo original (RF-03) previa que as categorias de gastos fossem cadastradas e geridas via Prismic CMS, incluindo ícone, nome, estratégia de cache controlado e tratamento de erro de API do CMS externo.

Em 16/12/2026, o back-end não possui entidade `Category`/`Categoria`: a categoria é apenas um campo de texto livre em `Transactions` (`category`, preenchido com o valor recebido da Pluggy ou "Others" quando ausente), e os orçamentos (`Budget`) não referenciam categoria. Também não há dependência de Prismic no back-end nem indício de decisão já tomada nessa direção (a ausência no front-end consta da ADR-002). Como o projeto já divergiu da proposta original tanto no back-end (ADR-001) quanto no front-end (ADR-002), optando por soluções mais simples e totalmente sob controle do time, cabe a mesma análise para a camada de categorias: introduzir uma dependência externa de CMS adiciona complexidade operacional (gestão de cache, tratamento de indisponibilidade da API do Prismic, acoplamento a um serviço terceirizado) para um domínio de dados que é, em essência, uma lista estruturada por usuário.

## Decisão
As categorias de gastos e receitas serão modeladas de forma nativa no banco PostgreSQL já utilizado pelo back-end Java, sem dependência do Prismic CMS, da seguinte forma:

1. **Categorias padrão do sistema:** um conjunto inicial de categorias (ex.: Alimentação, Transporte, Moradia, Salário, Lazer) é inserido via script de seed/migration, disponível para todos os usuários, sem necessidade de cadastro manual.
2. **Categorias customizadas por usuário:** cada usuário pode criar, editar e inativar suas próprias categorias (nome e ícone), isoladas por `owner`/usuário, conforme já especificado nas Tasks Técnicas e Edge Cases da US-01 do Marco 1 (Núcleo de Transações e Categorias).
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
