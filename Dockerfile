# syntax=docker/dockerfile:1
# Build exige BuildKit e os secrets github_actor e github_token (GitHub Packages, pluggy-java):
#   docker build --secret id=github_actor,env=GITHUB_ACTOR --secret id=github_token,env=GITHUB_TOKEN .
# Os valores nunca entram em ARG, ENV nem em camada.
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build

WORKDIR /app

COPY . .

RUN --mount=type=secret,id=github_actor \
    --mount=type=secret,id=github_token \
    set -eu; \
    for s in github_actor github_token; do \
      if [ ! -s "/run/secrets/$s" ]; then \
        echo "ERRO: secret '$s' ausente. Use: docker build --secret id=github_actor,env=GITHUB_ACTOR --secret id=github_token,env=GITHUB_TOKEN ." >&2; \
        exit 1; \
      fi; \
    done; \
    settings="$(mktemp)"; \
    trap 'rm -f "$settings"' EXIT; \
    printf '<settings><servers><server><id>github</id><username>%s</username><password>%s</password></server></servers></settings>' \
      "$(cat /run/secrets/github_actor)" "$(cat /run/secrets/github_token)" > "$settings"; \
    sh ./mvnw -B -s "$settings" clean package -DskipTests

# Jar extraido (app.jar + lib/): sobe mais rapido que o jar unico e e exigido pelo CDS.
RUN cp target/*.jar app.jar && java -Djarmode=tools -jar app.jar extract --destination extracted

FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

RUN addgroup -g 10001 -S app && adduser -u 10001 -S -G app app

COPY --from=build --chown=app:app /app/extracted/ ./
RUN chown app:app /app

USER 10001:10001

# O Render Free tem 0,1 CPU e cancela o deploy que nao abre a porta a tempo. O CDS guarda as classes ja processadas de uma
# subida feita aqui, sem banco nem Redis. As opcoes de GC e JIT precisam ser as mesmas do ENTRYPOINT.
RUN --mount=type=bind,source=docker/cds-train.properties,target=/tmp/cds-train.properties \
    SPRING_PROFILES_ACTIVE=prod java -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -Xmx512m \
      -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -jar app.jar \
      --spring.config.additional-location=file:/tmp/cds-train.properties \
    && test -s app.jsa

EXPOSE 8080

# Dimensionado para 512 MB (Render): a memoria fora do heap (classes, codigo compilado, threads) passa de 200 MB, entao o heap
# fica em 37,5% (192 MB). O CI sobe a imagem com esse limite. Em maquina maior, ajuste com JAVA_TOOL_OPTIONS=-Xmx...
# Repositorios JPA em modo lazy: criar todos na subida custa mais da metade do tempo com 0,1 CPU. A opcao fica so aqui para os
# testes continuarem validando todas as consultas ao subir o contexto.
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=37.5", "-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=64m", "-Xss512k", "-XX:MetaspaceSize=160m", "-XX:SharedArchiveFile=app.jsa", "-Dspring.data.jpa.repositories.bootstrap-mode=lazy", "-jar", "app.jar"]
