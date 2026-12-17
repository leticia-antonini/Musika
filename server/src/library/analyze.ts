import { basename } from "node:path";
import pkg from "../../package.json" with { type: "json" };
import type { DB } from "../db/index.ts";
import type { Library } from "./library.ts";
import { toAbsolute } from "./paths.ts";
import { WorkerOfflineError, WorkerPool } from "./workers.ts";

/** Humores e características que o analisador devolve, de 0 a 1. */
export const FEATURE_SCORES = [
  "happy",
  "sad",
  "relaxed",
  "aggressive",
  "party",
  "acoustic",
  "electronic",
  "danceability",
  "instrumental",
] as const;
export type FeatureScore = (typeof FEATURE_SCORES)[number];

export interface AudioFeatures extends Record<FeatureScore, number> {
  /** Versão do analisador (modelos e cálculo). */
  version: number;
  bpm: number;
  /** Tom, como "F# minor". */
  key: string;
  /** Volume médio em dB (RMS). */
  loudness: number;
  /** Estilos do Discogs ("Rock---Heavy Metal") com a probabilidade, do mais provável ao menos. */
  genres: { name: string; score: number }[];
  /** Embedding do som (Discogs-EffNet, 1280 valores): músicas parecidas ficam próximas. */
  embedding: Float32Array;
}

/** Analisa um arquivo de áudio. Injetável nos testes. */
export type AnalyzeApi = (file: { path: string; name: string }) => Promise<AudioFeatures>;

/** Versão mínima aceita: análises mais antigas são refeitas na próxima passada. */
export const MIN_ANALYSIS_VERSION = 1;

export class AnalyzerUnavailableError extends Error {
  constructor() {
    super("Análise de áudio desligada: configure MUSIKA_ANALYZER_URL no servidor.");
  }
}

/** O analisador não conseguiu ler o arquivo (corrompido, formato desconhecido, curto demais). */
export class AnalysisError extends Error {}

const OFFLINE = "O analisador de áudio não respondeu. O serviço musika-analyzer está ligado?";

/** Cliente HTTP do serviço `analyzer/` (Essentia): manda o arquivo inteiro e recebe o JSON. */
export function analyzerHttp(baseUrl: string): AnalyzeApi {
  const base = baseUrl.replace(/\/+$/, "");
  return async ({ path, name }) => {
    // Um computador desligado no Tailscale não recusa a conexão, só não responde.
    try {
      await fetch(`${base}/health`, { signal: AbortSignal.timeout(5_000) });
    } catch {
      throw new WorkerOfflineError(OFFLINE);
    }
    let res: Response;
    try {
      res = await fetch(`${base}/analyze`, {
        method: "POST",
        headers: {
          "Content-Type": "application/octet-stream",
          "X-Filename": encodeURIComponent(name),
          "User-Agent": `Musika/${pkg.version}`,
        },
        body: Bun.file(path),
        signal: AbortSignal.timeout(300_000),
      });
    } catch {
      throw new WorkerOfflineError(OFFLINE);
    }
    const body = (await res.json().catch(() => ({}))) as Record<string, unknown>;
    if (!res.ok) throw new AnalysisError(String(body.error ?? `O analisador respondeu ${res.status}.`));
    return parseFeatures(body);
  };
}

export function parseFeatures(body: Record<string, unknown>): AudioFeatures {
  const num = (key: string) => {
    const value = Number(body[key]);
    if (!Number.isFinite(value)) throw new AnalysisError(`Resposta do analisador sem "${key}".`);
    return value;
  };
  const bytes = Buffer.from(String(body.embedding ?? ""), "base64");
  if (bytes.length === 0 || bytes.length % 4 !== 0) throw new AnalysisError("Resposta do analisador sem embedding.");
  const embedding = new Float32Array(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.length));
  const genres = Array.isArray(body.genres)
    ? (body.genres as { name?: unknown; score?: unknown }[])
        .filter((g) => typeof g.name === "string")
        .map((g) => ({ name: String(g.name), score: Number(g.score) || 0 }))
    : [];
  return {
    version: num("version"),
    bpm: num("bpm"),
    key: String(body.key ?? ""),
    loudness: num("loudness"),
    ...(Object.fromEntries(FEATURE_SCORES.map((k) => [k, num(k)])) as Record<FeatureScore, number>),
    genres,
    embedding,
  };
}

export type AnalysisJobStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

export interface AnalysisJob {
  id: string;
  status: AnalysisJobStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  /** Feita sozinha depois de uma varredura (só as faixas novas). */
  auto: boolean;
  total: number;
  done: number;
  analyzed: number;
  failed: number;
  current?: string;
  error?: string;
}

/** Grava as características de uma faixa (substitui a análise anterior). */
export function saveFeatures(db: DB, trackId: number, f: AudioFeatures) {
  db.query(
    `INSERT OR REPLACE INTO track_features (track_id, version, bpm, musical_key, loudness, happy, sad, relaxed,
       aggressive, party, acoustic, electronic, danceability, instrumental, genres, embedding, error, analyzed_at)
     VALUES ($trackId, $version, $bpm, $key, $loudness, $happy, $sad, $relaxed, $aggressive, $party, $acoustic,
       $electronic, $danceability, $instrumental, $genres, $embedding, NULL, $now)`,
  ).run({
    trackId,
    version: f.version,
    bpm: f.bpm,
    key: f.key,
    loudness: f.loudness,
    ...Object.fromEntries(FEATURE_SCORES.map((k) => [k, f[k]])),
    genres: JSON.stringify(f.genres),
    embedding: new Uint8Array(f.embedding.buffer, f.embedding.byteOffset, f.embedding.byteLength),
    now: Date.now(),
  } as never);
}

