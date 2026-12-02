# TradeWise AI — Project Overview

Status: planning. No application code exists. Phase 1 starts only after explicit approval of [IMPLEMENTATION_ROADMAP.md](IMPLEMENTATION_ROADMAP.md).

## 1. Purpose

TradeWise AI is a personal decision-support tool for Indian equities listed on NSE and BSE. It analyses market data, applies deterministic strategy and risk rules, and produces explained recommendations for three trading styles:

1. Long-term investment (holding period: months to years).
2. Swing trading (holding period: days to a few weeks).
3. Intraday trading (positions closed the same session). **Deferred to Phase 13**: the first releases cover long-term and swing only, using daily candles. See [IMPLEMENTATION_ROADMAP.md](IMPLEMENTATION_ROADMAP.md).

For each candidate it reports one of two outcomes:

- An **opportunity** with entry price, stop-loss, target, risk/reward ratio, position size, score, reasons, and risks.
- **NO TRADE**, with the reasons conditions are unfavourable.

The user makes every trading decision and places every order manually through their own broker. The system records recommendations and tracks them against later prices in a paper portfolio.

## 2. Operating boundary

| Aspect | Decision |
| --- | --- |
| Users | One person, the owner. No public users, clients, or subscribers. |
| Deployment | Local machine with Docker Compose. No cloud infrastructure. |
| Order placement | Not implemented in any planned phase. No broker order endpoints are called. |
| Instruments | NSE/BSE cash equities and index context (NIFTY 50, NIFTY BANK). F&O strategies are out of scope. |
| Initial universe | Current NIFTY 50 constituents plus NIFTY 50 and NIFTY BANK indices. |
| Market data | Free broker APIs first (Angel One SmartAPI primary, Upstox secondary), behind a swappable port. |
| AI | Optional, off by default. Explains stored results only. |

Sharing results, charging anyone, or adding order placement changes the regulatory position. See [REGULATORY_CONSIDERATIONS.md](REGULATORY_CONSIDERATIONS.md).

## 3. Goals

- Reliable, quality-checked local store of historical and live OHLCV data.
- Technical indicators, candlestick patterns, and market-structure detection that use only data available at the decision time.
- Three independent, configurable, versioned strategy engines.
- A risk engine that enforces position sizing and loss limits independently of strategy text and AI output.
- A backtesting engine with Indian transaction costs, slippage, walk-forward validation, and bias controls.
- Full auditability: every recommendation keeps its inputs, timestamp, strategy version, risk-rule version, and reasoning.
- A React dashboard for market overview, opportunities, charts, risk, and historical recommendation performance.
- Optional grounded AI explanations and personal notifications.

## 4. Non-goals

- Automated or semi-automated order placement.
- Guaranteed profits or any claim of a proven trading edge.
- Multi-user accounts, subscriptions, or a public product.
- Derivatives strategy logic, options pricing, or margin modelling.
- Scraping NSE, BSE, Screener.in, or other websites.
- High-frequency or tick-level latency-sensitive analysis.

## 5. What is technically achievable versus what must be validated

This distinction is central to the project. Engineering acceptance criteria apply to the first column. The second column can only be answered by measurement over time.

| Technically achievable (engineering deliverable) | Must be validated experimentally (not promised) |
| --- | --- |
| Correct calculation of RSI, MACD, ATR, and other indicators against reference values | Whether any indicator combination predicts future returns |
| Detecting candlestick patterns per a documented definition | Whether those patterns are followed by profitable moves in Indian equities |
| Computing entry, stop, target, and size deterministically from rules | Whether the stop and target levels are well placed |
| Enforcing risk limits on every recommendation | Whether the limits are appropriate for the user's capital and temperament |
| Backtests with realistic costs and no look-ahead | Whether backtest results persist out of sample and in live paper tracking |
| Recording every recommendation and its later outcome | Whether the paper results are statistically meaningful |
| Grounded AI text that only cites stored facts | Whether news sentiment adds predictive value |

A strategy is considered "worth trusting further" only after it passes out-of-sample backtests and a paper-tracking period with predefined criteria (see [BACKTESTING_DESIGN.md](BACKTESTING_DESIGN.md)). Even then it remains a hypothesis.

## 6. High-level shape

```mermaid
flowchart LR
  Broker[Broker market data APIs] --> Ingest[Ingestion and quality checks]
  Ingest --> Store[(Postgres with TimescaleDB)]
  Store --> Analysis[Technical and pattern analysis]
  Analysis --> Strategy[Strategy engines]
  Strategy --> Risk[Risk engine]
  Risk --> Rec[Recommendation snapshot]
  Rec --> Dashboard[React dashboard]
  Rec --> Paper[Paper tracking]
  Rec --> Explain[Optional AI explanation]
  Store --> Backtest[Backtesting engine]
```

## 7. Document map

| Document | Covers |
| --- | --- |
| [REQUIREMENTS.md](REQUIREMENTS.md) | Functional and non-functional requirements |
| [SYSTEM_ARCHITECTURE.md](SYSTEM_ARCHITECTURE.md) | Components, packages, data flow, patterns |
| [TECHNOLOGY_SELECTION.md](TECHNOLOGY_SELECTION.md) | Technology evaluation and versions |
| [DATABASE_DESIGN.md](DATABASE_DESIGN.md) | Entities, relationships, storage |
| [API_DESIGN.md](API_DESIGN.md) | REST and WebSocket endpoints |
| [MARKET_DATA_INTEGRATION.md](MARKET_DATA_INTEGRATION.md) | Data providers, limits, quality |
| [STRATEGY_ENGINE_DESIGN.md](STRATEGY_ENGINE_DESIGN.md) | Strategies, scoring, NO TRADE |
| [RISK_MANAGEMENT_DESIGN.md](RISK_MANAGEMENT_DESIGN.md) | Sizing and loss limits |
| [BACKTESTING_DESIGN.md](BACKTESTING_DESIGN.md) | Simulation, costs, bias controls |
| [SECURITY_DESIGN.md](SECURITY_DESIGN.md) | Auth, secrets, audit |
| [IMPLEMENTATION_ROADMAP.md](IMPLEMENTATION_ROADMAP.md) | Phases and acceptance criteria |
| [TESTING_STRATEGY.md](TESTING_STRATEGY.md) | Test levels and what tests cannot prove |
| [COST_ESTIMATION.md](COST_ESTIMATION.md) | Running and optional costs |
| [REGULATORY_CONSIDERATIONS.md](REGULATORY_CONSIDERATIONS.md) | SEBI, exchange, and broker constraints |

## 8. Key risks (summary)

- Free broker data can have gaps, revisions, and limited history. Data quality gates are mandatory.
- Backtests on the current NIFTY 50 list carry survivorship bias until historical constituent data is available.
- Overfitting a small rule set to a small universe is the most likely failure mode.
- Fundamentals need a licensed source the user has not yet chosen; the long-term strategy is limited until then.
- Regulatory position depends on staying personal and not placing orders.

Each document expands on the risks that belong to its area.
