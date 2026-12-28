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

FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

RUN addgroup -g 10001 -S app && adduser -u 10001 -S -G app app

COPY --from=build --chown=app:app /app/target/*.jar app.jar

USER 10001:10001

EXPOSE 8080

# Dimensionado para 512 MB (Render): a memoria fora do heap (classes, codigo compilado, threads) passa de 200 MB, entao o heap
# fica em 37,5% (192 MB). O CI sobe a imagem com esse limite. Em maquina maior, ajuste com JAVA_TOOL_OPTIONS=-Xmx...
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=37.5", "-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=64m", "-Xss512k", "-jar", "app.jar"]
