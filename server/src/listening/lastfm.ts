import pkg from "../../package.json" with { type: "json" };
import type { DB } from "../db/index.ts";
import { insertPlay } from "./history.ts";
import { artistKey, titleKey } from "./keys.ts";
import { libraryKeyMap, matchTrack } from "./matching.ts";

/**
 * Importação dos scrobbles do Last.fm, por conta. Cada conta informa o próprio usuário do Last.fm; o
 * servidor lê `user.getRecentTracks` página por página com a API key de `MUSIKA_LASTFM_API_KEY` (perfis
 * públicos não precisam de login). As importações de todas as contas passam por uma fila só, porque o
 * limite de requisições do Last.fm é por chave.
 *
 * Sem API key (o Last.fm passou a cobrar o Pro por ela), a conta envia o histórico exportado num arquivo
 * JSON (ex.: lastfm.ghan.nl/export), que tem as mesmas páginas de `user.getRecentTracks`: `importFile`.
 */

/** Chama um método da API do Last.fm e devolve o JSON. Injetável nos testes. */
export type LastfmApi = (method: string, params: Record<string, string>) => Promise<unknown>;

export class LastfmError extends Error {
  constructor(
    /** Código de erro do Last.fm (6 = usuário não existe, 29 = limite de requisições...) ou 0. */
    readonly code: number,
    message: string,
    /** Status HTTP quando a resposta não trouxe um erro do Last.fm. */
    readonly status = 0,
  ) {
    super(message);
  }

  /** Vale tentar de novo daqui a pouco. */
  get temporary() {
    return [8, 11, 16, 29].includes(this.code) || this.status === 429 || this.status >= 500;
  }
}

export function lastfmHttp(apiKey: string, baseUrl = "https://ws.audioscrobbler.com/2.0/"): LastfmApi {
  return async (method, params) => {
    const query = new URLSearchParams({ ...params, method, api_key: apiKey, format: "json" });
    const res = await fetch(`${baseUrl}?${query}`, {
      headers: { "User-Agent": `Musika/${pkg.version}` },
      signal: AbortSignal.timeout(30_000),
    });
    const body = (await res.json().catch(() => null)) as { error?: number; message?: string } | null;
    if (body && typeof body.error === "number") {
      throw new LastfmError(body.error, body.message ?? `Erro ${body.error} do Last.fm.`, res.status);
    }
    if (!res.ok || body === null) throw new LastfmError(0, `O Last.fm respondeu ${res.status}.`, res.status);
    return body;
  };
}

export type LastfmJobStatus = "queued" | "running" | "completed" | "failed";

export interface LastfmJob {
  status: LastfmJobStatus;
  /** De onde vêm os scrobbles: a API do Last.fm ou um arquivo exportado. */
  source: "api" | "file";
  username: string;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  /** Scrobbles no período pedido, segundo o Last.fm. */
  total: number;
  /** Quantos já foram lidos. */
  done: number;
  /** Quantos entraram (os outros já existiam). */
  imported: number;
  /** Quantos já estavam no Musika (mesma escuta registrada aqui ou importada antes). */
  skipped: number;
  /** Quantos casaram com uma faixa da biblioteca. */
  matched: number;
  error?: string;
}

export interface LastfmAccount {
  /** A importação está ligada no servidor (tem API key). */
  available: boolean;
  username: string | null;
  importedAt: number | null;
  job: LastfmJob | null;
}

interface RecentTrack {
  name?: string;
  artist?: { "#text"?: string; name?: string };
  album?: { "#text"?: string };
  date?: { uts?: string };
  "@attr"?: { nowplaying?: string };
}

/** Uma página de `user.getRecentTracks` no arquivo exportado (com ou sem o `recenttracks` em volta). */
interface ExportedPage {
  track?: RecentTrack | RecentTrack[];
  recenttracks?: { track?: RecentTrack | RecentTrack[] };
  "@attr"?: { user?: string };
}

