"use client";

import {
  BarChart3,
  Check,
  CircleAlert,
  CircleStop,
  Clock3,
  Copy,
  Database,
  Download,
  History,
  LoaderCircle,
  LogOut,
  MessageSquarePlus,
  RefreshCw,
  Send,
  ShieldCheck,
  UserRound,
} from "lucide-react";
import type { FormEvent } from "react";
import { useCallback, useEffect, useRef, useState } from "react";
import { ClarificationPanel } from "@/components/clarification-panel";
import { RoleSelectionView } from "@/components/role-selection-view";
import { ResultView } from "@/components/result-view";
import {
  ApiError,
  answerClarification,
  cancelQuery,
  downloadQueryExport,
  getIdentity,
  listQueries,
  loadStoredTokens,
  logout,
  startDevelopmentSession,
  storeTokens,
  streamQueryEvents,
  submitQuery,
} from "@/lib/api";
import type {
  DevelopmentSessionRequest,
  QueryClarificationAnswer,
  QuerySession,
  QuerySubmissionRequest,
  SubjectContext,
  TokenResponse,
} from "@/lib/types";

const SEMANTIC_MODEL_VERSION = process.env.NEXT_PUBLIC_SEMANTIC_MODEL_VERSION ?? "retail-sales-v1";

const ACTIVE_STATES = new Set<QuerySession["state"]>([
  "SUBMITTED",
  "GENERATING_IR",
  "COMPILING",
  "APPLYING_POLICY",
  "EXECUTING",
]);

const STATE_LABELS: Record<QuerySession["state"], string> = {
  APPLYING_POLICY: "权限校验",
  CANCELLED: "已取消",
  CLARIFICATION_REQUIRED: "等待澄清",
  COMPILING: "查询编译",
  COMPLETED: "已完成",
  EXECUTING: "数据执行",
  FAILED: "执行失败",
  GENERATING_IR: "语义解析",
  REJECTED: "策略拒绝",
  SUBMITTED: "已提交",
};

const PIPELINE: Array<{ state: QuerySession["state"]; label: string }> = [
  { state: "GENERATING_IR", label: "语义解析" },
  { state: "COMPILING", label: "确定性编译" },
  { state: "APPLYING_POLICY", label: "AST 与权限策略" },
  { state: "EXECUTING", label: "只读执行" },
  { state: "COMPLETED", label: "结果返回" },
];

const EXAMPLE_QUESTIONS = [
  "按区域统计今年各月销售额，并与上月比较",
  "最近 30 天订单量最高的 10 个门店",
  "本季度各商品品类的客单价和订单数",
];

