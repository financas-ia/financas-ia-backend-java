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
O back-end principal do sistema será desenvolvido em Java 21 com Spring Boot, estruturado em módulos de domínio (`auth`, `user`, `config`, `exceptions`, `mail`, `minio`), usando Spring Data JPA como camada de persistência sobre PostgreSQL, Spring Security + JWT (biblioteca `java-jwt` da Auth0) para autenticação/autorização, e Lombok para redução de boilerplate.

O contrato de API REST (JSON sobre HTTP) é preservado conforme o escopo original; apenas a tecnologia de implementação da API muda, não a interface consumida pelo front-end.

## Consequências
**Ganhos:**
- Tipagem estática forte em toda a camada de domínio e persistência, reduzindo classes de erro em tempo de execução.
- Segurança declarativa e testada (Spring Security) para fluxos sensíveis como autenticação de dois fatores (2FA) e recuperação de senha, já implementados em `AuthController`/`AuthService`.
- Ecossistema maduro de testes (JUnit, Mockito, H2 para testes de integração), já em uso (`AuthServiceTest`, `UserServiceTest`, `UserControllerTest`).

**Custos e limitações aceitas:**
- Divergência frente à documentação de escopo original (que cita Node.js/Express/NestJS), exigindo este registro retroativo para rastreabilidade.
- Perda da padronização de linguagem única (TypeScript) entre front-end e back-end, aumentando a curva de contexto para desenvolvedores full-stack.
- Abandono do Prisma como ORM; a geração de schema e migrações agora depende de `spring.jpa.hibernate.ddl-auto=update`, que é adequado para desenvolvimento mas não recomendado para produção — recomenda-se avaliação futura de uma ferramenta de migração explícita (ex.: Flyway ou Liquibase) antes do primeiro deploy produtivo.
- Documentação de API (Swagger/Scalar) prevista no escopo original ainda não foi localizada no código (sem dependência `springdoc-openapi` no `pom.xml`); é um débito a ser endereçado.
