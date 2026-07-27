import { BarChart3, Database, History, MessageSquarePlus, Send, ShieldCheck } from "lucide-react";

export default function Home() {
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true">
            <Database size={18} />
          </span>
          <span>HuaweiDB</span>
        </div>

        <button className="new-query" type="button" disabled>
          <MessageSquarePlus size={17} />
          新建问数
        </button>

        <nav className="sidebar-nav" aria-label="主导航">
          <div className="nav-label">工作区</div>
          <button className="nav-item active" type="button">
            <BarChart3 size={17} />
            <span>智能问数</span>
          </button>
          <button className="nav-item" type="button" disabled>
            <History size={17} />
            <span>最近会话</span>
          </button>
        </nav>

        <div className="sidebar-footer">
          <ShieldCheck size={16} />
          <span>受控查询</span>
        </div>
      </aside>

      <main className="workspace">
        <header className="topbar">
          <div>
            <h1>智能问数</h1>
            <p>零售分析工作区</p>
          </div>
          <span className="environment-status">
            <span aria-hidden="true" />
            本地环境
          </span>
        </header>

        <section className="conversation" aria-label="问数会话">
          <div className="empty-state">
            <span className="empty-icon" aria-hidden="true">
              <BarChart3 size={26} />
            </span>
            <h2>暂无会话</h2>
            <p>连接问数服务后，可以在这里查看数据结果与指标口径。</p>
          </div>

          <div className="composer">
            <label htmlFor="query-input">数据问题</label>
            <div className="composer-row">
              <input id="query-input" type="text" placeholder="输入你想了解的数据问题" disabled />
              <button type="button" aria-label="发送问题" title="发送问题" disabled>
                <Send size={18} />
              </button>
            </div>
          </div>
        </section>
      </main>
    </div>
  );
}
