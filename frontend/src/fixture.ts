import type { BacktestRun, Client, Opportunity, Recommendation, Stock } from "./api";

const swing: Opportunity = { id: "rec-swing", symbol: "RELIANCE", style: "SWING", score: 60, decision: "BUY" };
const longTerm: Opportunity = { id: "rec-lt", symbol: "TCS", style: "LONG_TERM", score: 58, decision: "BUY" };

const detail = (row: Opportunity): Recommendation => ({
  ...row,
  entry: row.symbol === "RELIANCE" ? "1250.00" : "4100.00",
  stop: row.symbol === "RELIANCE" ? "1200.00" : "3900.00",
  target: row.symbol === "RELIANCE" ? "1400.00" : "4500.00",
  quantity: row.symbol === "RELIANCE" ? 62 : 20,
  reasons: ["TECHNICAL_ONLY_NO_FUNDAMENTALS"],
  risks: ["Score cannot override a failed risk check"],
  checks: [row.symbol === "RELIANCE" ? "RISK_POSITION_CAP passed at 62" : "RISK_POSITION_CAP passed at 20"],
  versions: ["strategy dev", "risk policy defaults", "illustrative-2026-12-02"],
  scoreBreakdown: "Technical 70, capped at 60 because fundamentals are not loaded"
});

const candles = Array.from({ length: 30 }, (_, day) => {
  const close = 100 + (day % 5);
  return { time: `2024-02-${String(day + 1).padStart(2, "0")}`, open: close - 1, high: close + 1, low: close - 2, close };
});

export function fixtureClient(mode: string, delayMs: number): Client {
  const listeners = new Set<(line: string) => void>();
  const tell = (line: string) => listeners.forEach((listener) => listener(line));
  const wait = async <T>(value: T): Promise<T> => {
    if (delayMs > 0) {
      await new Promise((resolve) => setTimeout(resolve, delayMs));
    }
    return value;
  };
  const rows = mode === "empty" ? [] : [swing, longTerm];
  const backtests: BacktestRun[] = [
    {
      id: "bt-1",
      style: "SWING",
      status: "DONE",
      summary: "SURVIVORSHIP_BIAS. Costs unverified. NOT_VALIDATED. Sample series, not a profit claim."
    }
  ];
  return {
    async login(username, password) {
      if (!username || !password) {
        throw new Error("Enter a username and password");
      }
      await wait(undefined);
    },
    async logout() {
      await wait(undefined);
    },
    market() {
      if (mode === "error") {
        return wait({
          indexes: [
            { symbol: "NIFTY 50", last: "—", changePct: "—" },
            { symbol: "NIFTY BANK", last: "—", changePct: "—" }
          ],
          headline: "Provider unavailable. Data is stale."
        });
      }
      return wait({
        indexes: [
          { symbol: "NIFTY 50", last: "24150", changePct: "+0.40%" },
          { symbol: "NIFTY BANK", last: "52340", changePct: "-0.20%" }
        ],
        headline: mode === "empty" ? "Market-wide NO TRADE. No opportunity passed the filters." : "Sample snapshot. Not a live quote."
      });
    },
    opportunities(style) {
      return wait(style ? rows.filter((row) => row.style === style) : rows);
    },
    recommendations() {
      return wait(rows);
    },
    async recommendation(id) {
      const row = rows.find((item) => item.id === id);
      if (!row) {
        throw new Error("Unknown recommendation");
      }
      return wait(detail(row));
    },
    async stock(id): Promise<Stock> {
      const symbol = id === "rec-lt" ? "TCS" : "RELIANCE";
      return wait({
        id,
        symbol,
        candles,
        indicators: ["SMA 20 on the sample series"],
        patterns: ["No confirmed pattern on the last bar"],
        levels: ["Prior swing high on the sample series"],
        fundamentals: "UNAVAILABLE"
      });
    },
    backtests() {
      return wait(backtests);
    },
    async runBacktest(style) {
      tell("Job feed: backtest accepted");
      const run = { id: "bt-new", style, status: "DONE", summary: backtests[0].summary };
      backtests.unshift(run);
      await wait(undefined);
      tell("Job feed: backtest DONE");
      return run;
    },
    quality() {
      return wait({
        provider: "ANGEL_ONE",
        status: mode === "error" ? "DOWN" : "LOGIN_DISABLED",
        stale: mode === "error",
        issues: mode === "error" ? ["DATA_STALE"] : []
      });
    },
    onJob(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    }
  };
}
