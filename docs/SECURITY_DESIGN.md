# Security Design

## 1. Threat model

TradeWise AI runs on the owner's machine and holds broker API credentials that, if stolen, could expose account data and, on brokers that permit it, be misused for order placement outside this application. The application itself has no order capability, but the credentials it stores are still sensitive.

| Asset | Threat | Impact |
| --- | --- | --- |
| Broker API keys, client codes, PIN, TOTP secrets, access tokens | Theft via repo leak, logs, backups, malware | Account data exposure; possible misuse through broker APIs elsewhere |
| LLM and SMTP/Telegram credentials | Leak | Cost abuse, spam |
| Recommendation and paper history | Tampering | Misleading performance record |
| Local dashboard | Access by other devices on the LAN | Data exposure, config changes |
| Dependencies and container images | Supply-chain compromise | Code execution |

Out of scope: nation-state attackers, physical theft of an unlocked machine.

## 2. Principles

1. **No order capability.** The codebase contains no order placement code. ArchUnit rules fail the build if order-related SDK classes are referenced. Broker API keys are created with the narrowest permissions the broker allows (data-only keys where available, for example Angel One "Market Feeds" / "Historical Data" key categories rather than "Trading" keys).
2. **Local only.** All services bind to `127.0.0.1`. Docker Compose publishes ports only on the loopback interface.
3. **Secrets never in git.** `.env` and secret files are git-ignored; a pre-commit secret scanner (gitleaks) runs on commits.
4. **Least data.** No broker portfolio, holdings, or funds APIs are called.

## 3. Authentication and sessions

- Single local user created on first run via a CLI/bootstrap step (no default password).
- Password hashed with Argon2id (Spring Security `Argon2PasswordEncoder`) or bcrypt cost ≥ 12.
- Optional TOTP second factor for the dashboard.
- Session cookie: `HttpOnly`, `SameSite=Strict`, `Secure` when served over HTTPS (local TLS optional via mkcert).
- Session timeout 8 hours; idle timeout 1 hour.
- CSRF protection on for all state-changing requests (SPA reads the token from a cookie and sends it as a header).
- Login rate limiting: 5 failures per 15 minutes per username, then exponential backoff.
- WebSocket handshake requires the authenticated session.

## 4. Secret management

| Secret | Storage | Notes |
| --- | --- | --- |
| Database and Redis passwords | `.env` (git-ignored) consumed by Compose and the app | Random, generated at setup |
| Broker API key and client code | Environment variables or encrypted `ops.secret` row | |
| Broker PIN | Not stored by default; entered at login | |
| Broker TOTP secret | Not stored by default. Optional: encrypted in `ops.secret` to enable automated morning login | Trade-off documented below |
| Broker access/refresh tokens | Encrypted in `ops.secret`, expire daily | |
| LLM API key, SMTP password, Telegram bot token | Environment variables or encrypted `ops.secret` | |

Encryption: AES-256-GCM with a data-encryption key derived from a master key. The master key is stored in the macOS Keychain (or an environment variable on Linux) and never in the database or repository. Key ID is stored with each ciphertext to allow rotation.

**TOTP trade-off.** Storing the TOTP secret allows unattended login but means anyone with the database and master key can log in to the broker API. Default is manual TOTP entry each morning; the user can opt in to storing it and the UI shows a warning.

## 5. Logging and data protection

- A log masking filter redacts tokens, keys, PINs, and Authorization headers. Tests assert that adapter request logs contain no secrets.
- HTTP client wire logging is disabled by default.
- Backups (`pg_dump`) contain encrypted secrets only; backup directory is outside the repo and excluded from cloud sync folders by default.
- No personal data beyond the single user's username is stored.

## 6. Authorization of sensitive actions

Even with one user, these actions require re-entering the password (step-up) and are audit logged:

- Activating a strategy, risk policy, or cost schedule version.
- Acknowledging and resetting a drawdown pause.
- Storing or rotating broker credentials or the TOTP secret.
- Enabling AI explanations or changing the AI budget.
- Deleting data (exports and deletions are manual admin operations, not API endpoints in early phases).

## 7. Auditability and integrity

- `ops.audit_event` is append-only: the application database role has `INSERT` and `SELECT` only on it; a trigger rejects `UPDATE` and `DELETE`.
- Each audit row stores `hash = SHA-256(prev_hash || canonical row)`. A verification job recomputes the chain daily and alerts on mismatch.
- Recommendations, risk decisions, and backtest runs are insert-only; updates are rejected by triggers.
- Database roles: `tradewise_app` (DML on application tables, restricted on audit), `tradewise_migrate` (DDL, used by Flyway only), `tradewise_readonly` (Grafana and ad hoc analysis).

## 8. AI-specific controls

- AI feature off by default; enabled per environment.
- Prompts contain only the stored recommendation snapshot and public news text, never credentials or account data.
- Output passes the `GroundingValidator`; numbers not in the snapshot cause rejection.
- AI writer path can insert only into `rec.explanation`.
- Prompt-injection defence for news content: news text is placed in a delimited data section; the model is instructed to treat it as untrusted; outputs that contain instructions, links not in the source list, or price levels are rejected.
- Daily spend cap enforced before each call.

## 9. Network and container hardening

- Compose services on an internal network; only the app and Grafana ports are published, on `127.0.0.1`.
- Postgres and Redis require passwords; Redis `protected-mode yes`, no published port by default.
- Container images pinned by version (and digest when practical); non-root users where supported.
- Outbound egress limited in practice to provider, LLM, SMTP, and Telegram hosts (documented allowlist; enforced by a local firewall if the user chooses).
- Security headers on the SPA and API: CSP, `X-Content-Type-Options`, `Referrer-Policy`, `frame-ancestors 'none'`.

## 10. Dependency and build security

- OWASP Dependency-Check or `mvn versions` plus GitHub Dependabot-style review monthly.
- `npm audit` for the frontend.
- SBOM generation (CycloneDX) per build.
- Lockfiles committed.

## 11. Incident response (personal scale)

1. Suspected credential leak: revoke API keys in the broker console, rotate the master key, re-encrypt secrets, rotate database passwords.
2. Audit chain mismatch: stop scans, export audit table, restore last good backup, investigate.
3. Unexpected outbound traffic: stop the stack, inspect container logs and images.
