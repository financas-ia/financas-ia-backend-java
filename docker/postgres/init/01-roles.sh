#!/bin/bash
# Cria o papel de login da aplicacao (financas_app). Roda so em volume novo (docker-entrypoint-initdb.d).
# A senha vem do ambiente do container (DB_APP_PASS); nada e fixo no repositorio (ADR-010).
# O papel financas_system (NOLOGIN) e criado pela migration V2.
set -euo pipefail

: "${DB_APP_USER:?DB_APP_USER nao definida}"
: "${DB_APP_PASS:?DB_APP_PASS nao definida}"

if [ "${DB_APP_USER}" != "financas_app" ]; then
  echo "DB_APP_USER deve ser 'financas_app': as migrations referenciam esse papel pelo nome." >&2
  exit 1
fi

psql -v ON_ERROR_STOP=1 -v app_pass="${DB_APP_PASS}" \
  --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
CREATE ROLE financas_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS NOINHERIT PASSWORD :'app_pass';
SQL
