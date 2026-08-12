import { createSseParser, parseQueryEvent } from "@/lib/sse";
import type {
  ApiProblemDetail,
  DevelopmentSessionRequest,
  QueryClarificationAnswer,
  QuerySession,
  QuerySessionList,
  QueryStreamEvent,
  QuerySubmissionRequest,
  SubjectContext,
  TokenResponse,
} from "@/lib/types";

const SESSION_KEY = "huaweidb.auth.v1";
let refreshInFlight: { refreshToken: string; promise: Promise<TokenResponse> } | null = null;

const ERROR_MESSAGES: Record<string, string> = {
  AUTHENTICATION_FAILED: "登录状态已失效，请重新登录。",
  AUTHORIZATION_DENIED: "当前身份无权执行此操作。",
  DATASOURCE_ERROR: "数据源暂时不可用，请稍后重试。",
  IDEMPOTENCY_CONFLICT: "请求标识已被其他问题使用，请重新提交。",
  INTERNAL_ERROR: "服务暂时无法完成请求。",
  MODEL_ERROR: "模型服务暂时无法生成查询，请稍后重试。",
  QUERY_CANCELLED: "查询已取消。",
  QUERY_IR_INVALID: "问题无法转换为有效查询，请调整描述。",
  QUERY_RATE_LIMITED: "当前查询较多，请稍后重试。",
  QUERY_RESULT_LIMIT_EXCEEDED: "结果超过安全上限，请缩小查询范围。",
  QUERY_STATE_CONFLICT: "当前查询状态不支持此操作。",
  QUERY_TIMEOUT: "查询超时，请缩小时间或数据范围。",
  REQUEST_VALIDATION_FAILED: "请求格式不正确，请检查输入。",
  RESOURCE_NOT_FOUND: "查询不存在或当前身份无权访问。",
  SEMANTIC_AMBIGUITY: "问题存在歧义，需要补充信息。",
  SQL_POLICY_REJECTED: "查询未通过数据安全策略。",
};

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string) {
    super(ERROR_MESSAGES[code] ?? "请求未能完成，请稍后重试。");
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

export type TokenUpdater = (tokens: TokenResponse) => void;

export function loadStoredTokens(): TokenResponse | null {
  if (typeof window === "undefined") {
    return null;
  }
  try {
    const value: unknown = JSON.parse(sessionStorage.getItem(SESSION_KEY) ?? "null");
    return isTokenResponse(value) ? value : null;
  } catch {
    return null;
  }
}

export function storeTokens(tokens: TokenResponse | null) {
  if (typeof window === "undefined") {
    return;
  }
  if (tokens === null) {
    sessionStorage.removeItem(SESSION_KEY);
  } else {
    sessionStorage.setItem(SESSION_KEY, JSON.stringify(tokens));
  }
}

export async function startDevelopmentSession(
  role: DevelopmentSessionRequest["role"],
): Promise<TokenResponse> {
  return jsonRequest<TokenResponse>("/auth/dev/session", {
    method: "POST",
    body: JSON.stringify({ contract_version: "1.0", role }),
  });
}

export async function logout(tokens: TokenResponse): Promise<void> {
  let activeTokens = tokens;
  let response = await rawRequest("/api/v1/auth/logout", activeTokens.access_token, {
    method: "POST",
    body: JSON.stringify({
      contract_version: "1.0",
      refresh_token: activeTokens.refresh_token,
    }),
  });
  if (response.status === 401) {
    activeTokens = await refreshTokens(tokens);
    response = await rawRequest("/api/v1/auth/logout", activeTokens.access_token, {
      method: "POST",
      body: JSON.stringify({
        contract_version: "1.0",
        refresh_token: activeTokens.refresh_token,
      }),
    });
  }
  if (!response.ok) {
    throw await toApiError(response);
  }
}

export async function getIdentity(
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
): Promise<SubjectContext> {
  return authorizedJson("/api/v1/identity/me", tokens, updateTokens);
}

export async function listQueries(
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
): Promise<QuerySessionList> {
  return authorizedJson("/api/v1/queries", tokens, updateTokens);
}

export async function submitQuery(
  request: QuerySubmissionRequest,
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
): Promise<QuerySession> {
  return authorizedJson("/api/v1/queries", tokens, updateTokens, {
    method: "POST",
    body: JSON.stringify(request),
  });
}

export async function answerClarification(
  queryId: string,
  answer: QueryClarificationAnswer,
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
): Promise<QuerySession> {
  return authorizedJson(
    `/api/v1/queries/${encodeURIComponent(queryId)}/clarifications`,
    tokens,
    updateTokens,
    { method: "POST", body: JSON.stringify(answer) },
  );
}

export async function cancelQuery(
  queryId: string,
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
): Promise<QuerySession> {
  return authorizedJson(
    `/api/v1/queries/${encodeURIComponent(queryId)}/cancel`,
    tokens,
    updateTokens,
    { method: "POST" },
  );
}

export async function streamQueryEvents(
  queryId: string,
  afterSequence: number,
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
  onEvent: (event: QueryStreamEvent) => void,
  signal: AbortSignal,
): Promise<void> {
  let sequence = afterSequence;
  let activeTokens = tokens;
  for (let attempt = 0; attempt < 4 && !signal.aborted; attempt += 1) {
    let terminal = false;
    try {
      const response = await authorizedRequest(
        `/api/v1/queries/${encodeURIComponent(queryId)}/events`,
        activeTokens,
        (renewed) => {
          activeTokens = renewed;
          updateTokens(renewed);
        },
        {
          headers: {
            Accept: "text/event-stream",
            ...(sequence > 0 ? { "Last-Event-ID": String(sequence) } : {}),
          },
          signal,
        },
      );
      if (!response.body) {
        throw new Error("SSE response has no body");
      }
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
      const parser = createSseParser((frame) => {
        const event = parseQueryEvent(frame);
        if (event === null || event.query_id !== queryId || event.sequence <= sequence) {
          return;
        }
        sequence = event.sequence;
        terminal = event.event_type === "TERMINAL";
        onEvent(event);
      });
      while (!terminal) {
        const { done, value } = await reader.read();
        if (done) {
          parser.finish();
          break;
        }
        parser.push(value);
      }
      await reader.cancel();
      if (terminal) {
        return;
      }
    } catch (error) {
      if (signal.aborted) {
        return;
      }
      if (error instanceof ApiError && error.status === 401) {
        throw error;
      }
    }
    await delay(300 * 2 ** attempt, signal);
  }
  if (!signal.aborted) {
    throw new Error("Query event stream ended before a terminal event");
  }
}

export async function downloadQueryExport(
  queryId: string,
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
): Promise<void> {
  const response = await authorizedRequest(
    `/api/v1/queries/${encodeURIComponent(queryId)}/export`,
    tokens,
    updateTokens,
    { headers: { Accept: "text/csv" } },
  );
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = `huaweidb-${queryId}.csv`;
  document.body.append(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(url);
}

async function authorizedJson<T>(
  path: string,
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
  init: RequestInit = {},
): Promise<T> {
  const response = await authorizedRequest(path, tokens, updateTokens, init);
  return (await response.json()) as T;
}

async function authorizedRequest(
  path: string,
  tokens: TokenResponse,
  updateTokens: TokenUpdater,
  init: RequestInit,
): Promise<Response> {
  let response = await rawRequest(path, tokens.access_token, init);
  if (response.status === 401) {
    const renewed = await refreshTokens(tokens);
    updateTokens(renewed);
    response = await rawRequest(path, renewed.access_token, init);
  }
  if (!response.ok) {
    throw await toApiError(response);
  }
  return response;
}

async function refreshTokens(tokens: TokenResponse): Promise<TokenResponse> {
  if (refreshInFlight === null || refreshInFlight.refreshToken !== tokens.refresh_token) {
    const promise = jsonRequest<TokenResponse>("/api/v1/auth/refresh", {
      method: "POST",
      body: JSON.stringify({
        contract_version: "1.0",
        refresh_token: tokens.refresh_token,
      }),
    });
    refreshInFlight = { refreshToken: tokens.refresh_token, promise };
  }
  const active = refreshInFlight;
  try {
    return await active.promise;
  } finally {
    if (refreshInFlight === active) {
      refreshInFlight = null;
    }
  }
}

async function jsonRequest<T>(path: string, init: RequestInit): Promise<T> {
  const response = await rawRequest(path, null, init);
  if (!response.ok) {
    throw await toApiError(response);
  }
  return (await response.json()) as T;
}

async function rawRequest(
  path: string,
  accessToken: string | null,
  init: RequestInit,
): Promise<Response> {
  const headers = new Headers(init.headers);
  if (init.body !== undefined && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  if (accessToken !== null) {
    headers.set("Authorization", `Bearer ${accessToken}`);
  }
  return fetch(path, {
    ...init,
    cache: "no-store",
    credentials: "same-origin",
    headers,
  });
}

async function toApiError(response: Response): Promise<ApiError> {
  let code = "INTERNAL_ERROR";
  try {
    const problem = (await response.json()) as Partial<ApiProblemDetail>;
    if (typeof problem.error_code === "string") {
      code = problem.error_code;
    }
  } catch {
    // The UI intentionally does not surface raw upstream bodies.
  }
  return new ApiError(response.status, code);
}

function isTokenResponse(value: unknown): value is TokenResponse {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const candidate = value as Record<string, unknown>;
  return (
    candidate.contract_version === "1.0" &&
    candidate.token_type === "Bearer" &&
    typeof candidate.access_token === "string" &&
    typeof candidate.refresh_token === "string" &&
    typeof candidate.expires_in === "number" &&
    typeof candidate.refresh_expires_in === "number"
  );
}

function delay(milliseconds: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    const timeout = window.setTimeout(resolve, milliseconds);
    signal.addEventListener(
      "abort",
      () => {
        window.clearTimeout(timeout);
        resolve();
      },
      { once: true },
    );
  });
}
