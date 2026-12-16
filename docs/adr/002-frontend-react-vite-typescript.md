# ADR-002: Adoção de React + Vite + TypeScript no front-end

## Status
Aceito

## Contexto
O escopo original definia Next.js como framework de front-end, prevendo renderização híbrida/SSR e integração nativa de rotas de API, além de uso de Prismic CMS para o blog de educação financeira. O código atual em `financas-ia-frontend` utiliza React 19 puro, com Vite como bundler/dev server e TypeScript, roteamento via `react-router-dom` (v7) em modo client-side (`BrowserRouter`), e Tailwind CSS v4 para estilização.

Não há, até o momento, qualquer dependência de Next.js, nem qualquer integração com Prismic CMS no `package.json` ou no código-fonte inspecionado.

## Decisão
O front-end será desenvolvido como uma SPA (Single Page Application) em React 19 + TypeScript, utilizando Vite como ferramenta de build e dev server, React Router para navegação client-side, e Tailwind CSS para o design system. A estrutura de pastas segue organização por feature (`features/auth/{components,pages,types}`), com camada de serviços HTTP centralizada (`src/services/api.ts`, usando Axios) e hooks customizados por caso de uso (`src/hooks/useLogin.ts`, `useCadastro.ts`).

## Consequências
**Ganhos:**
- Tempo de inicialização e hot-reload mais rápidos com Vite, favorecendo produtividade em ambiente de desenvolvimento.
- Simplicidade arquitetural: sem necessidade de gerenciar renderização no servidor (SSR/SSG), o que reduz a complexidade operacional de deploy, já que o back-end Java já expõe toda a API necessária.
- Stack mais enxuta e alinhada ao perfil da equipe atual.

**Custos e limitações aceitas:**
- Perda de SEO nativo e de renderização no servidor que o Next.js ofereceria — relevante principalmente para o módulo de blog/educação financeira (RF-08), que se beneficiaria de indexação por mecanismos de busca. Caso SEO se torne um requisito de negócio, será necessário avaliar SSR (ex.: Vite SSR, ou migração futura para um meta-framework).
- A integração com Prismic CMS prevista no escopo original não possui, até o momento, nenhuma evidência de implementação (nem dependência, nem chamada de API) em nenhuma das duas camadas (front-end ou back-end) — ver RF-03 e RF-08 na tabela de gap analysis.
- Divergência frente à documentação de escopo original, exigindo este registro retroativo para rastreabilidade.
