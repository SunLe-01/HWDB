import { describe, expect, it } from "vitest";
import { createSseParser, parseQueryEvent } from "./sse";

describe("SSE parser", () => {
  it("reassembles chunked CRLF frames and preserves the server sequence", () => {
    const frames: ReturnType<typeof parseQueryEvent>[] = [];
    const parser = createSseParser((frame) => frames.push(parseQueryEvent(frame)));
    const payload = JSON.stringify({
      contract_version: "1.0",
      query_id: "query-1",
      sequence: 7,
      event_type: "STATE_CHANGED",
      state: "EXECUTING",
      occurred_at: "2026-07-28T12:00:00Z",
      snapshot: { query_id: "query-1" },
    });

    parser.push(`: heartbeat\r\nid: 7\r\nevent: query\r\ndata: ${payload.slice(0, 35)}`);
    parser.push(`${payload.slice(35)}\r\n\r\n`);

    expect(frames).toHaveLength(1);
    expect(frames[0]?.sequence).toBe(7);
    expect(frames[0]?.state).toBe("EXECUTING");
  });

  it("ignores other event types and rejects malformed query payloads", () => {
    expect(parseQueryEvent({ event: "heartbeat", data: "{}" })).toBeNull();
    expect(() => parseQueryEvent({ event: "query", data: '{"query_id":true}' })).toThrow(
      "Invalid query stream event",
    );
  });
});
