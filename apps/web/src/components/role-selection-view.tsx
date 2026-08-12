"use client";

import { BarChart3, Database, ShieldCheck, UserCog } from "lucide-react";
import { useState } from "react";
import type { DevelopmentSessionRequest } from "@/lib/types";

type DevelopmentRole = DevelopmentSessionRequest["role"];

interface RoleSelectionViewProps {
  busy: boolean;
  error: string | null;
  onSelect(role: DevelopmentRole): Promise<void>;
}

const ROLES: Array<{ value: DevelopmentRole; label: string; detail: string }> = [
  { value: "SALES_ANALYST", label: "销售分析师", detail: "华东区域，只读分析" },
  { value: "REGION_MANAGER", label: "区域经理", detail: "华南区域，可导出结果" },
  { value: "DATA_ADMIN", label: "数据管理员", detail: "全局治理与审计权限" },
];

export function RoleSelectionView({ busy, error, onSelect }: RoleSelectionViewProps) {
  const [role, setRole] = useState<DevelopmentRole>("SALES_ANALYST");

  return (
    <main className="login-shell">
      <section className="login-panel" aria-labelledby="role-selection-title">
        <header className="login-brand">
          <span className="brand-mark" aria-hidden="true">
            <Database size={20} />
          </span>
          <div>
            <strong>HuaweiDB</strong>
            <span>企业智能问数</span>
          </div>
        </header>

        <div className="login-heading">
          <span className="login-security-icon" aria-hidden="true">
            <ShieldCheck size={22} />
          </span>
          <h1 id="role-selection-title">选择本次会话角色</h1>
          <p>角色对应的组织、区域和数据权限由服务端固定配置</p>
        </div>

        <div className="role-options" role="radiogroup" aria-label="本次会话角色">
          {ROLES.map((option) => (
            <label className="role-option" key={option.value}>
              <input
                type="radio"
                name="role"
                value={option.value}
                checked={role === option.value}
                onChange={() => setRole(option.value)}
                disabled={busy}
              />
              {option.value === "SALES_ANALYST" ? (
                <BarChart3 size={18} aria-hidden="true" />
              ) : (
                <UserCog size={18} aria-hidden="true" />
              )}
              <span>
                <strong>{option.label}</strong>
                <small>{option.detail}</small>
              </span>
            </label>
          ))}

          {error ? (
            <p className="form-error" role="alert">
              {error}
            </p>
          ) : null}

          <button
            className="primary-command login-command"
            type="button"
            disabled={busy}
            onClick={() => onSelect(role)}
          >
            <ShieldCheck size={17} />
            {busy ? "正在建立会话" : "进入工作台"}
          </button>
        </div>

        <footer className="login-footer">
          <ShieldCheck size={15} />
          <span>组织属性与数据权限由服务端判定</span>
        </footer>
      </section>
    </main>
  );
}
