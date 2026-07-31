"use client";

import { BarChart3, ShieldAlert, Table2 } from "lucide-react";
import { useMemo, useState } from "react";
import type { QueryResult } from "@/lib/types";

interface ResultViewProps {
  result: QueryResult;
}

interface ChartPoint {
  label: string;
  value: number;
}

const MAXIMUM_RENDERED_ROWS = 200;
const MAXIMUM_CHART_POINTS = 12;

export function ResultView({ result }: ResultViewProps) {
  const chartData = useMemo(() => buildChartData(result), [result]);
  const chartPreferred = result.presentation === "BAR" || result.presentation === "LINE";
  const [mode, setMode] = useState<"table" | "chart">(
    chartPreferred && chartData.length > 0 ? "chart" : "table",
  );

  return (
    <section className="result-view" aria-labelledby="result-heading">
      <header className="result-header">
        <div>
          <h2 id="result-heading">查询结果</h2>
          {result.summary ? <p>{result.summary}</p> : null}
        </div>
        {chartData.length > 0 ? (
          <fieldset className="segmented-control" aria-label="结果视图">
            <button
              type="button"
              className={mode === "table" ? "active" : undefined}
              onClick={() => setMode("table")}
              aria-pressed={mode === "table"}
            >
              <Table2 size={15} />
              表格
            </button>
            <button
              type="button"
              className={mode === "chart" ? "active" : undefined}
              onClick={() => setMode("chart")}
              aria-pressed={mode === "chart"}
            >
              <BarChart3 size={15} />
              图表
            </button>
          </fieldset>
        ) : null}
      </header>

      {mode === "chart" && chartData.length > 0 ? (
        result.presentation === "LINE" ? (
          <LineChart points={chartData} />
        ) : (
          <BarChart points={chartData} />
        )
      ) : (
        <ResultTable result={result} />
      )}
    </section>
  );
}

export function buildChartData(result: QueryResult): ChartPoint[] {
  const numeric = result.columns.find((column) =>
    ["INTEGER", "DECIMAL"].includes(column.data_type),
  );
  if (!numeric) {
    return [];
  }
  const dimension =
    result.columns.find((column) => !["INTEGER", "DECIMAL"].includes(column.data_type)) ??
    result.columns[0];
  return result.rows
    .slice(0, MAXIMUM_CHART_POINTS)
    .map((row, index) => {
      const rawValue = row.cells.find((cell) => cell.column_id === numeric.column_id)?.value;
      const parsed = rawValue === null || rawValue === undefined ? Number.NaN : Number(rawValue);
      const label =
        row.cells.find((cell) => cell.column_id === dimension?.column_id)?.value ??
        `第 ${index + 1} 项`;
      return { label: label.slice(0, 40), value: parsed };
    })
    .filter((point) => Number.isFinite(point.value));
}

function ResultTable({ result }: ResultViewProps) {
  const rows = result.rows.slice(0, MAXIMUM_RENDERED_ROWS);
  return (
    <div className="table-region">
      <table>
        <thead>
          <tr>
            {result.columns.map((column) => (
              <th key={column.column_id} scope="col">
                <span>{column.label}</span>
                {column.masked ? (
                  <span className="masked-column" title="该列已由服务端脱敏">
                    <ShieldAlert size={14} aria-label="已脱敏" />
                  </span>
                ) : null}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, rowIndex) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: Result rows do not expose a stable row identifier.
            <tr key={`${result.query_id}-${rowIndex}`}>
              {result.columns.map((column) => {
                const cell = row.cells.find(
                  (candidate) => candidate.column_id === column.column_id,
                );
                return <td key={column.column_id}>{cell?.value ?? "-"}</td>;
              })}
            </tr>
          ))}
        </tbody>
      </table>
      {rows.length === 0 ? <p className="no-result">查询成功，但没有匹配的数据。</p> : null}
      {result.rows.length > MAXIMUM_RENDERED_ROWS ? (
        <p className="result-limit-note">
          当前展示前 {MAXIMUM_RENDERED_ROWS} 行，共 {result.rows.length} 行。
        </p>
      ) : null}
    </div>
  );
}

function BarChart({ points }: { points: ChartPoint[] }) {
  const maximum = Math.max(...points.map((point) => Math.abs(point.value)), 1);
  return (
    <div className="bar-chart" role="img" aria-label="查询结果柱状图">
      {points.map((point, index) => (
        // biome-ignore lint/suspicious/noArrayIndexKey: Aggregated chart points do not expose a stable identifier.
        <div className="bar-row" key={`${point.label}-${index}`}>
          <span className="bar-label" title={point.label}>
            {point.label}
          </span>
          <span className="bar-track">
            <span style={{ width: `${Math.max(2, (Math.abs(point.value) / maximum) * 100)}%` }} />
          </span>
          <strong>{formatNumber(point.value)}</strong>
        </div>
      ))}
    </div>
  );
}

function LineChart({ points }: { points: ChartPoint[] }) {
  const width = 720;
  const height = 260;
  const padding = 28;
  const values = points.map((point) => point.value);
  const minimum = Math.min(...values);
  const maximum = Math.max(...values);
  const range = maximum - minimum || 1;
  const coordinates = points.map((point, index) => ({
    x: padding + (index * (width - padding * 2)) / Math.max(points.length - 1, 1),
    y: height - padding - ((point.value - minimum) / range) * (height - padding * 2),
  }));

  return (
    <div className="line-chart" role="img" aria-label="查询结果折线图">
      <svg viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none" aria-hidden="true">
        <line x1={padding} y1={height - padding} x2={width - padding} y2={height - padding} />
        <polyline points={coordinates.map((point) => `${point.x},${point.y}`).join(" ")} />
        {coordinates.map((point, index) => (
          // biome-ignore lint/suspicious/noArrayIndexKey: Coordinates retain the immutable result order.
          <circle key={`${point.x}-${index}`} cx={point.x} cy={point.y} r="4" />
        ))}
      </svg>
      <div className="chart-legend">
        {points.map((point, index) => (
          // biome-ignore lint/suspicious/noArrayIndexKey: Aggregated chart points do not expose a stable identifier.
          <span key={`${point.label}-${index}`} title={point.label}>
            <small>{point.label}</small>
            <strong>{formatNumber(point.value)}</strong>
          </span>
        ))}
      </div>
    </div>
  );
}

function formatNumber(value: number): string {
  return new Intl.NumberFormat("zh-CN", { maximumFractionDigits: 2 }).format(value);
}
