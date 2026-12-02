#!/usr/bin/env bash
# Restores a dump into a NEW database (default: tradewise_restore_check) so the live database is never touched.
# Usage: deploy/scripts/restore.sh backups/tradewise-YYYYMMDD-HHMMSS.dump [target_db]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ENV_FILE="${ROOT}/.env"
COMPOSE=(docker compose -f "${ROOT}/deploy/compose.yaml" --env-file "${ENV_FILE}")

dump="${1:?Usage: restore.sh <dump-file> [target_db]}"
target_db="${2:-tradewise_restore_check}"

[[ -f "${dump}" ]] || { echo "Dump not found: ${dump}" >&2; exit 1; }
[[ "${target_db}" =~ ^[a-z_][a-z0-9_]{0,62}$ ]] || { echo "Invalid database name: ${target_db}" >&2; exit 1; }
set -a; source "${ENV_FILE}"; set +a

if [[ "${target_db}" == "${TRADEWISE_DB_NAME}" ]]; then
    echo "Refusing to restore over the live database '${TRADEWISE_DB_NAME}'." >&2
    echo "Restore into a scratch database, verify it, then swap deliberately." >&2
    exit 1
fi

psql_admin=("${COMPOSE[@]}" exec -T db psql -v ON_ERROR_STOP=1 -U "${TRADEWISE_DB_USER}" -d postgres)
exists="$("${psql_admin[@]}" -tAc "SELECT 1 FROM pg_database WHERE datname = '${target_db}'")"
if [[ "${exists}" == "1" ]]; then
    echo "Database '${target_db}' already exists; drop it first or choose another name." >&2
    exit 1
fi

psql_target=("${COMPOSE[@]}" exec -T db psql -v ON_ERROR_STOP=1 -U "${TRADEWISE_DB_USER}" -d "${target_db}")

"${psql_admin[@]}" -c "CREATE DATABASE ${target_db}"
# TimescaleDB catalogs only restore consistently between pre_restore() and post_restore().
"${psql_target[@]}" -c "CREATE EXTENSION IF NOT EXISTS timescaledb" -c "SELECT timescaledb_pre_restore()"
"${COMPOSE[@]}" exec -T db pg_restore -U "${TRADEWISE_DB_USER}" -d "${target_db}" --no-owner < "${dump}" \
    || echo "pg_restore reported warnings (commonly 'extension already exists'); verify the result below." >&2
"${psql_target[@]}" -c "SELECT timescaledb_post_restore()"
"${psql_target[@]}" -tAc "SELECT 'tables restored: ' || count(*) FROM pg_tables WHERE schemaname IN ('ops','ref','md','fa','strat','rec','bt','paper')"
echo "Restored ${dump} into database '${target_db}'."
