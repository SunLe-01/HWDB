"use client";

import { CircleHelp, Send } from "lucide-react";
import { useMemo, useState } from "react";
import type { ClarificationQuestion, QuerySession } from "@/lib/types";

interface ClarificationPanelProps {
  session: QuerySession;
  busy: boolean;
  onSubmit(answers: Array<{ question_id: string; value: string }>): Promise<void>;
}

const QUESTION_LABELS: Record<string, string> = {
  METRIC_AMBIGUITY: "请选择本次查询使用的指标口径",
  MISSING_TIME_RANGE: "请补充需要分析的时间范围",
  MULTIPLE_DOMAINS: "请选择问题所属的数据主题",
  SCHEMA_CONTEXT_UNAVAILABLE: "请补充更具体的业务对象或字段信息",
  SEMANTIC_VERSION_AMBIGUITY: "请选择需要使用的语义版本",
};

export function ClarificationPanel({ session, busy, onSubmit }: ClarificationPanelProps) {
  const questions = useMemo<ClarificationQuestion[]>(
    () => session.validation?.clarification?.questions ?? [],
    [session.validation],
  );
  const [answers, setAnswers] = useState<Record<string, string>>({});
  const complete = questions.every((question) => (answers[question.clarification_id] ?? "").trim());

  const submit = async () => {
    if (!complete || busy) {
      return;
    }
    await onSubmit(
      questions.map((question) => ({
        question_id: question.clarification_id,
        value: answers[question.clarification_id].trim(),
      })),
    );
  };

  return (
    <section className="clarification-panel" aria-labelledby="clarification-heading">
      <header>
        <CircleHelp size={20} />
        <div>
          <h2 id="clarification-heading">需要补充信息</h2>
          <p>系统检测到多个合理解释，确认后会从 Query IR 重新执行受控链路。</p>
        </div>
      </header>
      <div className="clarification-fields">
        {questions.map((question, index) => {
          const label = QUESTION_LABELS[question.type] ?? "请确认本次查询的业务含义";
          const controlId = `clarification-${index}`;
          return (
            <label key={question.clarification_id} htmlFor={controlId}>
              <span>{label}</span>
              {question.candidate_ids.length > 0 ? (
                <select
                  id={controlId}
                  value={answers[question.clarification_id] ?? ""}
                  onChange={(event) =>
                    setAnswers((current) => ({
                      ...current,
                      [question.clarification_id]: event.target.value,
                    }))
                  }
                  disabled={busy}
                >
                  <option value="">请选择</option>
                  {question.candidate_ids.map((candidate: string) => (
                    <option key={candidate} value={candidate}>
                      {candidate}
                    </option>
                  ))}
                </select>
              ) : (
                <input
                  id={controlId}
                  value={answers[question.clarification_id] ?? ""}
                  maxLength={500}
                  placeholder="输入补充信息"
                  onChange={(event) =>
                    setAnswers((current) => ({
                      ...current,
                      [question.clarification_id]: event.target.value,
                    }))
                  }
                  disabled={busy}
                />
              )}
            </label>
          );
        })}
      </div>
      <button
        className="primary-command"
        type="button"
        onClick={submit}
        disabled={!complete || busy}
      >
        <Send size={16} />
        {busy ? "正在提交" : "提交澄清"}
      </button>
    </section>
  );
}
