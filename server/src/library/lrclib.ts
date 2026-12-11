import { basename, dirname, extname, join } from "node:path";
import pkg from "../../package.json" with { type: "json" };
import type { DB } from "../db/index.ts";
import { getTrack, type TrackDto } from "./catalog.ts";
import type { Library } from "./library.ts";
import { findLrcFile } from "./lyrics.ts";
import { normalizeRel, toAbsolute } from "./paths.ts";

/** Resposta do LRCLIB (`/api/get` e cada item de `/api/search`). */
export interface LrclibRecord {
  trackName?: string;
  artistName?: string;
  albumName?: string;
  duration?: number;
  instrumental?: boolean;
  plainLyrics?: string | null;
  syncedLyrics?: string | null;
}

/** Faz uma requisição GET ao LRCLIB e devolve o JSON (ou null em 404). Injetável nos testes. */
export type LrclibApi = (endpoint: "get" | "search", params: Record<string, string>) => Promise<unknown>;

export type LyricsFetchResult = "found" | "not_found" | "skipped";

export type LyricsJobStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

/** Busca de letras no LRCLIB para as músicas de uma pasta (ou da biblioteca) que ainda não têm. */
export interface LyricsJob {
  id: string;
  path: string;
  status: LyricsJobStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  total: number;
  /** Quantas já foram consultadas (com ou sem letra encontrada). */
  done: number;
  found: number;
  notFound: number;
  failed: number;
  current?: string;
  error?: string;
}

/** Diferença máxima de duração (s) aceita entre a faixa e um resultado da busca. */
const DURATION_TOLERANCE = 3;

export function lrclibHttp(baseUrl: string): LrclibApi {
  const base = baseUrl.replace(/\/+$/, "");
  return async (endpoint, params) => {
    const url = `${base}/api/${endpoint}?${new URLSearchParams(params)}`;
    const res = await fetch(url, {
      headers: { "User-Agent": `Musika/${pkg.version}` },
      signal: AbortSignal.timeout(20_000),
    });
    if (res.status === 404) return null;
    if (!res.ok) throw new Error(`O LRCLIB respondeu ${res.status}.`);
    return res.json();
  };
}

/** Conteúdo do .lrc: a letra sincronizada quando existe, senão a simples. */
export function lrcContent(record: LrclibRecord): string | null {
  const synced = record.syncedLyrics?.trim();
  if (synced) return `${synced}\n`;
  const plain = record.plainLyrics?.trim();
  return plain ? `${plain}\n` : null;
}

const hasLyrics = (r: LrclibRecord) => Boolean(r.syncedLyrics?.trim() || r.plainLyrics?.trim());

/**
 * Busca letras no LRCLIB (https://lrclib.net) e grava `<música>.lrc` ao lado do arquivo, que é onde
 * `lyrics.ts` lê. Músicas que já têm .lrc são puladas. Uma busca por vez, em fila.
 */
