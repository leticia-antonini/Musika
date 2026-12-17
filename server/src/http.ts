import type { Context } from "hono";
import { HTTPException } from "hono/http-exception";
import type { z } from "zod";
import type { LoginLimiter } from "./auth/ratelimit.ts";
import type { User } from "./auth/users.ts";
import type { Config } from "./config.ts";
import type { DB } from "./db/index.ts";
import type { Downloader } from "./downloader.ts";
import type { JobEvents } from "./events.ts";
import type { AudioAnalyzer } from "./library/analyze.ts";
import type { CoverFetcher } from "./library/covers.ts";
import type { Library } from "./library/library.ts";
import type { LyricsFetcher } from "./library/lrclib.ts";
import type { Organizer } from "./library/organize.ts";
import type { AlbumRegrouper } from "./library/regroup.ts";
import type { LibraryStats } from "./library/stats.ts";
import type { Transcoder } from "./library/transcode.ts";
import type { LyricsTranslator } from "./library/translate.ts";
import type { Upgrader } from "./library/upgrade.ts";
import type { LastfmImporter } from "./listening/lastfm.ts";
import type { Discover } from "./smart/discover.ts";
import type { FeatureIndex } from "./smart/features.ts";
import type { Releases } from "./smart/releases.ts";
import type { MusikaServer } from "./ws.ts";

export interface Deps {
  config: Config;
  db: DB;
  library: Library;
  downloader: Downloader;
  transcoder: Transcoder;
  lyrics: LyricsFetcher;
  translator: LyricsTranslator;
  organizer: Organizer;
  /** Reagrupar álbuns pelas pastas (só no painel). */
  regrouper: AlbumRegrouper;
  covers: CoverFetcher;
  upgrader: Upgrader;
  loginLimiter: LoginLimiter;
  /** Números da biblioteca (letras, traduções, capas, qualidade). */
  stats: LibraryStats;
  /** Importação dos scrobbles do Last.fm, por conta. */
  lastfm: LastfmImporter;
  /** Análise de áudio (humores, BPM, embedding) no serviço analyzer/. */
  analyzer: AudioAnalyzer;
  /** As análises de áudio em memória, para o rádio e os mixes. */
  features: FeatureIndex;
  /** Descobrir: músicas novas do Deezer em Descobertas/. */
  discover: Discover;
  /** Lançamentos dos artistas mais ouvidos de cada conta. */
  releases: Releases;
  /** Avisos de progresso das tarefas para os WebSockets (`/api/v1/events` e `/admin/events`). */
  events: JobEvents;
}

export type AppEnv = {
  /** Preenchido em index.ts com o IP da conexão (Bun `server.requestIP`). */
  Bindings: { ip?: string; server?: MusikaServer };
  Variables: { user: User; token: string };
};

export function badRequest(message: string): never {
  throw new HTTPException(400, { message });
}

export function forbidden(message: string): never {
  throw new HTTPException(403, { message });
}

export function notFound(message = "Não encontrado."): never {
  throw new HTTPException(404, { message });
}

export async function parseJson<T extends z.ZodType>(c: Context, schema: T): Promise<z.infer<T>> {
  let body: unknown;
  try {
    body = await c.req.json();
  } catch {
    badRequest("Corpo JSON inválido.");
  }
  const result = schema.safeParse(body);
  if (!result.success)
    badRequest(result.error.issues.map((i) => `${i.path.join(".") || "body"}: ${i.message}`).join("; "));
  return result.data;
}

export function idParam(c: Context, name = "id"): number {
  const n = Number(c.req.param(name));
  if (!Number.isSafeInteger(n) || n <= 0) notFound();
  return n;
}

export function pageParams(c: Context, defaultLimit = 100) {
  const limit = Math.min(Math.max(Number(c.req.query("limit") ?? defaultLimit) || defaultLimit, 1), 500);
  const offset = Math.max(Number(c.req.query("offset") ?? 0) || 0, 0);
  return { limit, offset };
}

export function optionalInt(value: string | undefined): number | undefined {
  if (value === undefined || value === "") return undefined;
  const n = Number(value);
  return Number.isSafeInteger(n) ? n : badRequest(`Número inválido: ${value}`);
}
