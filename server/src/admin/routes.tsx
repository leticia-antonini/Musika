/** @jsxImportSource hono/jsx */
import { stat } from "node:fs/promises";
import { type Context, Hono } from "hono";
import { bodyLimit } from "hono/body-limit";
import { deleteCookie, getCookie, setCookie } from "hono/cookie";
import { csrf } from "hono/csrf";
import { clientIp, tooManyAttempts } from "../auth/ratelimit.ts";
import { createSession, deleteSession, resolveSession } from "../auth/sessions.ts";
import { createUser, deleteUser, listUsers, type Role, setPassword, setRole, verifyPassword } from "../auth/users.ts";
import { DOWNLOAD_KINDS, type DownloadKind, type DownloadSearchResult } from "../downloader.ts";
import { type AppEnv, type Deps, forbidden, notFound } from "../http.ts";
import * as catalog from "../library/catalog.ts";
import { createFolder, deletePath, listFolder, movePath, saveUploads } from "../library/files.ts";
import { COVER_ID_RE } from "../library/library.ts";
import type { LyricsJob } from "../library/lrclib.ts";
import { readLyrics } from "../library/lyrics.ts";
import { audioMime, normalizeRel, parentOf, toAbsolute } from "../library/paths.ts";
import { OPUS_BITRATE, type TranscodeStatus } from "../library/transcode.ts";
import { upgradeWebSocket } from "../ws.ts";
import { confirmSubmit, formatBytes, formatDuration, Page } from "./layout.tsx";

const COOKIE = "musika_admin";

const TRANSCODE_LABELS: Record<TranscodeStatus, string> = {
  queued: "Na fila",
  running: "Convertendo",
  completed: "Concluída",
  completed_with_errors: "Concluída com erros",
  failed: "Falhou",
};

const LYRICS_LABELS: Record<LyricsJob["status"], string> = {
  queued: "Na fila",
  running: "Buscando",
  completed: "Concluída",
  completed_with_errors: "Concluída com erros",
  failed: "Falhou",
};

/**
 * Painel admin renderizado no servidor (hono/jsx), montado em /admin.
 * Só contas com papel "admin" entram. Sessão por cookie HttpOnly; formulários protegidos por
 * verificação de Origin (middleware csrf). Mensagens de retorno vão em ?ok= / ?err= no redirect.
 */