export function QueryWorkspace() {
  const [tokens, setTokens] = useState<TokenResponse | null>(null);
  const [identity, setIdentity] = useState<SubjectContext | null>(null);
  const [sessions, setSessions] = useState<QuerySession[]>([]);
  const [selected, setSelected] = useState<QuerySession | null>(null);
  const [question, setQuestion] = useState("");
  const [initializing, setInitializing] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const tokensRef = useRef<TokenResponse | null>(null);
  const streamsRef = useRef(new Map<string, AbortController>());

  const commitTokens = useCallback((next: TokenResponse | null) => {
    tokensRef.current = next;
    setTokens(next);
    storeTokens(next);
  }, []);

  const clearSession = useCallback(() => {
    for (const controller of streamsRef.current.values()) {
      controller.abort();
    }
    streamsRef.current.clear();
    commitTokens(null);
    setIdentity(null);
    setSessions([]);
    setSelected(null);
  }, [commitTokens]);

  const reportError = useCallback(
    (cause: unknown) => {
      if (cause instanceof ApiError && cause.status === 401) {
        clearSession();
      }
      setError(cause instanceof Error ? cause.message : "请求未能完成，请稍后重试。");
    },
    [clearSession],
  );

  const upsertSession = useCallback((session: QuerySession) => {
    setSessions((current) =>
      [session, ...current.filter((candidate) => candidate.query_id !== session.query_id)].sort(
        (left, right) => Date.parse(right.updated_at) - Date.parse(left.updated_at),
      ),
    );
    setSelected((current) => (current?.query_id === session.query_id ? session : current));
  }, []);

  const followQuery = useCallback(
    (session: QuerySession) => {
      if (!ACTIVE_STATES.has(session.state) || streamsRef.current.has(session.query_id)) {
        return;
      }
      const currentTokens = tokensRef.current;
      if (currentTokens === null) {
        return;
      }
      const controller = new AbortController();
      streamsRef.current.set(session.query_id, controller);
      void streamQueryEvents(
        session.query_id,
        Math.max(0, session.sequence - 1),
        currentTokens,
        (renewed) => commitTokens(renewed),
        (event) => upsertSession(event.snapshot),
        controller.signal,
      )
        .catch((cause: unknown) => {
          if (!controller.signal.aborted) {
            reportError(cause);
          }
        })
        .finally(() => streamsRef.current.delete(session.query_id));
    },
    [commitTokens, reportError, upsertSession],
  );

  const loadWorkspace = useCallback(
    async (activeTokens: TokenResponse) => {
      const update = (renewed: TokenResponse) => commitTokens(renewed);
      const [currentIdentity, history] = await Promise.all([
        getIdentity(activeTokens, update),
        listQueries(activeTokens, update),
      ]);
      setIdentity(currentIdentity);
      setSessions(history.sessions);
      setSelected(history.sessions[0] ?? null);
      history.sessions.forEach(followQuery);
    },
    [commitTokens, followQuery],
  );

  useEffect(() => {
    const stored = loadStoredTokens();
    if (stored === null) {
      setInitializing(false);
      return;
    }
    commitTokens(stored);
    void loadWorkspace(stored)
      .catch(reportError)
      .finally(() => setInitializing(false));
  }, [commitTokens, loadWorkspace, reportError]);

  useEffect(
    () => () => {
      for (const controller of streamsRef.current.values()) {
        controller.abort();
      }
    },
    [],
  );

  const handleRoleSelection = async (role: DevelopmentSessionRequest["role"]) => {
    setBusy(true);
    setError(null);
    try {
      const next = await startDevelopmentSession(role);
      commitTokens(next);
      await loadWorkspace(next);
    } catch (cause) {
      reportError(cause);
    } finally {
      setBusy(false);
    }
  };

  const handleLogout = async () => {
    const current = tokensRef.current;
    setBusy(true);
    try {
      if (current !== null) {
        await logout(current);
      }
    } catch {
      // Local state is cleared even if token revocation cannot be confirmed.
    } finally {
      clearSession();
      setBusy(false);
      setError(null);
    }
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const current = tokensRef.current;
    const normalized = question.trim();
    if (current === null || normalized.length === 0 || busy) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const request: QuerySubmissionRequest = {
        contract_version: "1.0",
        idempotency_key: `web-${crypto.randomUUID()}`,
        conversation_id: selected?.conversation_id ?? null,
        semantic_model_version: SEMANTIC_MODEL_VERSION,
        question: normalized,
      };
      const session = await submitQuery(request, current, (renewed) => commitTokens(renewed));
      setQuestion("");
      setSelected(session);
      upsertSession(session);
      followQuery(session);
    } catch (cause) {
      reportError(cause);
    } finally {
      setBusy(false);
    }
  };

  const handleClarification = async (answers: Array<{ question_id: string; value: string }>) => {
    const current = tokensRef.current;
    if (current === null || selected === null) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const answer: QueryClarificationAnswer = {
        contract_version: "1.0",
        idempotency_key: `web-clarify-${crypto.randomUUID()}`,
        answers: answers as QueryClarificationAnswer["answers"],
      };
      const session = await answerClarification(selected.query_id, answer, current, (renewed) =>
        commitTokens(renewed),
      );
      upsertSession(session);
      followQuery(session);
    } catch (cause) {
      reportError(cause);
    } finally {
      setBusy(false);
    }
  };

  const handleCancel = async () => {
    const current = tokensRef.current;
    if (current === null || selected === null || !ACTIVE_STATES.has(selected.state)) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const session = await cancelQuery(selected.query_id, current, (renewed) =>
        commitTokens(renewed),
      );
      upsertSession(session);
      streamsRef.current.get(selected.query_id)?.abort();
    } catch (cause) {
      reportError(cause);
    } finally {
      setBusy(false);
    }
  };

  const handleExport = async () => {
    const current = tokensRef.current;
    if (current === null || selected === null || !selected.result_metadata?.export_allowed) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await downloadQueryExport(selected.query_id, current, (renewed) => commitTokens(renewed));
    } catch (cause) {
      reportError(cause);
    } finally {
      setBusy(false);
    }
  };

  if (initializing) {
    return (
      <main className="boot-screen" aria-live="polite">
        <LoaderCircle className="spin" size={22} />
        正在恢复会话
      </main>
    );
  }

  if (tokens === null || identity === null) {
    return <RoleSelectionView busy={busy} error={error} onSelect={handleRoleSelection} />;
  }

  const selectedIsActive = selected !== null && ACTIVE_STATES.has(selected.state);

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true">
            <Database size={18} />
          </span>
          <span>HuaweiDB</span>
        </div>

        <button
          className="new-query"
          type="button"
          onClick={() => {
            setSelected(null);
            setQuestion("");
            setError(null);
          }}
        >
          <MessageSquarePlus size={17} />
          <span>新建问数</span>
        </button>

        <nav className="history-nav" aria-label="问数会话历史">
          <div className="nav-label">
            <History size={14} />
            最近会话
          </div>
          <div className="history-list">
            {sessions.map((session) => (
              <button
                key={session.query_id}
                type="button"
                className={selected?.query_id === session.query_id ? "active" : undefined}
                onClick={() => setSelected(session)}
                title={session.question}
              >
                <span>{session.question}</span>
                <small className={`state-${session.state.toLowerCase()}`}>
                  {STATE_LABELS[session.state]}
                </small>
              </button>
            ))}
            {sessions.length === 0 ? <p>暂无历史会话</p> : null}
          </div>
        </nav>

        <div className="sidebar-footer">
          <ShieldCheck size={16} />
          <div>
            <strong>受控查询</strong>
            <span>{SEMANTIC_MODEL_VERSION}</span>
          </div>
        </div>
      </aside>

      <main className="workspace">
        <header className="topbar">
          <div>
            <h1>智能问数</h1>
            <p>{identity.organization_id}</p>
          </div>
          <div className="identity-summary">
            <span className="identity-icon" aria-hidden="true">
              <UserRound size={16} />
            </span>
            <div>
              <strong>{identity.subject_id}</strong>
              <span>{identity.roles.join(" / ") || "无角色"}</span>
            </div>
            <button type="button" onClick={handleLogout} disabled={busy} title="结束会话">
              <LogOut size={17} />
              <span className="sr-only">结束会话</span>
            </button>
          </div>
        </header>

        <div className="workspace-scroll">
          {selected ? (
            <article className="query-detail">
              <header className="query-question">
                <div>
                  <span className="eyebrow">数据问题</span>
                  <h2>{selected.question}</h2>
                </div>
                <span className={`state-badge state-${selected.state.toLowerCase()}`}>
                  {selectedIsActive ? <LoaderCircle className="spin" size={14} /> : null}
                  {STATE_LABELS[selected.state]}
                </span>
              </header>

              <QueryPipeline state={selected.state} />

              {error ? (
                <div className="workspace-alert" role="alert">
                  <CircleAlert size={18} />
                  <span>{error}</span>
                  <button type="button" onClick={() => setError(null)} aria-label="关闭错误提示">
                    ×
                  </button>
                </div>
              ) : null}

              {selected.state === "CLARIFICATION_REQUIRED" ? (
                <ClarificationPanel
                  key={`${selected.query_id}-${selected.sequence}`}
                  session={selected}
                  busy={busy}
                  onSubmit={handleClarification}
                />
              ) : null}

              {selected.execution ? <ResultView result={selected.execution.result} /> : null}

              {selected.failure ? (
                <section className="failure-panel" aria-labelledby="failure-heading">
                  <CircleAlert size={20} />
                  <div>
                    <h2 id="failure-heading">{STATE_LABELS[selected.state]}</h2>
                    <p>
                      {failureMessage(
                        selected.failure.error_code,
                        selected.validation?.reason_codes,
                      )}
                    </p>
                    <code>
                      {selected.validation?.reason_codes.join(", ") || selected.failure.reason_code}
                    </code>
                  </div>
                  <button
                    type="button"
                    className="secondary-command"
                    onClick={() => {
                      setQuestion(selected.question);
                      setSelected(null);
                    }}
                  >
                    <RefreshCw size={15} />
                    重新提问
                  </button>
                </section>
              ) : null}

              <QueryMetadata session={selected} onExport={handleExport} busy={busy} />

              {selectedIsActive ? (
                <button
                  className="cancel-command"
                  type="button"
                  onClick={handleCancel}
                  disabled={busy}
                >
                  <CircleStop size={16} />
                  取消查询
                </button>
              ) : null}
            </article>
          ) : (
            <section className="empty-state" aria-labelledby="empty-heading">
              <span className="empty-icon" aria-hidden="true">
                <BarChart3 size={26} />
              </span>
              <h2 id="empty-heading">开始一次受控问数</h2>
              <div className="example-queries">
                {EXAMPLE_QUESTIONS.map((example) => (
                  <button key={example} type="button" onClick={() => setQuestion(example)}>
                    {example}
                  </button>
                ))}
              </div>
              {error ? (
                <div className="workspace-alert empty-alert" role="alert">
                  <CircleAlert size={18} />
                  <span>{error}</span>
                  <button type="button" onClick={() => setError(null)} aria-label="关闭错误提示">
                    ×
                  </button>
                </div>
              ) : null}
            </section>
          )}
        </div>

        <form className="composer" onSubmit={handleSubmit}>
          <label htmlFor="query-input">数据问题</label>
          <div className="composer-row">
            <textarea
              id="query-input"
              value={question}
              maxLength={2000}
              rows={2}
              placeholder="输入需要分析的指标、维度和时间范围"
              onChange={(event) => setQuestion(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
                  event.currentTarget.form?.requestSubmit();
                }
              }}
              disabled={busy}
            />
            <button
              type="submit"
              aria-label="发送问题"
              title="发送问题"
              disabled={busy || question.trim().length === 0}
            >
              {busy ? <LoaderCircle className="spin" size={18} /> : <Send size={18} />}
            </button>
          </div>
        </form>
      </main>
    </div>
  );
}

