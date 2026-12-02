import type { paths } from "./generated/schema";

export type MarketIndex = { symbol: string; last: string; changePct: string };
export type Opportunity = { id: string; symbol: string; style: string; score: number; decision: string };
export type Recommendation = Opportunity & {
  entry: string;
  stop: string;
  target: string;
  quantity: number;
  reasons: string[];
  risks: string[];
  checks: string[];
  versions: string[];
  scoreBreakdown: string;
};
export type Candle = { time: string; open: number; high: number; low: number; close: number };
export type Stock = {
  id: string;
  symbol: string;
  candles: Candle[];
  indicators: string[];
  patterns: string[];
  levels: string[];
  fundamentals: "UNAVAILABLE";
};
export type BacktestRun = { id: string; style: string; status: string; summary: string };
export type Quality = { provider: string; status: string; stale: boolean; issues: string[] };

export type Client = {
  login(username: string, password: string): Promise<void>;
  logout(): Promise<void>;
  market(): Promise<{ indexes: MarketIndex[]; headline: string }>;
  opportunities(style?: string): Promise<Opportunity[]>;
  recommendations(): Promise<Opportunity[]>;
  recommendation(id: string): Promise<Recommendation>;
  stock(id: string): Promise<Stock>;
  backtests(): Promise<BacktestRun[]>;
  runBacktest(style: string): Promise<BacktestRun>;
  quality(): Promise<Quality>;
  onJob(listener: (line: string) => void): () => void;
};

/** Compile-time link to the OpenAPI document. The dev client below follows these paths. */
export type ApiPaths = paths;

const json = async (response: Response) => {
  if (!response.ok) {
    throw new Error(`Request failed (${response.status})`);
  }
  return response.json();
};

export function liveClient(): Client {
  let csrf = "";
  const listeners = new Set<(line: string) => void>();
  const tell = (line: string) => listeners.forEach((listener) => listener(line));
  const headers = () => ({ "Content-Type": "application/json", "X-CSRF-TOKEN": csrf });
  const loadCsrf = async () => {
    const body = (await json(await fetch("/api/v1/auth/csrf", { credentials: "include" }))) as {
      headerName: string;
      token: string;
    };
    csrf = body.token;
  };
  return {
    async login(username, password) {
      await loadCsrf();
      await json(await fetch("/api/v1/auth/login", {
        method: "POST",
        credentials: "include",
        headers: headers(),
        body: JSON.stringify({ username, password })
      }));
      const socket = new WebSocket(`${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/ws/jobs`);
      socket.onmessage = (event) => tell(String(event.data));
      socket.onerror = () => tell("Job feed: not connected");
    },
    async logout() {
      await fetch("/api/v1/auth/logout", { method: "POST", credentials: "include", headers: headers() });
    },
    async market() {
      return { indexes: [], headline: "No market snapshot is loaded yet." };
    },
    async opportunities() {
      const rows = (await json(await fetch("/api/v1/recommendations", { credentials: "include" }))) as Array<{
        id: string;
        style: string;
        decision: string;
        score: number;
      }>;
      return rows.map((row) => ({
        id: row.id,
        symbol: `Instrument ${row.id}`,
        style: row.style,
        score: row.score,
        decision: row.decision
      }));
    },
    recommendations() {
      return this.opportunities();
    },
    async recommendation(id) {
      const rows = await this.recommendations();
      const row = rows.find((item) => item.id === id);
      if (!row) {
        throw new Error("Unknown recommendation");
      }
      return {
        ...row,
        entry: "—",
        stop: "—",
        target: "—",
        quantity: 0,
        reasons: [row.decision],
        risks: ["Strategy not yet validated"],
        checks: [],
        versions: [],
        scoreBreakdown: "Stored score only"
      };
    },
    async stock(id) {
      return {
        id,
        symbol: `Instrument ${id}`,
        candles: [],
        indicators: [],
        patterns: [],
        levels: [],
        fundamentals: "UNAVAILABLE"
      };
    },
    async backtests() {
      const rows = (await json(await fetch("/api/v1/backtests", { credentials: "include" }))) as Array<{
        id: number;
        style: string;
        status: string;
      }>;
      return rows.map((row) => ({
        id: String(row.id),
        style: row.style,
        status: row.status,
        summary: "Stored run"
      }));
    },
    async runBacktest(style) {
      tell("Job feed: backtest accepted");
      const body = (await json(await fetch("/api/v1/backtests", {
        method: "POST",
        credentials: "include",
        headers: headers(),
        body: JSON.stringify({ style, instrumentIds: [1] })
      }))) as { backtestId: number };
      tell("Job feed: backtest DONE");
      return { id: String(body.backtestId), style, status: "DONE", summary: "Stored run" };
    },
    async quality() {
      const providers = (await json(await fetch("/api/v1/data/providers", { credentials: "include" }))) as Array<{
        provider: string;
        status: string;
      }>;
      const first = providers[0];
      return {
        provider: first?.provider ?? "none",
        status: first?.status ?? "UNKNOWN",
        stale: false,
        issues: []
      };
    },
    onJob(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    }
  };
}