/**
 * Analisa o áudio das faixas no serviço `analyzer/` (Essentia): humores, BPM, gêneros e o embedding
 * usado para achar músicas parecidas. Depois de cada varredura entram só as faixas novas; o botão do
 * painel refaz também as que falharam. Um computador por vez em cada analisador (`MUSIKA_ANALYZER_URL`
 * aceita vários, separados por vírgula).
 */
export class AudioAnalyzer {
  private readonly pool: WorkerPool<AnalyzeApi>;
  private readonly jobs = new Map<string, AnalysisJob>();
  private tail: Promise<void> = Promise.resolve();
  private sequence = 0;
  /** Muda a cada análise gravada: quem guarda embeddings em memória sabe quando recarregar. */
  revision = 0;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
    api: AnalyzeApi | AnalyzeApi[] | null,
  ) {
    this.pool = new WorkerPool(api === null ? [] : Array.isArray(api) ? api : [api], OFFLINE);
    // Faixas novas (varredura, download, upload) entram na análise.
    library.afterScan(() => this.queuePending());
  }

  get available() {
    return this.pool.size > 0;
  }

  list(): AnalysisJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  get(id: string) {
    return this.jobs.get(id);
  }

  idle() {
    return this.tail;
  }

  /** Quantas faixas ainda não têm análise (ou têm de uma versão antiga) e quantas falharam. */
  counts() {
    return this.db
      .query<{ analyzed: number; pending: number; failed: number }, { min: number }>(
        `SELECT
           COALESCE(SUM(f.track_id IS NOT NULL AND f.error IS NULL AND f.version >= $min), 0) AS analyzed,
           COALESCE(SUM(f.track_id IS NULL OR (f.error IS NULL AND f.version < $min)), 0) AS pending,
           COALESCE(SUM(f.error IS NOT NULL), 0) AS failed
         FROM tracks t LEFT JOIN track_features f ON f.track_id = t.id`,
      )
      .get({ min: MIN_ANALYSIS_VERSION }) as { analyzed: number; pending: number; failed: number };
  }

  /** Depois de uma varredura: analisa as faixas novas, se houver e se nada já estiver na fila. */
  queuePending(): AnalysisJob | null {
    if (!this.available) return null;
    if (this.list().some((j) => j.status === "queued" || j.status === "running")) return null;
    if (this.counts().pending === 0) return null;
    return this.enqueue(true);
  }

  /** "Analisar biblioteca": as que faltam e as que falharam antes. */
  start(): AnalysisJob {
    if (!this.available) throw new AnalyzerUnavailableError();
    const active = this.list().find((j) => j.status === "queued" || j.status === "running");
    if (active && !active.auto) return active;
    return this.enqueue(false);
  }

  private enqueue(auto: boolean): AnalysisJob {
    const job: AnalysisJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      status: "queued",
      createdAt: Date.now(),
      auto,
      total: 0,
      done: 0,
      analyzed: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    this.tail = this.tail.then(() => this.run(job));
    return job;
  }

  private async run(job: AnalysisJob) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    try {
      const tracks = this.db
        .query<{ id: number; path: string; title: string }, { min: number; retry: number }>(
          `SELECT t.id, t.path, t.title FROM tracks t LEFT JOIN track_features f ON f.track_id = t.id
           WHERE f.track_id IS NULL OR (f.error IS NULL AND f.version < $min) OR ($retry = 1 AND f.error IS NOT NULL)
           ORDER BY t.added_at DESC`,
        )
        .all({ min: MIN_ANALYSIS_VERSION, retry: job.auto ? 0 : 1 });
      job.total = tracks.length;
      let next = 0;
      let offline: WorkerOfflineError | undefined;
      const lane = async () => {
        while (!offline && next < tracks.length) {
          const track = tracks[next++] as (typeof tracks)[number];
          job.current = track.title || track.path;
          try {
            const abs = toAbsolute(this.library.root, track.path);
            const features = await this.pool.run((api) => api({ path: abs, name: basename(track.path) }));
            // A faixa pode ter saído da biblioteca durante a análise.
            if (this.db.query("SELECT 1 FROM tracks WHERE id = $id").get({ id: track.id })) {
              saveFeatures(this.db, track.id, features);
              this.revision++;
            }
            job.analyzed++;
          } catch (error) {
            if (error instanceof WorkerOfflineError) {
              offline = error;
              return;
            }
            const message = error instanceof Error ? error.message : String(error);
            this.db
              .query(
                `INSERT OR REPLACE INTO track_features (track_id, version, error, analyzed_at)
                 SELECT $id, 0, $message, $now WHERE EXISTS (SELECT 1 FROM tracks WHERE id = $id)`,
              )
              .run({ id: track.id, message, now: Date.now() });
            job.failed++;
            if (errors.length < 5) errors.push(`${job.current}: ${message}`);
          }
          job.done++;
        }
      };
      await Promise.all(Array.from({ length: Math.min(this.pool.size, tracks.length) }, lane));
      if (offline) throw offline;
      job.status = job.failed === 0 ? "completed" : job.done > job.failed ? "completed_with_errors" : "failed";
      if (errors.length) job.error = errors.join(" · ");
    } catch (error) {
      job.status = "failed";
      job.error = error instanceof Error ? error.message : String(error);
    } finally {
      job.current = undefined;
      job.finishedAt = Date.now();
      const finished = this.list().filter((j) => j.status !== "queued" && j.status !== "running");
      for (const old of finished.slice(10)) this.jobs.delete(old.id);
    }
  }
}
