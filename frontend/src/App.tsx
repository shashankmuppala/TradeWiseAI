import { useQuery } from "@tanstack/react-query";
import { useEffect, useMemo, useState, type ReactNode } from "react";
import { Link, Navigate, Route, Routes, useParams, useSearchParams } from "react-router-dom";
import { liveClient, type Client, type Recommendation } from "./api";
import { fixtureClient } from "./fixture";
import { CandleChart } from "./chart";

function useClient(): { client: Client; sample: boolean } {
  const [params] = useSearchParams();
  const fixture = params.get("fixture");
  const delay = Number(params.get("delay") ?? "0");
  const sample = import.meta.env.DEV && fixture !== null;
  const client = useMemo(
    () => (sample ? fixtureClient(fixture ?? "sample", delay) : liveClient()),
    [sample, fixture, delay]
  );
  return { client, sample };
}

export function App() {
  const { client, sample } = useClient();
  const [user, setUser] = useState<string | null>(null);
  const [jobs, setJobs] = useState("Job feed: waiting");
  useEffect(() => client.onJob(setJobs), [client]);
  if (!user) {
    return <Login client={client} sample={sample} onSuccess={setUser} />;
  }
  return (
    <div className="app">
      <header className="top">
        <strong>TradeWise</strong>
        <nav>
          <Link to={keep("/market")}>Market</Link>
          <Link to={keep("/opportunities")}>Opportunities</Link>
          <Link to={keep("/history")}>History</Link>
          <Link to={keep("/backtests")}>Backtests</Link>
          <Link to={keep("/data")}>Data</Link>
        </nav>
        <button type="button" onClick={() => client.logout().then(() => setUser(null))}>Log out</button>
      </header>
      <p className="badge">Strategy not yet validated. {sample ? "Sample data, not your account." : "Local account."}</p>
      <p data-testid="job-feed">{jobs}</p>
      <Routes>
        <Route path="/market" element={<Market client={client} />} />
        <Route path="/opportunities" element={<Opportunities client={client} />} />
        <Route path="/opportunities/:style" element={<Opportunities client={client} />} />
        <Route path="/recommendations/:id" element={<RecommendationPage client={client} />} />
        <Route path="/stocks/:id" element={<StockPage client={client} />} />
        <Route path="/history" element={<History client={client} />} />
        <Route path="/backtests" element={<Backtests client={client} />} />
        <Route path="/backtests/:id" element={<BacktestReport client={client} />} />
        <Route path="/data" element={<DataPage client={client} />} />
        <Route path="*" element={<Navigate to={keep("/market")} replace />} />
      </Routes>
      <p className="disclaimer">Decision support only. TradeWise does not place orders and does not promise profit.</p>
    </div>
  );
}

function keep(path: string) {
  return `${path}${window.location.search}`;
}

function Login({ client, sample, onSuccess }: { client: Client; sample: boolean; onSuccess: (name: string) => void }) {
  const [error, setError] = useState<string | null>(null);
  return (
    <main className="app">
      <h1>TradeWise</h1>
      <p className="muted">{sample ? "Sample mode signs in without the backend." : "Sign in to the local app."}</p>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          const data = new FormData(event.currentTarget);
          const username = String(data.get("username") ?? "");
          client.login(username, String(data.get("password") ?? "")).then(
            () => onSuccess(username),
            (reason: Error) => setError(reason.message)
          );
        }}
      >
        <label>Username <input name="username" autoComplete="username" /></label>
        <label>Password <input name="password" type="password" autoComplete="current-password" /></label>
        <button type="submit">Sign in</button>
        {error ? <p className="error">{error}</p> : null}
      </form>
    </main>
  );
}

function LoadingOrError({ isLoading, error, children }: { isLoading: boolean; error: Error | null; children: ReactNode }) {
  if (isLoading) {
    return <p>Loading…</p>;
  }
  if (error) {
    return <p className="error">{error.message}</p>;
  }
  return <>{children}</>;
}

function Market({ client }: { client: Client }) {
  const query = useQuery({ queryKey: ["market", client], queryFn: () => client.market() });
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      <h1>Market</h1>
      <p>{query.data?.headline}</p>
      <div className="grid">
        {query.data?.indexes.map((index) => (
          <article className="card" key={index.symbol}>
            <h2>{index.symbol}</h2>
            <p>{index.last} <span className="muted">{index.changePct}</span></p>
          </article>
        ))}
      </div>
    </LoadingOrError>
  );
}

function Opportunities({ client }: { client: Client }) {
  const { style } = useParams();
  const query = useQuery({ queryKey: ["opportunities", style, client], queryFn: () => client.opportunities(style) });
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      <h1>{style ? style.replace("_", " ") : "Opportunities"}</h1>
      <p>
        <Link to={keep("/opportunities/SWING")}>Swing</Link>{" "}
        <Link to={keep("/opportunities/LONG_TERM")}>Long-term</Link>
      </p>
      {query.data && query.data.length === 0 ? <p>No opportunities. Market-wide NO TRADE.</p> : null}
      <ul>
        {query.data?.map((row) => (
          <li key={row.id}>
            <Link to={keep(`/recommendations/${row.id}`)}>{row.symbol}</Link> {row.style} score {row.score} {row.decision}
          </li>
        ))}
      </ul>
    </LoadingOrError>
  );
}

