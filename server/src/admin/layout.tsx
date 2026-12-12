/** @jsxImportSource hono/jsx */
import type { Child } from "hono/jsx";
import pkg from "../../package.json" with { type: "json" };
import type { User } from "../auth/users.ts";

const CSS = `
:root { color-scheme: light dark; --accent: #7c4dff; --bg: #fafafa; --fg: #1d1b20; --card: #fff; --muted: #6b6b76; --border: #e3e1ea; }
@media (prefers-color-scheme: dark) { :root { --bg: #141218; --fg: #e6e0e9; --card: #1d1b20; --muted: #a5a0ad; --border: #36343b; } }
* { box-sizing: border-box; }
body { margin: 0; font: 15px/1.5 system-ui, sans-serif; background: var(--bg); color: var(--fg); }
header { display: flex; align-items: center; gap: 24px; padding: 12px 24px; background: var(--card); border-bottom: 1px solid var(--border); }
header .brand { font-weight: 700; font-size: 18px; color: var(--accent); text-decoration: none; }
header nav { display: flex; gap: 16px; flex: 1; }
header a { color: inherit; text-decoration: none; }
main { max-width: 1100px; margin: 24px auto; padding: 0 24px; }
.card { background: var(--card); border: 1px solid var(--border); border-radius: 12px; padding: 16px 20px; margin-bottom: 16px; }
.stats { display: grid; grid-template-columns: repeat(auto-fill, minmax(160px, 1fr)); gap: 12px; }
.stat b { display: block; font-size: 24px; }
.stat span { color: var(--muted); }
table { width: 100%; border-collapse: collapse; }
th, td { text-align: left; padding: 8px; border-bottom: 1px solid var(--border); vertical-align: middle; }
th { color: var(--muted); font-weight: 500; }
input, select, button { font: inherit; padding: 6px 10px; border-radius: 8px; border: 1px solid var(--border); background: var(--bg); color: inherit; }
button { background: var(--accent); color: #fff; border: none; cursor: pointer; }
button.secondary { background: transparent; color: inherit; border: 1px solid var(--border); }
button.danger { background: #c62828; }
form.inline { display: inline-flex; gap: 6px; align-items: center; margin: 0; }
.row { display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
.grid-form { display: grid; grid-template-columns: 160px 1fr; gap: 10px 16px; align-items: center; max-width: 640px; }
.flash { padding: 10px 14px; border-radius: 8px; margin-bottom: 16px; }
.flash.ok { background: #2e7d3226; border: 1px solid #2e7d32; }
.flash.err { background: #c6282826; border: 1px solid #c62828; }
.muted { color: var(--muted); }
.crumbs a { color: var(--accent); }
img.cover { width: 40px; height: 40px; border-radius: 6px; object-fit: cover; background: var(--border); }
.login { max-width: 360px; margin: 12vh auto; }
.login input { width: 100%; margin-bottom: 10px; }
progress { display: block; width: 100%; height: 6px; margin-top: 6px; accent-color: var(--accent); }
`;

/**
 * Mantém atualizados os blocos marcados com data-live (tarefas da biblioteca, fila de downloads): o
 * servidor manda o HTML novo pelo WebSocket /admin/events sempre que algo muda. Reconecta sozinho.
 */
const LIVE_SCRIPT = `
for (const el of document.querySelectorAll("[data-live]")) {
  let wait = 1000;
  const connect = () => {
    const ws = new WebSocket((location.protocol === "https:" ? "wss://" : "ws://") + location.host + "/admin/events?" + el.dataset.live);
    ws.onopen = () => { wait = 1000; };
    ws.onmessage = (e) => { const m = JSON.parse(e.data); if (typeof m.html === "string") el.innerHTML = m.html; };
    ws.onclose = () => { setTimeout(connect, wait); wait = Math.min(wait * 2, 30000); };
  };
  connect();
}
`;

export function Page(props: { title: string; user?: User; flash?: { ok?: string; err?: string }; children?: Child }) {
  return (
    <html lang="pt-BR">
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1" />
        <title>{props.title} · Musika</title>
        <style>{CSS}</style>
      </head>
      <body>
        {props.user && (
          <header>
            <a class="brand" href="/admin">
              Musika
            </a>
            <nav>
              <a href="/admin">Painel</a>
              <a href="/admin/library">Arquivos</a>
              <a href="/admin/tracks">Músicas</a>
              <a href="/admin/downloads">Downloads</a>
              <a href="/admin/users">Usuários</a>
            </nav>
            <span class="muted">{props.user.username}</span>
            <form class="inline" method="post" action="/admin/logout">
              <button class="secondary" type="submit">
                Sair
              </button>
            </form>
          </header>
        )}
        <main>
          {props.flash?.ok && <div class="flash ok">{props.flash.ok}</div>}
          {props.flash?.err && <div class="flash err">{props.flash.err}</div>}
          {props.children}
          <p class="muted" style="text-align:center;margin-top:24px">
            Musika {pkg.version}
          </p>
        </main>
        {props.user && <script dangerouslySetInnerHTML={{ __html: LIVE_SCRIPT }} />}
      </body>
    </html>
  );
}

export function formatDuration(seconds: number): string {
  const s = Math.round(seconds);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const sec = s % 60;
  return h > 0 ? `${h}h ${String(m).padStart(2, "0")}min` : `${m}:${String(sec).padStart(2, "0")}`;
}

export function formatBytes(bytes: number): string {
  const units = ["B", "KB", "MB", "GB", "TB"];
  let v = bytes;
  let i = 0;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i++;
  }
  return `${v.toFixed(i === 0 ? 0 : 1)} ${units[i]}`;
}

export const confirmSubmit = (msg: string) => `return confirm(${JSON.stringify(msg)})`;
