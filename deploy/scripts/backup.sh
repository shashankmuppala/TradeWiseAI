#!/usr/bin/env bash
# Dumps the TradeWise database (custom format) into ./backups and prunes dumps older than RETENTION_DAYS.
# Read-only against the database: pg_dump never modifies data.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ENV_FILE="${ROOT}/.env"
COMPOSE=(docker compose -f "${ROOT}/deploy/compose.yaml" --env-file "${ENV_FILE}")
BACKUP_DIR="${ROOT}/backups"
RETENTION_DAYS="${RETENTION_DAYS:-14}"

[[ -f "${ENV_FILE}" ]] || { echo "Missing ${ENV_FILE}; copy .env.example first." >&2; exit 1; }
set -a; source "${ENV_FILE}"; set +a

mkdir -p "${BACKUP_DIR}"
chmod 700 "${BACKUP_DIR}"
target="${BACKUP_DIR}/${TRADEWISE_DB_NAME}-$(date +%Y%m%d-%H%M%S).dump"

"${COMPOSE[@]}" exec -T db pg_dump -U "${TRADEWISE_DB_USER}" -d "${TRADEWISE_DB_NAME}" -Fc > "${target}.partial"
mv "${target}.partial" "${target}"
chmod 600 "${target}"
echo "Backup written: ${target} ($(du -h "${target}" | cut -f1))"

find "${BACKUP_DIR}" -name "${TRADEWISE_DB_NAME}-*.dump" -type f -mtime "+${RETENTION_DAYS}" -print -delete