interface RecentTracksPage {
  recenttracks?: {
    track?: RecentTrack | RecentTrack[];
    "@attr"?: { page?: string; totalPages?: string; total?: string };
  };
}

/** Uma escuta do Musika até essa distância de um scrobble é a mesma escuta (scrobbler no celular). */
const SAME_LISTEN_MS = 10 * 60_000;
const PAGE_SIZE = 200;

export class LastfmImporter {
  private readonly jobs = new Map<number, LastfmJob>();
  private tail: Promise<void> = Promise.resolve();

  constructor(
    private readonly db: DB,
    private readonly api: LastfmApi | null,
    private readonly options: { delayMs?: number; retryDelayMs?: number; maxRetries?: number } = {},
  ) {}

  get available() {
    return this.api !== null;
  }

  account(userId: number): LastfmAccount {
    const row = this.db
      .query<{ username: string; imported_at: number | null }, { userId: number }>(
        "SELECT username, imported_at FROM user_lastfm WHERE user_id = $userId",
      )
      .get({ userId });
    return {
      available: this.available,
      username: row?.username ?? null,
      importedAt: row?.imported_at ?? null,
      job: this.jobs.get(userId) ?? null,
    };
  }

  /** Confere que o usuário existe no Last.fm e guarda (com a grafia de lá). Outro usuário recomeça do zero. */
  async setUsername(userId: number, username: string): Promise<LastfmAccount> {
    const api = this.requireApi();
    let canonical: string;
    try {
      const info = (await api("user.getinfo", { user: username })) as { user?: { name?: string } };
      canonical = info.user?.name ?? username;
    } catch (error) {
      if (error instanceof LastfmError && error.code === 6) throw new LastfmUserNotFoundError(username);
      throw error;
    }
    const current = this.account(userId).username;
    if (current?.toLowerCase() === canonical.toLowerCase()) {
      this.db
        .query("UPDATE user_lastfm SET username = $username WHERE user_id = $userId")
        .run({ userId, username: canonical });
    } else {
      this.db
        .query(
          `INSERT INTO user_lastfm (user_id, username, last_uts, imported_at) VALUES ($userId, $username, 0, NULL)
           ON CONFLICT (user_id) DO UPDATE SET username = $username, last_uts = 0, imported_at = NULL`,
        )
        .run({ userId, username: canonical });
    }
    return this.account(userId);
  }

  /** Esquece o usuário do Last.fm; as escutas importadas ficam. */
  forget(userId: number) {
    this.db.query("DELETE FROM user_lastfm WHERE user_id = $userId").run({ userId });
    const job = this.jobs.get(userId);
    if (job && job.status !== "queued" && job.status !== "running") this.jobs.delete(userId);
  }

  /** Começa (ou devolve a que já está andando) a importação do que é novo desde a última. */
  start(userId: number): LastfmJob {
    this.requireApi();
    const username = this.account(userId).username;
    if (!username) throw new LastfmNoUserError();
    const current = this.jobs.get(userId);
    if (current && (current.status === "queued" || current.status === "running")) return current;
    const job: LastfmJob = {
      status: "queued",
      source: "api",
      username,
      createdAt: Date.now(),
      total: 0,
      done: 0,
      imported: 0,
      skipped: 0,
      matched: 0,
    };
    this.jobs.set(userId, job);
    this.tail = this.tail.then(() => this.run(userId, job));
    return job;
  }