function QueryPipeline({ state }: { state: QuerySession["state"] }) {
  const activeIndex = PIPELINE.findIndex((step) => step.state === state);
  const finished = state === "COMPLETED";
  return (
    <ol className="query-pipeline" aria-label="受控查询阶段">
      {PIPELINE.map((step, index) => {
        const complete = finished || activeIndex > index;
        const active = activeIndex === index;
        return (
          <li key={step.state} className={complete ? "complete" : active ? "active" : undefined}>
            <span>{complete ? <Check size={14} /> : index + 1}</span>
            <small>{step.label}</small>
          </li>
        );
      })}
    </ol>
  );
}

function QueryMetadata({
  session,
  onExport,
  busy,
}: {
  session: QuerySession;
  onExport(): Promise<void>;
  busy: boolean;
}) {
  const metadata = session.result_metadata;
  const copyId = () => void navigator.clipboard.writeText(session.query_id);
  const timeRange =
    metadata?.time_range_start && metadata.time_range_end
      ? `${metadata.time_range_start} 至 ${metadata.time_range_end}`
      : "未指定";
  return (
    <section className="query-metadata" aria-label="查询元数据">
      <dl>
        <div>
          <dt>Query ID</dt>
          <dd>
            <code>{session.query_id}</code>
            <button type="button" onClick={copyId} title="复制 Query ID">
              <Copy size={14} />
              <span className="sr-only">复制 Query ID</span>
            </button>
          </dd>
        </div>
        <div>
          <dt>指标口径</dt>
          <dd>{metadata?.metric_ids.join("、") || "待生成"}</dd>
        </div>
        <div>
          <dt>时间范围</dt>
          <dd>{timeRange}</dd>
        </div>
        <div>
          <dt>数据刷新</dt>
          <dd>
            <Clock3 size={14} />
            {metadata ? formatDateTime(metadata.refreshed_at) : "待返回"}
          </dd>
        </div>
        <div>
          <dt>数据保护</dt>
          <dd>
            <ShieldCheck size={14} />
            {metadata?.masked_output_ids.length
              ? `${metadata.masked_output_ids.length} 个字段已脱敏`
              : "未检测到脱敏字段"}
          </dd>
        </div>
      </dl>
      {metadata?.export_allowed ? (
        <button className="secondary-command" type="button" onClick={onExport} disabled={busy}>
          <Download size={16} />
          导出 CSV
        </button>
      ) : null}
    </section>
  );
}

