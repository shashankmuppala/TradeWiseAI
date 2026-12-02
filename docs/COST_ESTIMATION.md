# Cost Estimation

Prices were checked in November–December 2026 and change often. Amounts exclude GST unless stated. Development effort is estimated separately in §5.

## 1. Baseline (Phases 1–9): about ₹0 per month

| Item | Cost | Notes |
| --- | --- | --- |
| Java 21, Maven, Spring Boot, ta4j, React, TradingView Lightweight Charts | ₹0 | Open source |
| PostgreSQL 17 + TimescaleDB (self-hosted), Redis, Prometheus, Grafana | ₹0 | Docker on the local machine. TimescaleDB TSL features are free for self-hosted internal use |
| Docker Desktop | ₹0 for personal use | Licence terms apply to larger organisations; OrbStack/Colima are alternatives |
| Angel One SmartAPI (primary data) | ₹0 | Requires an Angel One demat/trading account |
| Upstox API (secondary data) | ₹0 standard plan | Requires an Upstox account |
| Email notifications | ₹0 | Personal SMTP account (for example Gmail app password) |
| Telegram notifications | ₹0 | Bot API |
| Electricity and machine | Existing | Machine left on during market hours for live data |

Storage: roughly 2–10 GB for NIFTY 50 with multi-year intraday history after compression; growth to NIFTY 500 might need 20–60 GB. Local disk only.

## 2. Optional costs (only if you choose them later)

| Item | Indicative cost | When it becomes worthwhile |
| --- | --- | --- |
| Zerodha Kite Connect | ₹500 per app per month (can be offset by developer credits if ≥ ₹500 monthly brokerage from Nov 2026) | If Angel One/Upstox data quality or session reliability is insufficient, or if you already trade on Zerodha |
| Dhan Data API | ₹499 + GST per month (Pro ₹999 + GST) | If you need 5 years of intraday history or deeper market depth |
| Upstox Plus | Paid tier (price to confirm) | More live connections, expired instruments data |
| Fundamentals: DalalOS Plus / Pro | ~₹199 / ~₹699 per month | Licensed point-in-time financials with source filing links |
| Fundamentals: Trendlyne MCP Pro / Max | ₹299 / ₹499 per month | MCP-only access; individual use; fits if you prefer an MCP workflow |
| Screener.in Premium | ₹4,999 per year | Manual research only; no API, terms prohibit automated use |
| LLM explanations (hosted) | Usage-based; with a daily cap of ~₹30–₹50 the ceiling is ~₹900–₹1,500 per month; typical usage far lower | Only after Phase 10 and only if explanations prove useful |
| LLM explanations (local, Ollama) | ₹0 marginal; needs ≥ 16 GB RAM, slower | Privacy or zero-cost preference |
| Backup to external disk | One-time hardware | Recommended |

## 3. Not planned

| Item | Cost | Reason |
| --- | --- | --- |
| NSE corporate data (leased line) | ₹10,60,000 per year | Institutional product |
| NSE EOD corporate announcements | ₹5,00,000 per year | Institutional product |
| Real-time exchange feed licences | Lakhs per year plus infrastructure | Needed only for redistribution or a commercial product |
| Cloud hosting, managed databases, Kafka | ₹2,000–₹15,000+ per month | Not required for a personal local tool |
| SMS / WhatsApp Business notifications | Per-message charges plus DLT/template overhead | Telegram and email are free |

## 4. Scenario totals

| Scenario | Monthly |
| --- | --- |
| Free-first (recommended start) | ₹0 |
| Free data + licensed fundamentals | ₹199–₹699 |
| Free data + fundamentals + capped hosted LLM | ₹500–₹2,000 |
| Paid broker data + fundamentals + LLM | ₹1,200–₹3,000 |

## 5. Development effort (single developer, indicative)

Effort assumes one experienced Java developer working part-time with AI assistance. Ranges are wide because data-quality work and strategy validation are hard to predict.

| Phase | Effort |
| --- | --- |
| 1. Foundation | 1–2 weeks |
| 2. Market data | 2–4 weeks |
| 3. Technical analysis and patterns | 2–4 weeks |
| 4. Risk engine | 1–2 weeks |
| 5. Strategies | 2–4 weeks |
| 6. Backtesting | 3–5 weeks |
| 7. Dashboard | 3–5 weeks |
| 8. Paper tracking | 1–2 weeks |
| 9. Notifications | 1 week |
| 10. AI explanations | 1–2 weeks |
| 11. Fundamentals | 2–3 weeks |
| 12. Paid adapters and universe expansion | 1–3 weeks |
| **Total engineering** | **~5–9 months part-time** |

Strategy validation runs in parallel and does not shorten: a meaningful paper-tracking period is 3–6 months after Phase 8.

## 6. Hidden costs and risks

- Time spent maintaining corporate actions, holiday calendars, and cost schedules (roughly an hour a month).
- Provider API changes forcing adapter updates.
- Daily manual broker login if TOTP automation is not enabled.
- Trading losses if recommendations are acted on with real money. These are not a software cost but are the largest financial risk of the project; paper tracking first is the mitigation.
