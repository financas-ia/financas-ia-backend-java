# ADR-009: Shell de navegação autenticado (sidebar + header)

## Status
Proposto

## Contexto
Uma revisão do arquivo Figma do PredictIA (16/12/2026) mostrou que todas as telas pós-login já desenhadas — Dashboard, Transações e Orçamento (abas "Minhas Contas" / "Economia") — compartilham o mesmo shell de layout:

- Um **sidebar fixo** (fundo escuro, `#181321`) com os itens de navegação: Dashboard, Transações, Orçamentos, Educação, Chatbot, Painel Admin.
- Um **header** com nome/e-mail do usuário autenticado e botão de logout.

Uma inspeção do front-end (`financas-ia-frontend/src`) confirmou que esse shell não existe em nenhum lugar do código atual: a única estrutura de layout presente é `components/layout/AuthLayout.tsx`, usada pelas telas públicas de autenticação (Login, Cadastro, Recuperação de Senha). Não há `AppLayout`, `Sidebar`, `Header` ou qualquer rota protegida em `routes/AppRoutes.tsx` além das rotas públicas — e nenhum ADR anterior (001 a 007) trata desse componente.

Isso configura um pré-requisito transversal: Dashboard (RF-05), Transações (RF-06) e Orçamentos (RF-07) não podem ser implementados de forma consistente no front-end sem que esse shell de navegação exista primeiro, sob risco de cada tela pós-login duplicar sua própria estrutura de layout e navegação, gerando retrabalho quando o sidebar/header precisar ser padronizado depois.

## Decisão
Propõe-se a criação de um componente de layout `AppLayout` (nome final a ser definido pelo time de front-end), reaproveitável por todas as rotas autenticadas, contendo:

1. **Sidebar** fixo com os itens Dashboard, Transações, Orçamentos, Educação, Chatbot e Painel Admin (este último visível apenas para usuários com role `ADMIN`, reaproveitando a informação já disponível no token JWT/`@AuthenticationPrincipal`).
2. **Header** exibindo nome/e-mail do usuário autenticado (dado já disponível via `AuthContext`/serviço de autenticação existente) e ação de logout.
3. Um mecanismo de rota protegida em `AppRoutes.tsx` (hoje inexistente) que envolva as rotas pós-login nesse layout e redirecione usuários não autenticados para `/login`.

Este ADR não define ainda a biblioteca ou padrão técnico de implementação (ex.: `React Router` layout routes com `<Outlet />`, ou um componente de alto nível envolvendo `children`) — essa escolha fica para a implementação, a ser detalhada nas tasks técnicas do marco correspondente.

## Consequências

**Ganhos:**
- Desbloqueia, de forma unificada, a implementação de Dashboard, Transações e Orçamentos, evitando que cada tela resolva navegação e proteção de rota de forma independente e inconsistente.
- Centraliza a lógica de exibição condicional do item "Painel Admin" (visível só para `ADMIN`) em um único ponto do código.
- Estabelece, desde já, o ponto de integração entre o front-end e o fluxo de logout/expiração de sessão já existente no back-end (ADR-004).

**Custos e limitações aceitas:**
- É um trabalho de front-end puro, sem valor de negócio visível isoladamente para o usuário final — precisa ser comunicado ao time/stakeholders como um investimento estrutural, não como uma entrega de funcionalidade.
- Enquanto não for implementado, nenhuma tela pós-login (Dashboard, Transações, Orçamento) deve ser considerada "pronta para entrega" mesmo que sua lógica de negócio funcione isoladamente, sob risco de entregar telas sem navegação coerente entre si.
- Depende de decisão de nomenclatura e papéis de usuário (quem vê "Painel Admin") já estar disponível no contrato de autenticação atual — a ser confirmado pelo time de front-end ao implementar.