export function adminRoutes({
  db,
  library,
  config,
  downloader,
  transcoder,
  lyrics,
  organizer,
  regrouper,
  covers,
  upgrader,
  translator,
  analyzer,
  loginLimiter,
  events,
  stats,
}: Deps) {
  const admin = new Hono<AppEnv>();
  admin.use("*", csrf());

  const flash = (c: Context) => ({ ok: c.req.query("ok"), err: c.req.query("err") });
  const back = (c: Context, path: string, kind: "ok" | "err", msg: string) => {
    const url = new URL(path, "http://x");
    url.searchParams.set(kind, msg);
    return c.redirect(url.pathname + url.search, 303);
  };
  const errMsg = (e: unknown) => (e instanceof Error ? e.message : String(e));

  /** Barra de progresso de uma tarefa rodando. */
  const Bar = ({ job }: { job: { status: string; total: number; done: number } }) =>
    job.status === "running" && job.total > 0 ? <progress max={job.total} value={job.done} /> : null;

  /** Tarefas da biblioteca (organizar, capas, 320, letras, tradução, Opus); redesenhadas ao vivo pelo /admin/events. */
  const LibraryJobs = ({ path }: { path: string }) => (
    <>
      {!path && organizer.list().length > 0 && (
        <div class="card">
          <h2>Organização das pastas</h2>
          <table>
            <tbody>
              {organizer.list().map((job) => (
                <tr>
                  <td>{TRANSCODE_LABELS[job.status].replace("Convertendo", "Organizando")}</td>
                  <td>
                    {job.done}/{job.total} · {job.moved} movida(s)
                    {job.failed ? ` · ${job.failed} com erro` : ""}
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {translator.listJobs().length > 0 && (
        <div class="card">
          <h2>Tradução das letras</h2>
          <table>
            <tbody>
              {translator.listJobs().map((job) => (
                <tr>
                  <td>{TRANSCODE_LABELS[job.status].replace("Convertendo", "Traduzindo")}</td>
                  <td>
                    <a href={libraryAt(job.path)}>{job.path || "Biblioteca"}</a>
                    <div class="muted">
                      {job.done}/{job.total} música(s) · {job.translated} traduzida(s) · {job.skipped} sem letra ou já
                      traduzida(s)
                      {job.failed ? ` · ${job.failed} com erro` : ""}
                    </div>
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {!path && analyzer.list().length > 0 && (
        <div class="card">
          <h2>Análise do áudio</h2>
          <table>
            <tbody>
              {analyzer.list().map((job) => (
                <tr>
                  <td>{TRANSCODE_LABELS[job.status].replace("Convertendo", "Analisando")}</td>
                  <td>
                    {job.auto ? "Músicas novas" : "Biblioteca"}
                    <div class="muted">
                      {job.done}/{job.total} música(s) · {job.analyzed} analisada(s)
                      {job.failed ? ` · ${job.failed} com erro` : ""}
                    </div>
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {!path && regrouper.list().length > 0 && (
        <div class="card">
          <h2>Reagrupar álbuns pelas pastas</h2>
          <table>
            <tbody>
              {regrouper.list().map((job) => (
                <tr>
                  <td>{TRANSCODE_LABELS[job.status].replace("Convertendo", "Reagrupando")}</td>
                  <td>
                    {job.mergedFolders > 0 && `${job.mergedFolders} pasta(s) juntada(s) · `}
                    {job.duplicates > 0 && `${job.duplicates} música(s) repetida(s) com " (1)" · `}
                    {job.done}/{job.total} faixa(s) · {job.moved} de volta ao álbum
                    {job.failed ? ` · ${job.failed} com erro` : ""}
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {!path && covers.list().length > 0 && (
        <div class="card">
          <h2>Correção de capas (Deezer)</h2>
          <table>
            <tbody>
              {covers.list().map((job) => (
                <tr>
                  <td>{TRANSCODE_LABELS[job.status].replace("Convertendo", "Buscando")}</td>
                  <td>
                    {job.done}/{job.total} álbum(ns) · {job.found} corrigido(s) · {job.notFound} não encontrado(s)
                    {job.failed ? ` · ${job.failed} com erro` : ""}
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {upgrader.list().length > 0 && (
        <div class="card">
          <h2>Baixar de novo em 320</h2>
          <table>
            <tbody>
              {upgrader.list().map((job) => (
                <tr>
                  <td>{TRANSCODE_LABELS[job.status].replace("Convertendo", "Baixando")}</td>
                  <td>
                    <a href={libraryAt(job.path)}>{job.path || "Biblioteca"}</a>
                    <div class="muted">
                      {job.done}/{job.total} · {job.upgraded} trocada(s) · {job.notFound} não encontrada(s) no Deezer
                      {job.failed ? ` · ${job.failed} com erro` : ""}
                    </div>
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {lyrics.list().length > 0 && (
        <div class="card">
          <h2>Busca de letras (LRCLIB)</h2>
          <table>
            <tbody>
              {lyrics.list().map((job) => (
                <tr>
                  <td>{LYRICS_LABELS[job.status]}</td>
                  <td>
                    {job.path || "Biblioteca"}
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td class="muted">
                    {job.done}/{job.total} · {job.found} encontrada(s)
                    {job.notFound ? ` · ${job.notFound} sem letra` : ""}
                    {job.failed ? ` · ${job.failed} com erro` : ""}
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {transcoder.list().length > 0 && (
        <div class="card">
          <h2>Conversões para Opus</h2>
          <table>
            <tbody>
              {transcoder.list().map((job) => (
                <tr>
                  <td>{TRANSCODE_LABELS[job.status]}</td>
                  <td>
                    {job.path || "Biblioteca"}
                    {job.current && <div class="muted">{job.current}</div>}
                    <Bar job={job} />
                  </td>
                  <td class="muted">
                    {job.done}/{job.total}
                    {job.failed ? ` · ${job.failed} com erro` : ""}
                  </td>
                  <td>{job.error ?? ""}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  );

  /** Fila de downloads; redesenhada ao vivo pelo /admin/events. */
  /** Números do painel; redesenhados ao vivo enquanto alguma tarefa muda (letras, traduções, capas). */
  const Overview = async () => {
    const s = await stats.overview();
    const pct = (n: number, of: number) => (of > 0 ? ` (${Math.round((n * 100) / of)}%)` : "");
    const stat = (value: string | number, label: string) => (
      <div class="stat">
        <b>{value}</b>
        <span>{label}</span>
      </div>
    );
    return (
      <>
        <div class="card stats">
          {stat(s.tracks, "músicas")}
          {stat(s.albums, "álbuns")}
          {stat(s.artists, "artistas")}
          {stat(formatDuration(s.duration), "de áudio")}
          {stat(formatBytes(s.size), "em disco")}
          {stat(s.users, "contas")}
        </div>
        <div class="card">
          <h3>Letras</h3>
          <div class="stats">
            {stat(s.lyrics.with, `com letra${pct(s.lyrics.with, s.tracks)}`)}
            {stat(s.lyrics.synced, "sincronizadas")}
            {stat(s.lyrics.without, "sem letra")}
            {stat(s.lyrics.translated, "traduzidas")}
            {stat(s.lyrics.portuguese, "já em português")}
            {stat(s.lyrics.untranslated, "falta traduzir")}
          </div>
        </div>
        <div class="card">
          <h3>Arquivos</h3>
          <div class="stats">
            {stat(s.lowQuality, "abaixo de 320 kbps")}
            {stat(s.withoutCover, "sem capa")}
            {s.formats.map((f) => stat(f.count, f.format))}
          </div>
        </div>
      </>
    );
  };

  const DownloadQueue = () => (
    <div class="card">
      <h2>Fila</h2>
      <table>
        <thead>
          <tr>
            <th>Status</th>
            <th>Item</th>
            <th>Data</th>
            <th>Erro</th>
          </tr>
        </thead>
        <tbody>
          {downloader.list().map((job) => (
            <tr>
              <td>
                {job.status}
                {job.status === "downloading" ? ` · ${job.progress}%` : ""}
                {job.status === "downloading" && <progress max={100} value={job.progress} />}
              </td>
              <td>
                {job.currentTrack ?? job.title}
                <div class="muted">{KIND_LABELS[job.type]}</div>
              </td>
              <td>{new Date(job.createdAt).toLocaleString("pt-BR")}</td>
              <td>{job.error ?? ""}</td>
            </tr>
          ))}
          {downloader.list().length === 0 && (
            <tr>
              <td colspan={5} class="muted">
                Nenhum download.
              </td>
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );

  admin.get("/login", (c) =>
    c.html(
      <Page title="Entrar" flash={flash(c)}>
        <form class="card login" method="post" action="/admin/login">
          <h2>Musika · Admin</h2>
          <input name="username" placeholder="Usuário" autocomplete="username" required />
          <input name="password" type="password" placeholder="Senha" autocomplete="current-password" required />
          <button type="submit">Entrar</button>
        </form>
      </Page>,
    ),
  );

  admin.post("/login", async (c) => {
    const body = await c.req.parseBody();
    const username = String(body.username ?? "");
    const ip = clientIp(c, config.trustProxy);
    const wait = loginLimiter.retryAfter(ip, username);
    if (wait > 0) return back(c, "/admin/login", "err", tooManyAttempts(wait));
    const user = await verifyPassword(db, username, String(body.password ?? ""));
    if (!user) {
      loginLimiter.fail(ip, username);
      return back(c, "/admin/login", "err", "Usuário ou senha incorretos.");
    }
    loginLimiter.succeed(ip, username);
    if (user.role !== "admin") return back(c, "/admin/login", "err", "Esta conta não é de administrador.");
    const token = createSession(db, user.id, "admin");
    setCookie(c, COOKIE, token, {
      path: "/admin",
      httpOnly: true,
      sameSite: "Lax",
      secure:
        new URL(c.req.url).protocol === "https:" ||
        (config.trustProxy && c.req.header("x-forwarded-proto")?.split(",")[0]?.trim() === "https"),
      maxAge: 7 * 24 * 3600,
    });
    return c.redirect("/admin", 303);
  });

  admin.use("*", async (c, next) => {
    const token = getCookie(c, COOKIE);
    const user = token ? resolveSession(db, token, "admin") : null;
    if (user?.role !== "admin") return c.redirect("/admin/login", 303);
    c.set("user", user);
    c.set("token", token as string);
    await next();
  });

  // Tarefas da página aberta, redesenhadas no servidor e mandadas ao vivo (o script está em layout.tsx).
  admin.get("/events", (c) => {
    // O cookie vai em qualquer WebSocket para cá, até de outro site: só a própria página pode abrir.
    const origin = c.req.header("origin");
    if (!origin || URL.parse(origin)?.host !== new URL(c.req.url).host) forbidden("Origem não permitida.");
    const view = c.req.query("view");
    const path = normalizeRel(c.req.query("path") ?? "");
    const render =
      view === "overview"
        ? () => <Overview />
        : view === "downloads"
          ? () => <DownloadQueue />
          : view === "library"
            ? () => <LibraryJobs path={path} />
            : notFound();
    return upgradeWebSocket(c, (send) => {
      let last: string | undefined;
      return events.subscribe(async () => {
        try {
          const html = String(await render().toString());
          if (html === last) return;
          last = html;
          send(JSON.stringify({ html }));
        } catch (error) {
          console.error("Falha ao redesenhar as tarefas:", error);
        }
      });
    });
  });

  admin.post("/logout", (c) => {
    deleteSession(db, c.get("token"));
    deleteCookie(c, COOKIE, { path: "/admin" });
    return c.redirect("/admin/login", 303);
  });

  // Painel
  admin.get("/", (c) => {
    const last = library.lastScan;
    return c.html(
      <Page title="Painel" user={c.get("user")} flash={flash(c)}>
        <div data-live="view=overview">
          <Overview />
        </div>
        <div class="card">
          <h3>Biblioteca</h3>
          <p class="muted">
            Pasta: <code>{library.root}</code>
          </p>
          {last ? (
            <p>
              Última varredura: {new Date(last.finishedAt).toLocaleString("pt-BR")} · {last.added} novas, {last.updated}{" "}
              atualizadas, {last.removed} removidas, {last.errors.length} erros
            </p>
          ) : (
            <p class="muted">Nenhuma varredura desde que o servidor iniciou.</p>
          )}
          {library.lastScanError && (
            <p class="flash err">
              Varredura de {new Date(library.lastScanError.at).toLocaleString("pt-BR")} falhou:{" "}
              {library.lastScanError.message}
            </p>
          )}
          {last && last.errors.length > 0 && (
            <ul>
              {last.errors.slice(0, 20).map((e) => (
                <li>
                  <code>{e.path}</code>: {e.error}
                </li>
              ))}
            </ul>
          )}
          <form method="post" action="/admin/scan">
            <button type="submit" disabled={library.scanning}>
              {library.scanning ? "Varredura em andamento…" : "Varrer biblioteca agora"}
            </button>
          </form>
        </div>
      </Page>,
    );
  });

  admin.post("/scan", async (c) => {
    let r: Awaited<ReturnType<typeof library.scan>>;
    try {
      r = await library.scan();
    } catch (e) {
      return back(c, "/admin", "err", errMsg(e));
    }
    return back(
      c,
      "/admin",
      r.errors.length ? "err" : "ok",
      `Varredura concluída: ${r.added} novas, ${r.updated} atualizadas, ${r.removed} removidas, ${r.errors.length} erros.`,
    );
  });

  // Arquivos e pastas
  admin.get("/library", async (c) => {
    let path: string;
    let entries: Awaited<ReturnType<typeof listFolder>>;
    try {
      path = normalizeRel(c.req.query("path") ?? "");
      entries = await listFolder(library, path);
    } catch (e) {
      return back(c, "/admin/library", "err", errMsg(e));
    }
    const parts = path ? path.split("/") : [];
    const here = (p: string) => `/admin/library?path=${encodeURIComponent(p)}`;
    return c.html(
      <Page title="Arquivos" user={c.get("user")} flash={flash(c)}>
        <div class="card crumbs">
          <a href={here("")}>Biblioteca</a>
          {parts.map((part, i) => (
            <>
              {" / "}
              <a href={here(parts.slice(0, i + 1).join("/"))}>{part}</a>
            </>
          ))}
        </div>
        <div class="card row">
          <form class="inline" method="post" action="/admin/library/folder">
            <input type="hidden" name="parent" value={path} />
            <input name="name" placeholder="Nova pasta" required />
            <button type="submit">Criar pasta</button>
          </form>
          <form class="inline" method="post" action="/admin/library/upload" enctype="multipart/form-data">
            <input type="hidden" name="folder" value={path} />
            <input type="file" name="files" multiple accept="audio/*,.lrc" required />
            <button type="submit">Enviar músicas e letras</button>
          </form>
          {transcoder.available && (
            <form
              class="inline"
              method="post"
              action="/admin/library/transcode"
              onsubmit={confirmSubmit(
                `Converter para Opus ${OPUS_BITRATE} kbps todas as músicas ${path ? "desta pasta" : "da biblioteca"}? Os arquivos originais serão apagados.`,
              )}
            >
              <input type="hidden" name="path" value={path} />
              <button class="secondary" type="submit">
                Converter {path ? "pasta" : "tudo"} para Opus
              </button>
            </form>
          )}
          {!path && (
            <form
              class="inline"
              method="post"
              action="/admin/library/organize"
              onsubmit={confirmSubmit(
                "Mover todas as músicas para Artista/Álbum/NN - Título? Playlists, favoritos, letras e capas continuam valendo. Pastas que ficarem vazias serão apagadas.",
              )}
            >
              <button class="secondary" type="submit" title="Usa os metadados de cada música, como os downloads">
                Organizar pastas
              </button>
            </form>
          )}
          {!path && (
            <form
              class="inline"
              method="post"
              action="/admin/library/covers"
              onsubmit={confirmSubmit(
                "Buscar no Deezer a capa dos álbuns sem capa ou com a mesma capa de outro álbum? Só troca quando acha o mesmo álbum.",
              )}
            >
              <button class="secondary" type="submit" title="Corrige álbuns que pegaram a capa de outro">
                Corrigir capas
              </button>
            </form>
          )}
          {!path && (
            <form
              class="inline"
              method="post"
              action="/admin/library/regroup"
              onsubmit={confirmSubmit(
                'Juntar as pastas que só mudam nas maiúsculas (como "Clube Da Esquina" e "Clube da Esquina") e devolver ao álbum da pasta (Artista/Álbum) as músicas que estão nela mas com as tags de outro álbum? O álbum, o número (do nome do arquivo) e a capa são gravados no arquivo. Músicas editadas no painel ficam como estão.',
              )}
            >
              <button
                class="secondary"
                type="submit"
                title="Junta de volta as músicas que o 'Baixar de novo em 320' tirou do álbum"
              >
                Reagrupar álbuns
              </button>
            </form>
          )}
          {downloader.enabled && transcoder.available && (
            <form
              class="inline"
              method="post"
              action="/admin/library/upgrade"
              onsubmit={confirmSubmit(
                `Baixar de novo do Deezer, em MP3 320 convertido para Opus, as músicas ${path ? "desta pasta" : "da biblioteca"} em menos de 320 kbps (e os Opus de origem desconhecida)? Os arquivos são trocados no lugar; playlists, favoritos e letras continuam valendo.`,
              )}
            >
              <input type="hidden" name="path" value={path} />
              <button
                class="secondary"
                type="submit"
                title="Troca MP3 128 e Opus feitos a partir dele por Opus a partir de MP3 320"
              >
                Baixar de novo em 320 {path ? "(pasta)" : "(tudo)"}
              </button>
            </form>
          )}
          {lyrics.available && (
            <form class="inline" method="post" action="/admin/library/lyrics">
              <input type="hidden" name="path" value={path} />
              <button class="secondary" type="submit" title="Procura no LRCLIB as músicas que ainda não têm letra">
                Buscar letras {path ? "da pasta" : "de tudo"}
              </button>
            </form>
          )}
          {translator.available && (
            <form
              class="inline"
              method="post"
              action="/admin/library/translate"
              onsubmit={confirmSubmit(
                `Traduzir para português as letras ${path ? "desta pasta" : "da biblioteca toda"} que ainda não foram traduzidas? O computador com o Ollama precisa ficar ligado até terminar.`,
              )}
            >
              <input type="hidden" name="path" value={path} />
              <button class="secondary" type="submit" title="Deixa as traduções prontas para o botão Traduzir do app">
                Traduzir letras {path ? "da pasta" : "de tudo"}
              </button>
            </form>
          )}
          {!path && analyzer.available && (
            <form
              class="inline"
              method="post"
              action="/admin/library/analyze"
              onsubmit={confirmSubmit(
                "Analisar o áudio das músicas que ainda não foram analisadas (e tentar de novo as que falharam)? Os humores e as músicas parecidas usam essa análise.",
              )}
            >
              <button
                class="secondary"
                type="submit"
                title="Humores, BPM e músicas parecidas (serviço musika-analyzer)"
              >
                Analisar áudio
              </button>
            </form>
          )}
        </div>
        <div data-live={`view=library&path=${encodeURIComponent(path)}`}>
          <LibraryJobs path={path} />
        </div>
        <div class="card">
          <table>
            <thead>
              <tr>
                <th>Nome</th>
                <th>Tamanho</th>
                <th>Mover / renomear para</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {path && (
                <tr>
                  <td colspan={4}>
                    <a href={here(parentOf(path))}>⬑ ..</a>
                  </td>
                </tr>
              )}
              {entries.map((e) => (
                <tr>
                  <td>
                    {e.type === "folder" ? (
                      <a href={here(e.path)}>📁 {e.name}</a>
                    ) : e.name.toLowerCase().endsWith(".lrc") ? (
                      <span>📝 {e.name}</span>
                    ) : e.trackId ? (
                      <a href={`/admin/tracks/${e.trackId}`}>🎵 {e.name}</a>
                    ) : (
                      <span>
                        🎵 {e.name} <span class="muted">(não indexado)</span>
                      </span>
                    )}
                  </td>
                  <td class="muted">{e.size !== undefined ? formatBytes(e.size) : ""}</td>
                  <td>
                    <form class="inline" method="post" action="/admin/library/move">
                      <input type="hidden" name="from" value={e.path} />
                      <input name="to" value={e.path} size={40} />
                      <button class="secondary" type="submit">
                        Mover
                      </button>
                    </form>
                  </td>
                  <td>
                    <form
                      class="inline"
                      method="post"
                      action="/admin/library/delete"
                      onsubmit={confirmSubmit(`Apagar "${e.name}" do disco? Isso não pode ser desfeito.`)}
                    >
                      <input type="hidden" name="path" value={e.path} />
                      <button class="danger" type="submit">
                        Apagar
                      </button>
                    </form>
                    {transcoder.available &&
                      e.type === "file" &&
                      audioMime(e.name) &&
                      !e.name.toLowerCase().endsWith(".opus") && (
                        <form
                          class="inline"
                          method="post"
                          action="/admin/library/transcode"
                          onsubmit={confirmSubmit(`Converter "${e.name}" para Opus? O original será apagado.`)}
                        >
                          <input type="hidden" name="path" value={e.path} />
                          <button class="secondary" type="submit">
                            Opus
                          </button>
                        </form>
                      )}
                  </td>
                </tr>
              ))}
              {entries.length === 0 && (
                <tr>
                  <td colspan={4} class="muted">
                    Pasta vazia.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </Page>,
    );
  });

  const libraryAt = (p: string) => `/admin/library?path=${encodeURIComponent(p)}`;

  admin.post("/library/folder", async (c) => {
    const body = await c.req.parseBody();
    const parent = String(body.parent ?? "");
    try {
      const created = await createFolder(library, parent, String(body.name ?? ""));
      return back(c, libraryAt(created), "ok", "Pasta criada.");
    } catch (e) {
      return back(c, libraryAt(parent), "err", errMsg(e));
    }
  });

  admin.post("/library/upload", bodyLimit({ maxSize: config.maxUploadBytes }), async (c) => {
    const body = await c.req.parseBody({ all: true });
    const folder = String(body.folder ?? "");
    const raw = body.files;
    const files = (Array.isArray(raw) ? raw : [raw]).filter((f): f is File => f instanceof File && f.size > 0);
    try {
      const r = await saveUploads(library, folder, files);
      const msg = `${r.saved.length} arquivo(s) enviados, ${r.scan.added + r.scan.updated} indexados.`;
      const extra = r.rejected.length ? ` Ignorados (formato não suportado): ${r.rejected.join(", ")}.` : "";
      const errors = r.scan.errors.length ? ` Erros ao ler: ${r.scan.errors.map((e) => e.path).join(", ")}.` : "";
      return back(c, libraryAt(folder), extra || errors ? "err" : "ok", msg + extra + errors);
    } catch (e) {
      return back(c, libraryAt(folder), "err", errMsg(e));
    }
  });

  admin.post("/library/move", async (c) => {
    const body = await c.req.parseBody();
    const from = String(body.from ?? "");
    try {
      const to = await movePath(library, from, String(body.to ?? ""));
      return back(c, libraryAt(parentOf(to)), "ok", "Item movido.");
    } catch (e) {
      return back(c, libraryAt(parentOf(from)), "err", errMsg(e));
    }
  });

  admin.post("/library/transcode", async (c) => {
    const body = await c.req.parseBody();
    const path = String(body.path ?? "");
    let folder = parentOf(path);
    try {
      const job = await transcoder.convert(path);
      if ((await stat(toAbsolute(library.root, job.path))).isDirectory()) folder = job.path;
      return back(c, libraryAt(folder), "ok", "Conversão para Opus adicionada à fila.");
    } catch (e) {
      return back(c, libraryAt(folder), "err", errMsg(e));
    }
  });

  admin.post("/library/organize", (c) => {
    organizer.start();
    return back(c, libraryAt(""), "ok", "Organização das pastas adicionada à fila. O progresso aparece abaixo.");
  });

  admin.post("/library/translate", async (c) => {
    const body = await c.req.parseBody();
    const path = String(body.path ?? "");
    try {
      translator.start(path);
    } catch (error) {
      return back(c, libraryAt(path), "err", error instanceof Error ? error.message : String(error));
    }
    return back(c, libraryAt(path), "ok", "Tradução das letras adicionada à fila. O progresso aparece abaixo.");
  });

  admin.post("/library/analyze", (c) => {
    try {
      analyzer.start();
    } catch (error) {
      return back(c, libraryAt(""), "err", errMsg(error));
    }
    return back(c, libraryAt(""), "ok", "Análise do áudio adicionada à fila. O progresso aparece abaixo.");
  });

  admin.post("/library/regroup", (c) => {
    regrouper.start();
    return back(c, libraryAt(""), "ok", "Reagrupamento dos álbuns adicionado à fila. O progresso aparece abaixo.");
  });

  admin.post("/library/covers", (c) => {
    covers.start();
    return back(c, libraryAt(""), "ok", "Correção de capas adicionada à fila. O progresso aparece abaixo.");
  });

  admin.post("/library/upgrade", async (c) => {
    const body = await c.req.parseBody();
    const path = String(body.path ?? "");
    try {
      upgrader.start(path);
      return back(c, libraryAt(path), "ok", "Adicionado à fila. O progresso aparece abaixo.");
    } catch (e) {
      return back(c, libraryAt(path), "err", errMsg(e));
    }
  });

  admin.post("/library/lyrics", async (c) => {
    const body = await c.req.parseBody();
    const path = String(body.path ?? "");
    try {
      lyrics.fetchMissing(path);
      return back(c, libraryAt(path), "ok", "Busca de letras adicionada à fila.");
    } catch (e) {
      return back(c, libraryAt(path), "err", errMsg(e));
    }
  });

  admin.post("/library/delete", async (c) => {
    const body = await c.req.parseBody();
    const path = String(body.path ?? "");
    try {
      await deletePath(library, path);
      return back(c, libraryAt(parentOf(path)), "ok", "Item apagado.");
    } catch (e) {
      return back(c, libraryAt(parentOf(path)), "err", errMsg(e));
    }
  });

  // Downloads via deemix: busca no Deezer por nome e baixa o item escolhido.
  const KIND_LABELS: Record<DownloadKind, string> = { track: "Música", album: "Álbum", artist: "Artista" };
  const kindParam = (value: unknown) => DOWNLOAD_KINDS.find((kind) => kind === value) as DownloadKind | undefined;
  const downloadsAt = (q: string, type: DownloadKind | undefined) => {
    const params = new URLSearchParams();
    if (q) params.set("q", q);
    if (type) params.set("type", type);
    const query = params.toString();
    return query ? `/admin/downloads?${query}` : "/admin/downloads";
  };

  admin.get("/downloads", async (c) => {
    const q = (c.req.query("q") ?? "").trim().slice(0, 200);
    const type = kindParam(c.req.query("type"));
    let results: DownloadSearchResult[] = [];
    let searchError: string | undefined;
    if (q) {
      try {
        results = await downloader.search(q, type);
      } catch {
        searchError = "Não foi possível buscar no Deezer.";
      }
    }
    const pageFlash = flash(c);
    return c.html(
      <Page title="Downloads" user={c.get("user")} flash={{ ...pageFlash, err: pageFlash.err ?? searchError }}>
        <div class="card">
          <h2>Adicionar música</h2>
          <p class="muted">
            Busque pelo nome de uma música, álbum ou artista no Deezer e escolha o que baixar. Baixar um artista traz a
            discografia inteira. As músicas são baixadas em MP3 320 kbps e convertidas para Opus {OPUS_BITRATE} kbps no
            servidor Musika.
          </p>
          <form class="row" method="get" action="/admin/downloads">
            <input name="q" type="search" value={q} placeholder="Música, álbum ou artista" size={40} required />
            <select name="type">
              <option value="" selected={!type}>
                Tudo
              </option>
              <option value="track" selected={type === "track"}>
                Músicas
              </option>
              <option value="album" selected={type === "album"}>
                Álbuns
              </option>
              <option value="artist" selected={type === "artist"}>
                Artistas
              </option>
            </select>
            <button type="submit">Buscar</button>
          </form>
          {!downloader.enabled && (
            <p class="flash err">
              Configure MUSIKA_DEEMIX_EMAIL e MUSIKA_DEEMIX_PASSWORD, ou MUSIKA_DEEMIX_ARL, no ambiente do servidor.
            </p>
          )}
        </div>
        {q && !searchError && (
          <div class="card">
            <h2>Resultados</h2>
            <table>
              <thead>
                <tr>
                  <th></th>
                  <th>Nome</th>
                  <th>Tipo</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {results.map((item) => (
                  <tr>
                    <td>
                      {item.coverUrl && (
                        <img
                          src={item.coverUrl}
                          alt=""
                          width={48}
                          height={48}
                          loading="lazy"
                          referrerpolicy="no-referrer"
                        />
                      )}
                    </td>
                    <td>
                      <strong>{item.title}</strong>
                      <div class="muted">{item.subtitle}</div>
                    </td>
                    <td>{KIND_LABELS[item.type]}</td>
                    <td>
                      <form method="post" action="/admin/downloads">
                        <input type="hidden" name="type" value={item.type} />
                        <input type="hidden" name="id" value={item.id} />
                        <input type="hidden" name="title" value={item.title} />
                        <input type="hidden" name="q" value={q} />
                        <input type="hidden" name="searchType" value={type ?? ""} />
                        <button type="submit" disabled={!downloader.enabled}>
                          Baixar
                        </button>
                      </form>
                    </td>
                  </tr>
                ))}
                {results.length === 0 && (
                  <tr>
                    <td colspan={4} class="muted">
                      Nada encontrado.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        )}
        <div data-live="view=downloads">
          <DownloadQueue />
        </div>
      </Page>,
    );
  });

  admin.post("/downloads", async (c) => {
    const body = await c.req.parseBody();
    const target = downloadsAt(
      String(body.q ?? "")
        .trim()
        .slice(0, 200),
      kindParam(body.searchType),
    );
    const type = kindParam(body.type);
    try {
      if (!type) throw new Error("Tipo de item inválido.");
      downloader.enqueue({ type, id: String(body.id ?? ""), title: String(body.title ?? "") });
      return back(c, target, "ok", "Download adicionado à fila.");
    } catch (e) {
      return back(c, target, "err", errMsg(e));
    }
  });

  // Músicas e metadados
  admin.get("/tracks", (c) => {
    const q = c.req.query("q")?.trim() ?? "";
    const page = Math.max(Number(c.req.query("page") ?? 1) || 1, 1);
    const tracks = q
      ? catalog.search(db, q, 200).tracks
      : catalog.listTracks(db, { limit: 100, offset: (page - 1) * 100 });
    return c.html(
      <Page title="Músicas" user={c.get("user")} flash={flash(c)}>
        <form class="card row" method="get" action="/admin/tracks">
          <input name="q" value={q} placeholder="Buscar por título, artista ou álbum" size={40} />
          <button type="submit">Buscar</button>
        </form>
        <div class="card">
          <table>
            <thead>
              <tr>
                <th />
                <th>Título</th>
                <th>Artista</th>
                <th>Álbum</th>
                <th>Duração</th>
              </tr>
            </thead>
            <tbody>
              {tracks.map((t) => (
                <tr>
                  <td>{t.coverId ? <img class="cover" src={`/admin/covers/${t.coverId}`} alt="" /> : <span />}</td>
                  <td>
                    <a href={`/admin/tracks/${t.id}`}>{t.title}</a>
                    {t.metadataLocked && <span class="muted"> · editado</span>}
                  </td>
                  <td>{t.artistName}</td>
                  <td>{t.albumTitle}</td>
                  <td class="muted">{formatDuration(t.duration)}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {!q && (
            <div class="row">
              {page > 1 && <a href={`/admin/tracks?page=${page - 1}`}>← Anterior</a>}
              {tracks.length === 100 && <a href={`/admin/tracks?page=${page + 1}`}>Próxima →</a>}
            </div>
          )}
        </div>
      </Page>,
    );
  });

  admin.get("/covers/:coverId", async (c) => {
    const id = c.req.param("coverId");
    if (!COVER_ID_RE.test(id)) return c.notFound();
    const file = Bun.file(`${library.coversDir}/${id}`);
    if (!(await file.exists())) return c.notFound();
    return new Response(file);
  });

  admin.get("/tracks/:id", async (c) => {
    const t = catalog.getTrack(db, Number(c.req.param("id")));
    if (!t) return c.notFound();
    const lyrics = await readLyrics(toAbsolute(library.root, t.path));
    return c.html(
      <Page title={t.title} user={c.get("user")} flash={flash(c)}>
        <div class="card">
          <div class="row">
            {t.coverId && (
              <img class="cover" style="width:96px;height:96px" src={`/admin/covers/${t.coverId}`} alt="" />
            )}
            <div>
              <h2 style="margin:0">{t.title}</h2>
              <p class="muted" style="margin:0">
                <code>{t.path}</code> · {t.mime} · {formatBytes(t.size)} · {formatDuration(t.duration)}
                {t.bitrate ? ` · ${t.bitrate} kbps` : ""}
              </p>
            </div>
          </div>
        </div>
        <form class="card grid-form" method="post" action={`/admin/tracks/${t.id}`}>
          <label for="title">Título</label>
          <input id="title" name="title" value={t.title} required />
          <label for="artist">Artistas</label>
          <input
            id="artist"
            name="artist"
            value={t.artists.map((a) => a.name).join("; ")}
            title="Separe vários artistas com ;"
            placeholder="Artista 1; Artista 2"
            required
          />
          <label for="album">Álbum</label>
          <input id="album" name="album" value={t.albumTitle} required />
          <label for="albumArtist">Artista do álbum</label>
          <input id="albumArtist" name="albumArtist" value={t.albumArtistName} />
          <label for="year">Ano</label>
          <input id="year" name="year" type="number" value={t.year ?? ""} />
          <label for="trackNo">Faixa nº</label>
          <input id="trackNo" name="trackNo" type="number" min="0" value={t.trackNo ?? ""} />
          <label for="discNo">Disco nº</label>
          <input id="discNo" name="discNo" type="number" min="0" value={t.discNo ?? ""} />
          <label for="genre">Gênero</label>
          <input id="genre" name="genre" value={t.genre ?? ""} />
          <span />
          <div class="row">
            <button type="submit">Salvar</button>
            <span class="muted">As tags são gravadas no arquivo quando o formato permite.</span>
          </div>
        </form>
        <div class="card">
          <h3 style="margin-top:0">Letra</h3>
          {lyrics ? (
            <>
              <p class="muted">
                {lyrics.synced ? "Sincronizada" : "Sem marcações de tempo"} · {lyrics.lines.length} linhas
              </p>
              <pre style="max-height:240px;overflow:auto;white-space:pre-wrap;margin:0">
                {lyrics.lines
                  .slice(0, 40)
                  .map((l) => l.text)
                  .join("\n")}
              </pre>
            </>
          ) : (
            <p class="muted" style="margin:0">
              Nenhuma letra. Envie um arquivo <code>.lrc</code> com o mesmo nome da música na mesma pasta.
            </p>
          )}
        </div>
        {t.metadataLocked && (
          <form class="card row" method="post" action={`/admin/tracks/${t.id}/unlock`}>
            <span>Metadados editados manualmente: novas varreduras não os sobrescrevem.</span>
            <button class="secondary" type="submit">
              Reler tags do arquivo
            </button>
          </form>
        )}
      </Page>,
    );
  });

  const numOrNull = (v: unknown) => {
    const s = String(v ?? "").trim();
    if (!s) return null;
    const n = Number(s);
    return Number.isSafeInteger(n) ? n : null;
  };

  admin.post("/tracks/:id", async (c) => {
    const id = Number(c.req.param("id"));
    const b = await c.req.parseBody();
    const text = (k: string) => String(b[k] ?? "").trim();
    try {
      if (!text("title") || !text("artist") || !text("album"))
        throw new Error("Título, artista e álbum são obrigatórios.");
      const r = await library.updateMetadata(id, {
        title: text("title"),
        artist: text("artist"),
        album: text("album"),
        albumArtist: text("albumArtist") || text("artist"),
        year: numOrNull(b.year),
        trackNo: numOrNull(b.trackNo),
        discNo: numOrNull(b.discNo),
        genre: text("genre") || null,
      });
      return back(
        c,
        `/admin/tracks/${id}`,
        "ok",
        r.writtenToFile
          ? "Metadados salvos no arquivo e no banco."
          : "Metadados salvos no banco (formato sem escrita de tags).",
      );
    } catch (e) {
      return back(c, `/admin/tracks/${id}`, "err", errMsg(e));
    }
  });

  admin.post("/tracks/:id/unlock", async (c) => {
    const id = Number(c.req.param("id"));
    try {
      await library.unlockMetadata(id);
      return back(c, `/admin/tracks/${id}`, "ok", "Tags relidas do arquivo.");
    } catch (e) {
      return back(c, `/admin/tracks/${id}`, "err", errMsg(e));
    }
  });

  // Usuários
  admin.get("/users", (c) => {
    const me = c.get("user");
    return c.html(
      <Page title="Usuários" user={me} flash={flash(c)}>
        <form class="card row" method="post" action="/admin/users">
          <input name="username" placeholder="Usuário" required />
          <input name="password" type="password" placeholder="Senha (mín. 8)" required />
          <select name="role">
            <option value="user">Usuário</option>
            <option value="admin">Administrador</option>
          </select>
          <button type="submit">Criar conta</button>
        </form>
        <div class="card">
          <table>
            <thead>
              <tr>
                <th>Usuário</th>
                <th>Papel</th>
                <th>Nova senha</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {listUsers(db).map((u) => (
                <tr>
                  <td>
                    {u.username}
                    {u.id === me.id && <span class="muted"> (você)</span>}
                  </td>
                  <td>
                    <form class="inline" method="post" action={`/admin/users/${u.id}/role`}>
                      <select name="role">
                        <option value="user" selected={u.role === "user"}>
                          Usuário
                        </option>
                        <option value="admin" selected={u.role === "admin"}>
                          Administrador
                        </option>
                      </select>
                      <button class="secondary" type="submit">
                        Salvar
                      </button>
                    </form>
                  </td>
                  <td>
                    <form class="inline" method="post" action={`/admin/users/${u.id}/password`}>
                      <input name="password" type="password" placeholder="Nova senha" required />
                      <button class="secondary" type="submit">
                        Trocar
                      </button>
                    </form>
                  </td>
                  <td>
                    <form
                      class="inline"
                      method="post"
                      action={`/admin/users/${u.id}/delete`}
                      onsubmit={confirmSubmit(`Remover a conta "${u.username}" e todas as playlists dela?`)}
                    >
                      <button class="danger" type="submit">
                        Remover
                      </button>
                    </form>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Page>,
    );
  });

  const parseRole = (v: unknown): Role => (v === "admin" ? "admin" : "user");

  admin.post("/users", async (c) => {
    const b = await c.req.parseBody();
    try {
      await createUser(db, String(b.username ?? "").trim(), String(b.password ?? ""), parseRole(b.role));
      return back(c, "/admin/users", "ok", "Conta criada.");
    } catch (e) {
      return back(c, "/admin/users", "err", errMsg(e));
    }
  });

  admin.post("/users/:id/role", async (c) => {
    const b = await c.req.parseBody();
    try {
      setRole(db, Number(c.req.param("id")), parseRole(b.role));
      return back(c, "/admin/users", "ok", "Papel atualizado.");
    } catch (e) {
      return back(c, "/admin/users", "err", errMsg(e));
    }
  });

  admin.post("/users/:id/password", async (c) => {
    const b = await c.req.parseBody();
    try {
      await setPassword(db, Number(c.req.param("id")), String(b.password ?? ""));
      return back(c, "/admin/users", "ok", "Senha alterada. As sessões dessa conta foram encerradas.");
    } catch (e) {
      return back(c, "/admin/users", "err", errMsg(e));
    }
  });

  admin.post("/users/:id/delete", (c) => {
    try {
      deleteUser(db, Number(c.req.param("id")));
      return back(c, "/admin/users", "ok", "Conta removida.");
    } catch (e) {
      return back(c, "/admin/users", "err", errMsg(e));
    }
  });

  return admin;
}
