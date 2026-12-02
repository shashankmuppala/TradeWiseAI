import { createChart, type IChartApi, type MouseEventParams } from "lightweight-charts";
import { useEffect, useRef } from "react";
import type { Candle } from "./api";

export function CandleChart({ candles, onSelect }: { candles: Candle[]; onSelect: (close: string) => void }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const element = ref.current;
    if (!element) {
      return;
    }
    const chart: IChartApi = createChart(element, { height: 280, layout: { background: { color: "#fff" } } });
    const series = chart.addCandlestickSeries();
    series.setData(candles.map((candle) => ({ ...candle, time: candle.time as never })));
    const select = (param: MouseEventParams) => {
      const close = candles.find((candle) => candle.time === param.time)?.close;
      if (close !== undefined) {
        onSelect(close.toFixed(2));
      }
    };
    chart.subscribeClick(select);
    chart.timeScale().fitContent();
    return () => chart.remove();
  }, [candles, onSelect]);
  return <div id="chart" ref={ref} data-testid="chart" />;
}
