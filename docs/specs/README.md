# Specs

Planos de feature gerados pelo agente `pm` (`.claude/agents/pm.md`), um arquivo por feature: `docs/specs/<nome-da-feature>.md` (kebab-case).

Cada spec traz objetivo, contexto atual, escopo, regras de negócio, plano de tarefas com critérios de aceite (Dado / Quando / Então) e perguntas em aberto. O agente `dev` implementa a partir dela e o agente `qa` valida a entrega contra os critérios de aceite.

Fluxo completo: `/feature <descrição>` (`.claude/commands/feature.md`).

Status usados no topo de cada spec: `Aguardando aprovação` → `Aprovado` → `Implementado`.