  /**
   * Importa o histórico exportado do Last.fm em JSON: uma lista de páginas de `user.getRecentTracks`
   * (o formato do lastfm.ghan.nl), uma página só ou uma lista de scrobbles. Não precisa de API key nem
   * mexe no `last_uts` da importação pela API: reimportar o mesmo arquivo (ou um mais novo) não duplica.
   * Lança [LastfmFileError] se o arquivo não for reconhecido.
   */
  importFile(userId: number, text: string): LastfmJob {
    const current = this.jobs.get(userId);
    if (current && (current.status === "queued" || current.status === "running")) throw new LastfmBusyError();
    const { username, items } = parseExport(text);
    const job: LastfmJob = {
      status: "queued",
      source: "file",
      username: username ?? "arquivo",
      createdAt: Date.now(),
      total: items.length,
      done: 0,
      imported: 0,
      skipped: 0,
      matched: 0,
    };
    this.jobs.set(userId, job);
    // Sem limite de requisições: não entra na fila da API e grava em blocos, cedendo o laço de eventos.
    const run = async () => {
      job.status = "running";
      job.startedAt = Date.now();
      try {
        const writer = this.writer(userId, job);
        for (let i = 0; i < items.length; i += 500) {
          if (i > 0) await Bun.sleep(0);
          writer(items.slice(i, i + 500));
        }
        job.status = "completed";
      } catch (error) {
        job.status = "failed";
        job.error = error instanceof Error ? error.message : String(error);
      } finally {
        job.finishedAt = Date.now();
      }
    };
    this.tail = Promise.all([this.tail, run()]).then(() => {});
    return job;
  }

  /** Espera a fila esvaziar (testes). */
  idle() {
    return this.tail;
  }

  /**
   * Grava scrobbles na conta, numa transação por chamada: ignora o "tocando agora", pula o que já está
   * no Musika (mesma escuta registrada aqui até 10 min de distância, ou importada antes) e liga à
   * faixa da biblioteca quando casa.
   */
  private writer(userId: number, job: LastfmJob) {
    const library = libraryKeyMap(this.db);
    const nearby = this.db.query<
      { n: number },
      { userId: number; artistKey: string; titleKey: string; a: number; b: number }
    >(
      `SELECT COUNT(*) AS n FROM plays WHERE user_id = $userId AND source = 'musika'
         AND artist_key = $artistKey AND title_key = $titleKey AND played_at BETWEEN $a AND $b`,
    );
    return this.db.transaction((items: RecentTrack[]) => {
      for (const item of items) {
        const uts = Number(item.date?.uts);
        if (item["@attr"]?.nowplaying === "true" || !Number.isFinite(uts) || uts <= 0) continue;
        const title = item.name?.trim() ?? "";
        const artist = (item.artist?.["#text"] ?? item.artist?.name ?? "").trim();
        if (!title || !artist) continue;
        job.done++;
        const playedAt = uts * 1000;
        const aKey = artistKey(artist);
        const tKey = titleKey(title);
        const twin = nearby.get({
          userId,
          artistKey: aKey,
          titleKey: tKey,
          a: playedAt - SAME_LISTEN_MS,
          b: playedAt + SAME_LISTEN_MS,
        });
        if ((twin?.n ?? 0) > 0) {
          job.skipped++;
          continue;
        }
        const trackId = matchTrack(library, aKey, tKey);
        const saved = insertPlay(this.db, userId, {
          trackId,
          title,
          artist,
          album: item.album?.["#text"]?.trim() ?? "",
          duration: null,
          playedAt,
          source: "lastfm",
        });
        if (saved) {
          job.imported++;
          if (trackId !== null) job.matched++;
        } else {
          job.skipped++;
        }
      }
    });
  }

  private requireApi(): LastfmApi {
    if (!this.api) throw new LastfmUnavailableError();
    return this.api;
  }

  private async call(method: string, params: Record<string, string>): Promise<unknown> {
    const api = this.requireApi();
    const max = this.options.maxRetries ?? 5;
    for (let attempt = 0; ; attempt++) {
      try {
        return await api(method, params);
      } catch (error) {
        const temporary = !(error instanceof LastfmError) || error.temporary;
        if (!temporary || attempt >= max) throw error;
        await Bun.sleep((this.options.retryDelayMs ?? 5000) * (attempt + 1));
      }
    }
  }

