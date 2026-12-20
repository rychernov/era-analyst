#!/usr/bin/env bash
# ERA Analyst 0.11.0: базы данных в общем PostgreSQL стенда (задача analyst-db-init, при каждом up).
#   - роль metabase и БД metabase - база приложения Metabase (MB_DB_*);
#   - роль analyst_reader - только чтение БД operaton (демо-источник «ERA Conductor (Operaton)»).
# Идемпотентно: существующие роли и БД не пересоздаются, пароли и права выставляются заново
# (смена секрета применяется следующим `./era-stack.sh up`). postgres/init.sql выполняется только на
# пустом томе, поэтому для обновления 0.10.0 -> 0.11.0 нужна отдельная задача.
# 0.13.0: ANALYST_DB_ROLES=external - роли metabase, analyst_reader и БД metabase создаёт
# infra/install.sh на era-infra-1 (пароли - те же секреты), задача подключается владельцем БД operaton
# (PGUSER=operaton) и только выдаёт analyst_reader права на чтение. Суперпользователь по сети не нужен.
set -euo pipefail
ROLES=${ANALYST_DB_ROLES:-local}
: "${PGHOST:?}" "${PGPASSWORD:?}"
[ "$ROLES" = external ] || : "${ANALYST_DB_PASSWORD:?}" "${ANALYST_READER_PASSWORD:?}"
export PGUSER=${PGUSER:-postgres}
APP_DB=${ANALYST_DB_NAME:-metabase}
APP_USER=${ANALYST_DB_USER:-metabase}
READER=${ANALYST_READER_USER:-analyst_reader}
SRC_DB=${ANALYST_SOURCE_DB:-operaton}
SRC_OWNER=${ANALYST_SOURCE_OWNER:-operaton}
log() { echo "[analyst-db-init] $*"; }

for i in $(seq 1 120); do pg_isready -q -d "$SRC_DB" && break; sleep 2; done

[ "$ROLES" = external ] || psql -v ON_ERROR_STOP=1 -q -d postgres \
  -v app_db="$APP_DB" -v app_user="$APP_USER" -v app_pw="$ANALYST_DB_PASSWORD" \
  -v reader="$READER" -v reader_pw="$ANALYST_READER_PASSWORD" -v src_db="$SRC_DB" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN', :'app_user')
 WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'app_user') \gexec
ALTER ROLE :"app_user" WITH LOGIN PASSWORD :'app_pw';
SELECT format('CREATE DATABASE %I OWNER %I ENCODING %L TEMPLATE template0', :'app_db', :'app_user', 'UTF8')
 WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'app_db') \gexec
ALTER DATABASE :"app_db" OWNER TO :"app_user";
REVOKE ALL ON DATABASE :"app_db" FROM PUBLIC;
GRANT ALL ON DATABASE :"app_db" TO :"app_user";

SELECT format('CREATE ROLE %I LOGIN', :'reader')
 WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'reader') \gexec
ALTER ROLE :"reader" WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT PASSWORD :'reader_pw';
ALTER ROLE :"reader" SET default_transaction_read_only = on;
ALTER ROLE :"reader" SET statement_timeout = '60s';
REVOKE ALL ON DATABASE :"app_db" FROM :"reader";
GRANT CONNECT ON DATABASE :"src_db" TO :"reader";
SQL

psql -v ON_ERROR_STOP=1 -q -d "$SRC_DB" -v reader="$READER" -v owner="$SRC_OWNER" <<'SQL'
REVOKE CREATE ON SCHEMA public FROM :"reader";
GRANT USAGE ON SCHEMA public TO :"reader";
GRANT SELECT ON ALL TABLES IN SCHEMA public TO :"reader";
GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO :"reader";
-- таблицы, которые Operaton создаст при следующих миграциях
ALTER DEFAULT PRIVILEGES FOR ROLE :"owner" IN SCHEMA public GRANT SELECT ON TABLES TO :"reader";
SQL

log "БД $APP_DB (владелец $APP_USER) и роль $READER (только чтение $SRC_DB) готовы"
