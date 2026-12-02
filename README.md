# TradeWise AI

Personal, local-only stock analysis and decision-support tool for NSE/BSE. It never places orders and makes no profit promises. Design docs live in [`docs/`](docs/); start with [`docs/PROJECT_OVERVIEW.md`](docs/PROJECT_OVERVIEW.md) and [`docs/IMPLEMENTATION_ROADMAP.md`](docs/IMPLEMENTATION_ROADMAP.md).

## Prerequisites

- Java 21 (`JAVA_HOME` pointing at a JDK 21)
- Docker Desktop
- Optional: [pre-commit](https://pre-commit.com) for the gitleaks secret scan (`pre-commit install`)

## First run

1. Create your local config (git-ignored) and set strong passwords:

   ```bash
   cp .env.example .env
   ```

2. Start PostgreSQL/TimescaleDB and Redis (bound to 127.0.0.1 only):

   ```bash
   docker compose -f deploy/compose.yaml --env-file .env up -d
   ```

3. To create your login, set `TRADEWISE_BOOTSTRAP_USERNAME` and `TRADEWISE_BOOTSTRAP_PASSWORD` (12+ characters) in `.env` for the first start only. Remove them once the app logs that the user was created.

4. Run the backend:

   ```bash
   cd backend && ./mvnw spring-boot:run
   ```

   Health check: <http://127.0.0.1:8080/actuator/health>

## Tests

```bash
cd backend
./mvnw test     # unit + architecture rules
./mvnw verify   # also integration tests against throwaway Testcontainers databases
```

## Backup and restore

```bash
deploy/scripts/backup.sh                                   # writes backups/<db>-<timestamp>.dump, keeps 14 days
deploy/scripts/restore.sh backups/<file>.dump              # restores into scratch DB tradewise_restore_check
deploy/scripts/restore.sh backups/<file>.dump my_check_db  # or a named scratch DB
```

`restore.sh` refuses to overwrite the live database. Check the restored copy first, then switch over to it yourself.