function failureMessage(errorCode: string, reasonCodes: string[] = []): string {
  const reasonMessages: Record<string, string> = {
    ASSET_UNAVAILABLE: "问题引用的指标或维度不在当前账号的授权语义目录中。",
    DIMENSION_NOT_AUTHORIZED:
      "当前账号的角色或数据密级无权访问问题中请求的分析维度。请改用已授权维度，或联系管理员申请权限。",
    DOMAIN_REQUIRED: "问题缺少可确定的数据业务域，请补充业务范围。",
    FILTER_TYPE_INVALID: "筛选值或筛选操作与字段类型不匹配。",
    JOIN_PATH_UNAVAILABLE: "所选指标和维度之间不存在已授权的关联路径。",
    LIMIT_EXCEEDS_POLICY: "请求的返回行数超过当前账号的策略上限。",
    METRIC_NOT_AUTHORIZED:
      "当前账号的角色或数据密级无权访问问题中请求的指标。请改用已授权指标，或联系管理员申请权限。",
    TIME_RANGE_INVALID: "查询时间范围无效，请确认开始日期、结束日期和时区。",
    TIME_RANGE_REQUIRED: "该指标必须指定明确的查询时间范围。",
  };
  const reasonMessage = [
    ...new Set(reasonCodes.map((reason) => reasonMessages[reason]).filter(Boolean)),
  ].join(" ");
  if (reasonMessage) {
    return reasonMessage;
  }
  const messages: Record<string, string> = {
    DATASOURCE_ERROR: "数据源暂时不可用，查询没有返回结果。",
    INTERNAL_ERROR: "服务未能完成受控查询。",
    MODEL_ERROR: "模型未能生成有效的结构化查询。",
    QUERY_CANCELLED: "查询已由用户或连接生命周期取消。",
    QUERY_IR_INVALID: "结构化查询没有通过确定性校验。",
    QUERY_RATE_LIMITED: "查询并发已达到当前环境上限。",
    QUERY_RESULT_LIMIT_EXCEEDED: "结果规模超过数据安全上限。",
    QUERY_TIMEOUT: "查询超过了允许的执行时间。",
    RESOURCE_NOT_FOUND: "所需语义目录不存在或当前身份不可见。",
    SQL_POLICY_REJECTED: "查询没有通过 SQL AST 安全策略。",
  };
  return messages[errorCode] ?? "请求被受控链路终止。";
}

function formatDateTime(value: string): string {
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? "未知" : date.toLocaleString("zh-CN", { hour12: false });
}
