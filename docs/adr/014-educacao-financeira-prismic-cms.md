# ADR-014: Prismic CMS para o módulo de Educação Financeira (RF-08)

## Status
Aceito

## Contexto
O RF-08 (Educação Financeira / Blog) previa, no escopo original, conteúdo editorial (posts, cards, galeria) gerido via Prismic CMS, com paginação/infinite scroll, lazy loading e tempo de leitura automático. Esse item permaneceu sem decisão formal desde a auditoria de escopo de 16/12/2026 (ver `docs/auditoria-escopo.md`, RF-08), que recomendava um ADR dedicado antes de iniciar o módulo — por analogia ao que já havia sido decidido para categorias no ADR-006, onde o time optou por um modelo nativo no PostgreSQL em vez do Prismic CMS originalmente previsto.

Diferente das categorias (ADR-006), que são um dado transacional de alta frequência, acoplado a `Transactions` e ao fluxo central do produto, o conteúdo de Educação Financeira é:
- Editorial, não transacional — não participa de nenhuma regra de negócio financeira do usuário.
- Atualizado por um fluxo de publicação distinto do ciclo de deploy do time de engenharia (times de conteúdo/marketing tipicamente publicam posts sem precisar de uma release).
- Sem necessidade de isolamento por usuário (`owner_id`/RLS) — é o mesmo conteúdo para todos os usuários.

## Decisão
O módulo de Educação Financeira (RF-08) usará o **Prismic CMS**, conforme previsto no escopo original, para:
1. Cadastro e publicação de posts/cards (título, imagem de capa, corpo do conteúdo, tempo de leitura).
2. O front-end consome a API do Prismic diretamente (via SDK oficial `@prismicio/client`), com paginação/infinite scroll na listagem e lazy loading de imagens.
3. O back-end Java **não** replica nem faz proxy do conteúdo do Prismic — o front-end consome o Prismic diretamente, mantendo o back-end livre de qualquer acoplamento a esse CMS.
4. Tratamento de indisponibilidade da API do Prismic: estado de erro dedicado na tela, com opção de nova tentativa, sem derrubar o restante da aplicação (mesmo padrão de estado de erro já usado nas demais telas do front-end).

## Consequências
**Ganhos:**
- Desacopla a publicação de conteúdo editorial do ciclo de release do time de engenharia — alinhado com a necessidade real desse domínio (diferente de categorias, que é dado transacional).
- Reaproveita o escopo original sem necessidade de construir uma camada de CRUD de conteúdo e upload de imagens no back-end Java.
- Não introduz acoplamento no back-end: a dependência externa fica isolada no front-end.

**Custos e limitações aceitas:**
- Dependência de disponibilidade/latência de uma API externa para uma tela voltada ao usuário final — mitigada com estado de erro dedicado e cache do SDK do Prismic.
- Requer criação de um repositório/conta no Prismic e definição do modelo de conteúdo (Custom Types) antes da integração real poder ser conectada — até lá, o front-end usa um serviço mockado com a mesma assinatura que a integração real terá, para não bloquear o desenvolvimento da tela.
- Diferente do ADR-006, aqui não há tensão com nenhum outro fluxo já implementado (não há "dado que já chega pronto de outro provedor", como ocorre com a categoria vinda da Pluggy) — a decisão é isolada e não exige revisão futura motivada por descoberta de código, como ocorreu no ADR-006.

## Rastreamento
Issue de implementação: [financas-ia-frontend#61](https://github.com/financas-ia/financas-ia-frontend/issues/61) (Épico). Decisão fecha a issue [financas-ia-frontend#62](https://github.com/financas-ia/financas-ia-frontend/issues/62).
