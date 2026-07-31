import { describe, expect, it } from "vitest";
import type { QueryResult } from "../lib/types";
import { buildChartData } from "./result-view";

describe("result chart projection", () => {
  it("uses only finite numeric values and caps the rendered point count", () => {
    const result: QueryResult = {
      contract_version: "1.0",
      query_id: "query-1",
      generated_at: "2026-07-28T12:00:00Z",
      presentation: "BAR",
      summary: null,
      columns: [
        { column_id: "region", label: "区域", data_type: "STRING", masked: false },
        { column_id: "sales", label: "销售额", data_type: "DECIMAL", masked: false },
      ],
      rows: Array.from({ length: 16 }, (_, index) => ({
        cells: [
          { column_id: "region", value: `区域-${index}` },
          { column_id: "sales", value: index === 4 ? "not-a-number" : String(index * 10) },
        ],
      })),
    };

    const points = buildChartData(result);

    expect(points).toHaveLength(11);
    expect(points).not.toContainEqual(expect.objectContaining({ label: "区域-4" }));
    expect(points.at(-1)).toEqual({ label: "区域-11", value: 110 });
  });
});