  private async run(userId: number, job: LastfmJob) {
    job.status = "running";
    job.startedAt = Date.now();
    try {
      const lastUts =
        this.db
          .query<{ last_uts: number }, { userId: number }>("SELECT last_uts FROM user_lastfm WHERE user_id = $userId")
          .get({ userId })?.last_uts ?? 0;
      // A janela fica parada em "agora": scrobbles que chegam durante a importação não empurram as páginas.
      const to = Math.floor(Date.now() / 1000);
      const write = this.writer(userId, job);
      let maxUts = lastUts;
      let totalPages = 1;
      for (let page = 1; page <= totalPages; page++) {
        if (page > 1) await Bun.sleep(this.options.delayMs ?? 250);
        const data = (await this.call("user.getrecenttracks", {
          user: job.username,
          limit: String(PAGE_SIZE),
          page: String(page),
          from: String(lastUts + 1),
          to: String(to),
        })) as RecentTracksPage;
        const attr = data.recenttracks?.["@attr"];
        totalPages = Number(attr?.totalPages ?? 0) || 0;
        job.total = Number(attr?.total ?? 0) || job.total;
        const raw = data.recenttracks?.track;
        const items = Array.isArray(raw) ? raw : raw ? [raw] : [];
        for (const item of items) {
          const uts = Number(item.date?.uts);
          if (Number.isFinite(uts) && item["@attr"]?.nowplaying !== "true") maxUts = Math.max(maxUts, uts);
        }
        write(items);
      }
      this.db
        .query("UPDATE user_lastfm SET last_uts = $maxUts, imported_at = $now WHERE user_id = $userId")
        .run({ userId, maxUts, now: Date.now() });
      job.status = "completed";
    } catch (error) {
      job.status = "failed";
      job.error = error instanceof Error ? error.message : String(error);
    } finally {
      job.finishedAt = Date.now();
    }
  }
}

export class LastfmUnavailableError extends Error {
  constructor() {
    super("A importação do Last.fm está desligada no servidor (falta MUSIKA_LASTFM_API_KEY).");
  }
}

export class LastfmUserNotFoundError extends Error {
  constructor(username: string) {
    super(`O usuário "${username}" não existe no Last.fm.`);
  }
}

export class LastfmNoUserError extends Error {
  constructor() {
    super("Informe o seu usuário do Last.fm antes de importar.");
  }
}

export class LastfmBusyError extends Error {
  constructor() {
    super("Já tem uma importação andando nesta conta. Espere ela terminar.");
  }
}

export class LastfmFileError extends Error {
  constructor() {
    super("Arquivo não reconhecido. Exporte o histórico do Last.fm em JSON (ex.: lastfm.ghan.nl/export).");
  }
}

const asList = <T>(value: T | T[] | undefined): T[] => (Array.isArray(value) ? value : value ? [value] : []);

const isScrobble = (value: unknown): value is RecentTrack =>
  typeof value === "object" && value !== null && "name" in value && "artist" in value;

/** Lê o arquivo exportado: lista de páginas, uma página, ou lista de scrobbles. */
export function parseExport(text: string): { username: string | null; items: RecentTrack[] } {
  let data: unknown;
  try {
    data = JSON.parse(text);
  } catch {
    throw new LastfmFileError();
  }
  const pages = (Array.isArray(data) ? data : [data]) as unknown[];
  const items: RecentTrack[] = [];
  let username: string | null = null;
  for (const page of pages) {
    if (isScrobble(page)) {
      items.push(page);
      continue;
    }
    if (typeof page !== "object" || page === null) throw new LastfmFileError();
    const p = page as ExportedPage & { recenttracks?: { "@attr"?: { user?: string } } };
    const tracks = asList(p.track ?? p.recenttracks?.track);
    if (!("track" in p) && !p.recenttracks) throw new LastfmFileError();
    username ??= p["@attr"]?.user ?? p.recenttracks?.["@attr"]?.user ?? null;
    for (const t of tracks) if (isScrobble(t)) items.push(t);
  }
  if (items.length === 0) throw new LastfmFileError();
  return { username, items };
}