export class LyricsFetcher {
  private readonly jobs = new Map<string, LyricsJob>();
  private tail: Promise<void> = Promise.resolve();
  private sequence = 0;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
    private readonly api: LrclibApi | null,
  ) {}

  get available() {
    return this.api !== null;
  }

  /** Procura a letra de uma faixa e grava o .lrc. */
  async fetchFor(track: TrackDto): Promise<LyricsFetchResult> {
    if (!this.api) throw new LyricsUnavailableError();
    const audioAbs = toAbsolute(this.library.root, track.path);
    if (await findLrcFile(audioAbs)) return "skipped";
    const record = await this.lookup(track);
    const content = record && lrcContent(record);
    if (!content) return "not_found";
    const lrc = join(dirname(audioAbs), `${basename(audioAbs, extname(audioAbs))}.lrc`);
    await Bun.write(lrc, content);
    return "found";
  }

  private async lookup(track: TrackDto): Promise<LrclibRecord | null> {
    const api = this.api as LrclibApi;
    const artist = track.artists[0]?.name ?? track.artistName;
    const duration = Math.round(track.duration);
    // `get` casa título, artista, álbum e duração; se o álbum for diferente no LRCLIB, a busca acha.
    if (duration > 0) {
      const exact = (await api("get", {
        track_name: track.title,
        artist_name: artist,
        album_name: track.albumTitle,
        duration: String(duration),
      })) as LrclibRecord | null;
      if (exact && hasLyrics(exact)) return exact;
      if (exact?.instrumental) return null;
    }
    const results = (await api("search", { track_name: track.title, artist_name: artist })) as LrclibRecord[] | null;
    const candidates = (Array.isArray(results) ? results : []).filter(
      (r) =>
        hasLyrics(r) &&
        (duration <= 0 || typeof r.duration !== "number" || Math.abs(r.duration - duration) <= DURATION_TOLERANCE),
    );
    return candidates.find((r) => r.syncedLyrics?.trim()) ?? candidates[0] ?? null;
  }

  /** Enfileira a busca para as faixas sem letra de uma pasta (recursivamente); "" é a biblioteca toda. */
  fetchMissing(rel: string): LyricsJob {
    if (!this.api) throw new LyricsUnavailableError();
    const path = rel ? normalizeRel(rel) : "";
    const running = this.list().find((j) => j.path === path && (j.status === "queued" || j.status === "running"));
    if (running) return running;
    return this.enqueue(path, () => this.trackIdsUnder(path));
  }

  /** Enfileira a busca para faixas específicas (por exemplo, as que acabaram de ser baixadas). */
  fetchTracks(label: string, trackIds: number[]): LyricsJob {
    if (!this.api) throw new LyricsUnavailableError();
    return this.enqueue(label, () => trackIds);
  }

  list(): LyricsJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  get(id: string) {
    return this.jobs.get(id);
  }

  /** Espera a fila esvaziar (testes). */
  idle() {
    return this.tail;
  }

  private enqueue(path: string, ids: () => number[]): LyricsJob {
    const job: LyricsJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      path,
      status: "queued",
      createdAt: Date.now(),
      total: 0,
      done: 0,
      found: 0,
      notFound: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    this.tail = this.tail.then(() => this.runJob(job, ids));
    return job;
  }

  private trackIdsUnder(path: string): number[] {
    const rows = path
      ? this.db
          .query<{ id: number }, { path: string; prefix: string }>(
            "SELECT id FROM tracks WHERE folder = $path OR substr(folder, 1, length($prefix)) = $prefix ORDER BY path",
          )
          .all({ path, prefix: `${path}/` })
      : this.db.query<{ id: number }, []>("SELECT id FROM tracks ORDER BY path").all();
    return rows.map((r) => r.id);
  }

  private async runJob(job: LyricsJob, ids: () => number[]) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    try {
      // Só entra na conta o que ainda não tem letra.
      const pending: TrackDto[] = [];
      for (const id of ids()) {
        const track = getTrack(this.db, id);
        if (track && !(await findLrcFile(toAbsolute(this.library.root, track.path)))) pending.push(track);
      }
      job.total = pending.length;
      for (const track of pending) {
        job.current = `${track.artistName} — ${track.title}`;
        try {
          const result = await this.fetchFor(track);
          if (result === "found") job.found++;
          else if (result === "not_found") job.notFound++;
        } catch (error) {
          job.failed++;
          if (errors.length < 5) errors.push(`${track.title}: ${errorMessage(error)}`);
        }
        job.done++;
      }
      job.status = job.failed === 0 ? "completed" : job.done > job.failed ? "completed_with_errors" : "failed";
      if (errors.length) job.error = errors.join(" · ");
    } catch (error) {
      job.status = "failed";
      job.error = errorMessage(error);
    } finally {
      job.current = undefined;
      job.finishedAt = Date.now();
      this.trimHistory();
    }
  }

  private trimHistory() {
    const finished = this.list().filter((job) => job.status !== "queued" && job.status !== "running");
    for (const job of finished.slice(50)) this.jobs.delete(job.id);
  }
}

export class LyricsUnavailableError extends Error {
  constructor() {
    super("A busca de letras está desligada no servidor (MUSIKA_LRCLIB_URL vazio).");
  }
}

const errorMessage = (error: unknown) => (error instanceof Error ? error.message : String(error));