function RecommendationPage({ client }: { client: Client }) {
  const { id = "" } = useParams();
  const query = useQuery({ queryKey: ["recommendation", id, client], queryFn: () => client.recommendation(id) });
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      {query.data ? <RecommendationBody client={client} row={query.data} /> : null}
    </LoadingOrError>
  );
}

function RecommendationBody({ client, row }: { client: Client; row: Recommendation }) {
  return (
    <>
      <h1>{row.symbol}</h1>
      <p className="badge">Strategy not yet validated</p>
      <p>Entry {row.entry}. Stop {row.stop}. Target {row.target}. Size {row.quantity}.</p>
      <p>{row.scoreBreakdown}. Score {row.score}.</p>
      <p>Reasons: {row.reasons.join(", ")}</p>
      <p>Risks: {row.risks.join(", ")}</p>
      <p>Checks: {row.checks.join(", ") || "None stored"}</p>
      <p>Versions: {row.versions.join(", ") || "None stored"}</p>
      <p><Link to={keep(`/stocks/${row.id}`)}>Open chart</Link></p>
      <StockChart client={client} id={row.id} />
    </>
  );
}

function StockPage({ client }: { client: Client }) {
  const { id = "" } = useParams();
  return (
    <>
      <h1>Stock</h1>
      <StockChart client={client} id={id} />
    </>
  );
}

function StockChart({ client, id }: { client: Client; id: string }) {
  const query = useQuery({ queryKey: ["stock", id, client], queryFn: () => client.stock(id) });
  const [selected, setSelected] = useState<string | null>(null);
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      {query.data ? (
        <>
          <h2>{query.data.symbol}</h2>
          <CandleChart candles={query.data.candles} onSelect={setSelected} />
          <button type="button" onClick={() => setSelected(query.data.candles.at(-1)?.close.toFixed(2) ?? "none")}>
            Focus latest bar
          </button>
          <p data-testid="selected-close">{selected ? `Selected close ${selected}` : "Click the chart or focus the latest bar."}</p>
          <p>Indicators: {query.data.indicators.join(", ") || "None"}</p>
          <p>Patterns: {query.data.patterns.join(", ") || "None"}</p>
          <p>Levels: {query.data.levels.join(", ") || "None"}</p>
          <p>Fundamentals: {query.data.fundamentals}</p>
        </>
      ) : null}
    </LoadingOrError>
  );
}

function History({ client }: { client: Client }) {
  const query = useQuery({ queryKey: ["history", client], queryFn: () => client.recommendations() });
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      <h1>Recommendation history</h1>
      <p className="muted">Paper performance is not comparable yet. No paper fills are stored.</p>
      <ul>
        {query.data?.map((row) => (
          <li key={row.id}><Link to={keep(`/recommendations/${row.id}`)}>{row.symbol}</Link> {row.decision}</li>
        ))}
      </ul>
      {query.data && query.data.length === 0 ? <p>No stored recommendations.</p> : null}
    </LoadingOrError>
  );
}

function Backtests({ client }: { client: Client }) {
  const query = useQuery({ queryKey: ["backtests", client], queryFn: () => client.backtests() });
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      <h1>Backtests</h1>
      <button
        type="button"
        onClick={() => {
          client.runBacktest("SWING").then(() => query.refetch());
        }}
      >
        Run swing backtest
      </button>
      <ul>
        {query.data?.map((run) => (
          <li key={run.id}><Link to={keep(`/backtests/${run.id}`)}>{run.style}</Link> {run.status}</li>
        ))}
      </ul>
    </LoadingOrError>
  );
}

function BacktestReport({ client }: { client: Client }) {
  const { id = "" } = useParams();
  const query = useQuery({ queryKey: ["backtests", client], queryFn: () => client.backtests() });
  const run = query.data?.find((item) => item.id === id);
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      <h1>Backtest {id}</h1>
      {run ? <p>{run.summary}</p> : <p>This run is not in the loaded list.</p>}
      <p className="badge">Strategy not yet validated</p>
    </LoadingOrError>
  );
}

function DataPage({ client }: { client: Client }) {
  const query = useQuery({ queryKey: ["quality", client], queryFn: () => client.quality() });
  return (
    <LoadingOrError isLoading={query.isLoading} error={query.error as Error | null}>
      <h1>Data</h1>
      <p>Provider {query.data?.provider}: {query.data?.status}</p>
      {query.data?.stale ? <p className="error">Data is stale.</p> : null}
      {query.data && query.data.issues.length === 0 ? <p>No open quality issues.</p> : null}
      <ul>{query.data?.issues.map((issue) => <li key={issue}>{issue}</li>)}</ul>
    </LoadingOrError>
  );
}
