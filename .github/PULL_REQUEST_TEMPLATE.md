<!-- Abra o PR para `dev`. A `main` só recebe PR de `dev`, com autorização do responsável pelo projeto. -->

## Resumo

<!-- O que muda e por quê. Referencie a issue: Closes #N -->

## Mudanças

-

## Checklist

- [ ] Testes novos ou atualizados, com nomes `metodo_cenario_resultadoEsperado`
- [ ] `./mvnw test` passa localmente
- [ ] Migration nova numerada pela ordem de merge (nenhuma migration já mergeada foi alterada) e com RLS, policies e grants, se criou tabela
- [ ] Variáveis novas em `.env.example` (e em `application.properties`, compose e CI, se necessário)
- [ ] Swagger atualizado: `@Tag`, `@Operation` e `@ApiResponse` nas rotas novas ou alteradas
- [ ] Sem dados pessoais (e-mail, CPF, tokens) em logs
- [ ] Nenhum segredo ou `.env` commitado
- [ ] Commits em Conventional Commits, em inglês
