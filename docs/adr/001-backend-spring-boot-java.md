# ADR-001: Adoção de Java/Spring Boot como back-end principal

## Status
Aceito

## Contexto
A proposta original de escopo previa a construção da API REST principal em Node.js, utilizando Express ou NestJS, com persistência via Prisma ORM sobre PostgreSQL. Ao longo do desenvolvimento, a equipe optou por migrar a stack do back-end principal para Java, usando Spring Boot (versão 4.0.7, Java 21), mantendo PostgreSQL como banco de dados, porém substituindo Prisma por Spring Data JPA/Hibernate.

Essa mudança foi motivada por:
- Maior familiaridade e produtividade da equipe de desenvolvimento com o ecossistema Spring.
- Necessidade de tipagem forte e de um modelo de segurança robusto nativo (Spring Security) para suportar autenticação JWT, filtros de pré-autenticação e autorização baseada em papéis (`@PreAuthorize`, `hasRole('ADMIN')`).
- Maturidade do ecossistema Spring para integração com serviços de e-mail (`spring-boot-starter-mail`), armazenamento de objetos (MinIO) e, futuramente, orquestração de chamadas a modelos de IA via Spring AI.

## Decisão
O back-end principal do sistema será desenvolvido em Java 21 com Spring Boot, estruturado em módulos de domínio (`auth`, `user`, `config`, `exceptions`, `mail`, `minio`, `pluggy`, `ia`), usando Spring Data JPA como camada de persistência sobre PostgreSQL, Spring Security + JWT (biblioteca `java-jwt` da Auth0) para autenticação/autorização, e Lombok para redução de boilerplate.

O contrato de API REST (JSON sobre HTTP) é preservado conforme o escopo original; apenas a tecnologia de implementação da API muda, não a interface consumida pelo front-end.

## Consequências
**Ganhos:**
- Tipagem estática forte em toda a camada de domínio e persistência, reduzindo classes de erro em tempo de execução.
- Segurança declarativa (Spring Security) para fluxos sensíveis como autenticação de dois fatores (2FA) e recuperação de senha, com endpoints em `AuthController`/`AuthService` (em 16/12/2026 o 2FA ainda não está operacional de ponta a ponta; ver ADR-004).
- Ecossistema maduro de testes (JUnit, Mockito, MockMvc), já em uso em testes unitários de serviços e controllers (`AuthServiceTest` e `UserServiceTest` com Mockito; `UserControllerTest` com MockMvc `standaloneSetup`). O H2 está declarado no `pom.xml` (escopo de teste) e é usado apenas em `FinancasApplicationTests` (carga de contexto). O H2 fica restrito a testes unitários e de slice; testes de integração de repositório e de RLS usam Testcontainers PostgreSQL (ADR-010).

**Custos e limitações aceitas:**
- Divergência frente à documentação de escopo original (que cita Node.js/Express/NestJS), exigindo este registro retroativo para rastreabilidade.
- Perda da padronização de linguagem única (TypeScript) entre front-end e back-end, aumentando a curva de contexto para desenvolvedores full-stack.
- Abandono do Prisma como ORM; em 16/12/2026 a geração de schema depende de `spring.jpa.hibernate.ddl-auto=create-drop` (`application.properties`), que recria o schema a cada inicialização e o descarta ao encerrar a aplicação. É adequado apenas para desenvolvimento e inviável para qualquer ambiente com dados persistentes — **Resolvido pela ADR-010:** Flyway com `ddl-auto=validate`; o `create-drop` permanece apenas no profile de teste com H2.
- A documentação de API prevista no escopo original está parcialmente atendida: o `pom.xml` inclui `springdoc-openapi-starter-webmvc-ui` (2.8.5), com Swagger UI em `/swagger-ui` e anotações `@Tag`/`@Operation`/`@ApiResponse` nos controllers de `auth`, `user`, conta e transações. Os controllers de orçamentos (`BudgetController`) e Pluggy (`PluggyController`) ainda não possuem anotações, e Scalar não é utilizado; a cobertura completa é um débito a ser endereçado.
