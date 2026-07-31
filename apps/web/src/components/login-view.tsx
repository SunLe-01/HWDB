"use client";

import { Database, LockKeyhole, LogIn, ShieldCheck, UserRound } from "lucide-react";
import type { FormEvent } from "react";
import { useState } from "react";

interface LoginViewProps {
  busy: boolean;
  error: string | null;
  onLogin(username: string, password: string): Promise<void>;
}

export function LoginView({ busy, error, onLogin }: LoginViewProps) {
  const [username, setUsername] = useState("east_sales_analyst");
  const [password, setPassword] = useState("");

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (username.trim().length === 0 || password.length === 0 || busy) {
      return;
    }
    await onLogin(username.trim(), password);
  };

  return (
    <main className="login-shell">
      <section className="login-panel" aria-labelledby="login-title">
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
          <h1 id="login-title">开发环境登录</h1>
          <p>使用本地模拟组织身份进入受控问数工作台</p>
        </div>

        <form className="login-form" onSubmit={submit}>
          <label htmlFor="username">用户名</label>
          <div className="input-with-icon">
            <UserRound size={17} aria-hidden="true" />
            <input
              id="username"
              name="username"
              autoComplete="username"
              maxLength={128}
              value={username}
              onChange={(event) => setUsername(event.target.value)}
              disabled={busy}
            />
          </div>

          <label htmlFor="password">密码</label>
          <div className="input-with-icon">
            <LockKeyhole size={17} aria-hidden="true" />
            <input
              id="password"
              name="password"
              type="password"
              autoComplete="current-password"
              maxLength={256}
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              disabled={busy}
            />
          </div>

          {error ? (
            <p className="form-error" role="alert">
              {error}
            </p>
          ) : null}

          <button className="primary-command login-command" type="submit" disabled={busy}>
            <LogIn size={17} />
            {busy ? "正在验证" : "登录"}
          </button>
        </form>

        <footer className="login-footer">
          <ShieldCheck size={15} />
          <span>组织属性与数据权限由服务端判定</span>
        </footer>
      </section>
    </main>
  );
}
