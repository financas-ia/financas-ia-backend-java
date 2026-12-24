# ADR-012: Profiles e configuração por ambiente

## Status
Aceito

## Contexto
Até a Fase 0 existia um único `application.properties`, com Swagger sempre público, nenhuma política de CORS, URL de ngrok como default do webhook da Pluggy e propriedades sem uso. Não havia como diferenciar desenvolvimento de produção sem editar arquivo.

## Decisão
1. **Base segura sem profile.** `application.properties` entrega o comportamento seguro: Swagger/OpenAPI desligados (`springdoc.*.enabled=false`), CORS vazio (`app.cors.allowed-origins`), `app.frontend-url` vazia, `show-sql=false` e `ddl-auto=validate`.
2. **`dev` é opt-in** (`SPRING_PROFILES_ACTIVE=dev`): liga Swagger, `show-sql`, CORS e `app.frontend-url` em `http://localhost:5173` (sobrescrevíveis por `CORS_ALLOWED_ORIGINS` e `FRONTEND_URL`).
3. **`prod`** repete Swagger desligado, `spring.flyway.baseline-on-migrate=false` e `server.error.include-*=never`.
4. **`test`** fica em `src/test/resources/application-test.properties` (H2, Flyway desligado) e não herda `dev`.
5. **Webhook da Pluggy opcional.** `PLUGGY_WEBHOOK_URL` vazia (sem default) não impede o boot: o connect token é gerado sem webhook e o sistema loga `WARN`. Preferido a derrubar a API por uma integração opcional.
6. **Seções reservadas** (`# --- web ---`, `# --- auth ---`, `# --- rls ---`) em `application.properties`: cada trilha edita só a sua.
7. **Variáveis de ambiente:** toda chave usada em `application*.properties` ou no compose consta em `.env.example`, vazia. Nomes legados (`acess_jwt_secret`, `DB_HOST` como nome do banco) não foram renomeados; segredos ausentes continuam derrubando o boot (placeholder sem default).

## Consequências
- Esquecer o profile é seguro: nada de documentação exposta ou CORS aberto.
- Em produção, `FRONTEND_URL` e `CORS_ALLOWED_ORIGINS` vazias significam sem link de verificação de e-mail e sem origens permitidas até serem preenchidas.
- Dívida: padronizar os nomes das variáveis JWT e validar tamanho mínimo dos segredos com `@ConfigurationProperties`.
