import { createServer } from "node:http";

const port = Number(process.env.PORT ?? "8082");
const timeoutMs = Number(process.env.STUB_TIMEOUT_MS ?? "5000");
let mode = "normal";

function response(res, status, body) {
  res.writeHead(status, { "content-type": "application/json" });
  res.end(JSON.stringify(body));
}

function requestEnvelope(body) {
  const message = Array.isArray(body.messages)
    ? body.messages.find((item) => item?.role === "user")
    : undefined;
  if (typeof message?.content === "string") {
    try {
      return JSON.parse(message.content);
    } catch {
      return {};
    }
  }
  return {};
}

function queryIr(envelope) {
  return {
    contract_version: "1.0",
    ir_version: "1.0",
    query_id: envelope.query_id ?? "missing-query-id",
    semantic_model_version: envelope.semantic_model_version ?? "retail-sales-v1",
    metric_ids: ["metric:sales_amount"],
    dimension_ids: ["dimension:order_date"],
    filters: [],
    limit: 12,
    domain_ids: ["retail_sales"],
    time_range: {
      field_id: "dimension:order_date",
      start: "2026-01-01",
      end: "2026-01-31",
      time_zone: "Asia/Shanghai",
      granularity: "DAY",
    },
    comparison: null,
    sorts: [{ field_id: "dimension:order_date", direction: "ASC" }],
    top_n: null,
    confidence: 0.99,
    clarification_state: "READY",
    ambiguities: [],
  };
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const parts = [];
    req.on("data", (part) => parts.push(part));
    req.on("end", () => {
      try {
        resolve(JSON.parse(Buffer.concat(parts).toString("utf8")));
      } catch (error) {
        reject(error);
      }
    });
  });
}

createServer(async (req, res) => {
  if (req.method === "GET" && req.url === "/health") {
    response(res, 200, { status: "ok", mode });
    return;
  }
  if (req.method === "PUT" && req.url === "/control/mode") {
    try {
      const body = await readBody(req);
      if (!new Set(["normal", "timeout", "invalid_json", "unavailable"]).has(body.mode)) {
        response(res, 400, { error: "invalid_mode" });
        return;
      }
      mode = body.mode;
      response(res, 200, { status: "ok", mode });
    } catch {
      response(res, 400, { error: "invalid_body" });
    }
    return;
  }
  if (req.method !== "POST" || req.url !== "/v1/chat/completions") {
    response(res, 404, { error: "not_found" });
    return;
  }
  if (mode === "unavailable") {
    response(res, 503, { error: { message: "deterministic stub unavailable" } });
    return;
  }
  if (mode === "timeout") {
    setTimeout(() => response(res, 504, { error: { message: "stub timeout" } }), timeoutMs);
    return;
  }
  try {
    const envelope = requestEnvelope(await readBody(req));
    const content = mode === "invalid_json" ? "not-json" : JSON.stringify(queryIr(envelope));
    response(res, 200, {
      id: "deterministic-stub-response",
      object: "chat.completion",
      created: 0,
      model: "deterministic-stub",
      choices: [{ index: 0, message: { role: "assistant", content }, finish_reason: "stop" }],
      usage: { prompt_tokens: 120, completion_tokens: 80, total_tokens: 200 },
    });
  } catch {
    response(res, 400, { error: { message: "invalid request" } });
  }
}).listen(port, "0.0.0.0");
