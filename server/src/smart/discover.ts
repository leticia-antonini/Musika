import { readdir, rmdir } from "node:fs/promises";
import type { DB } from "../db/index.ts";
import type { DeezerApi, Downloader, DownloadJob } from "../downloader.ts";
import { DISCOVERY_DIR, getTracksByIds, isDiscoveryPath, notDiscovery, type TrackDto } from "../library/catalog.ts";
import { deletePath } from "../library/files.ts";
import type { Library } from "../library/library.ts";
import { toAbsolute } from "../library/paths.ts";
import { artistKey, titleKey } from "../listening/keys.ts";
import { topArtists } from "../listening/stats.ts";
import { artistSkipRates } from "./skips.ts";

/**
 * Descobrir: músicas novas (fora da biblioteca) parecidas com o que a conta ouve, achadas no Deezer e
 * baixadas em `Descobertas/`, que o catálogo esconde. Sementes: os artistas mais ouvidos nos últimos
 * 60 dias. De cada um saem os artistas relacionados (com as músicas mais tocadas deles) e a rádio do
 * artista. Uma candidata trazida por mais sementes vale mais; artistas muito pulados ficam de fora.
 *
 * "Gostei" não mexe nas favoritas: baixa o álbum inteiro no lugar de sempre, passa playlists, favoritas
 * e escutas da cópia para a faixa nova do álbum e apaga a cópia. "Não gostei" apaga na hora. Sem
 * resposta, a cópia some depois de 30 dias.
 */

const SEED_DAYS = 60;
const SEED_ARTISTS = 12;
const RELATED_PER_SEED = 4;
const TOP_PER_RELATED = 5;
const MAX_PER_ARTIST = 2;
export const DISCOVERY_TTL_MS = 30 * 86_400_000;
const ACTIVE = ["pending", "ready", "keeping"];

export type DiscoveryStatus = "pending" | "ready" | "keeping" | "kept" | "rejected" | "expired" | "failed";

export interface DiscoveryDto {
  id: number;
  status: DiscoveryStatus;
  title: string;
  artist: string;
  album: string | null;
  coverUrl: string | null;
  reason: string;
  error: string | null;
  createdAt: number;
  expiresAt: number | null;
  /** A faixa baixada (em Descobertas/ ou, depois do "Gostei", a do álbum). */
  track: TrackDto | null;
}

export interface DiscoverState {
  generating: boolean;
  lastRun: number | null;
  error: string | null;
  items: DiscoveryDto[];
}

interface Candidate {
  deezerId: string;
  albumId: string | null;
  title: string;
  artist: string;
  album: string | null;
  coverUrl: string | null;
  score: number;
  reason: string;
}

interface Row {
  id: number;
  user_id: number;
  deezer_track_id: string;
  deezer_album_id: string | null;
  track_id: number | null;
  title: string;
  artist: string;
  album: string | null;
  cover_url: string | null;
  reason: string;
  status: DiscoveryStatus;
  error: string | null;
  created_at: number;
  expires_at: number | null;
}

type Json = Record<string, unknown>;
const obj = (v: unknown): Json | undefined =>
  typeof v === "object" && v !== null && !Array.isArray(v) ? (v as Json) : undefined;
const str = (v: unknown) => (typeof v === "string" && v ? v : undefined);
const id = (v: unknown) => (typeof v === "number" && Number.isInteger(v) && v > 0 ? String(v) : undefined);
const list = (body: unknown): Json[] => {
  const data = obj(body)?.data;
  return Array.isArray(data)
    ? data.flatMap((d): Json[] => {
        const o = obj(d);
        return o ? [o] : [];
      })
    : [];
};

export class DiscoverError extends Error {}

export class Discover {
  private readonly generating = new Set<number>();
  private readonly lastError = new Map<number, string>();

  constructor(
    private readonly db: DB,
    private readonly library: Library,
    private readonly downloader: Pick<Downloader, "enabled" | "enqueue" | "deezer">,
    private readonly options: { count: number; delayMs?: number; now?: () => number } = { count: 20 },
  ) {}

  private now() {
    return this.options.now?.() ?? Date.now();
  }

  state(userId: number): DiscoverState {
    const rows = this.db
      .query<Row, { userId: number }>(
        `SELECT * FROM discoveries WHERE user_id = $userId AND status IN ('pending', 'ready', 'keeping', 'kept', 'failed')
         ORDER BY created_at DESC, id LIMIT 200`,
      )
      .all({ userId });
    const tracks = new Map(
      getTracksByIds(
        this.db,
        rows.flatMap((r) => (r.track_id === null ? [] : [r.track_id])),
      ).map((t) => [t.id, t]),
    );
    const lastRun = this.db
      .query<{ at: number | null }, { userId: number }>(
        "SELECT MAX(created_at) AS at FROM discoveries WHERE user_id = $userId",
      )
      .get({ userId })?.at;
    return {
      generating: this.generating.has(userId),
      lastRun: lastRun ?? null,
      error: this.lastError.get(userId) ?? null,
      items: rows.map((r) => ({
        id: r.id,
        status: r.status,
        title: r.title,
        artist: r.artist,
        album: r.album,
        coverUrl: r.cover_url,
        reason: r.reason,
        error: r.error,
        createdAt: r.created_at,
        expiresAt: r.expires_at,
        track: r.track_id === null ? null : (tracks.get(r.track_id) ?? null),
      })),
    };
  }

  /** Faixas do Descobrir que ainda esperam resposta (o player mostra o "Gostei" nelas). */
  activeTrackIds(userId: number): number[] {
    return this.db
      .query<{ id: number }, { userId: number }>(
        "SELECT track_id AS id FROM discoveries WHERE user_id = $userId AND status = 'ready' AND track_id IS NOT NULL",
      )
      .all({ userId })
      .map((r) => r.id);
  }

  isGenerating(userId: number) {
    return this.generating.has(userId);
  }

  /** Gera uma leva nova em segundo plano. Devolve na hora; o progresso aparece nos downloads. */
  start(userId: number): void {
    if (!this.downloader.enabled) {
      throw new DiscoverError("Configure o Deezer no servidor para usar o Descobrir.");
    }
    if (this.generating.has(userId)) return;
    this.generating.add(userId);
    this.lastError.delete(userId);
    void this.generate(userId)
      .catch((error) => this.lastError.set(userId, error instanceof Error ? error.message : String(error)))
      .finally(() => this.generating.delete(userId));
  }

  /** Escolhe as candidatas e põe na fila de downloads; devolve quantas. */
  async generate(userId: number): Promise<number> {
    const now = this.now();
    const seeds = topArtists(
      this.db,
      userId,
      { from: now - SEED_DAYS * 86_400_000, to: now + 60_000, utcOffset: 0 },
      { limit: SEED_ARTISTS, offset: 0 },
    );
    if (seeds.length === 0)
      throw new DiscoverError("Ouça algumas músicas primeiro: o Descobrir parte do que você ouve.");

    const owned = this.librarySongs();
    const ownedArtists = new Set(seeds.map((s) => artistKey(s.name)));
    const suggested = new Set(
      this.db
        .query<{ id: string }, { userId: number }>(
          "SELECT deezer_track_id AS id FROM discoveries WHERE user_id = $userId",
        )
        .all({ userId })
        .map((r) => r.id),
    );
    const skipped = this.skippedArtists(userId, now);
    const candidates = new Map<string, Candidate>();
    const add = (track: Json, weight: number, reason: string) => {
      const deezerId = id(track.id);
      const title = str(track.title);
      const artist = str(obj(track.artist)?.name);
      if (!deezerId || !title || !artist || track.readable === false) return;
      if (suggested.has(deezerId) || owned.has(`${artistKey(artist)}\t${titleKey(title)}`)) return;
      const skipRate = skipped.get(artistKey(artist)) ?? 0;
      if (skipRate >= 0.5) return;
      const album = obj(track.album);
      const existing = candidates.get(deezerId);
      if (existing) {
        existing.score += weight * (1 - skipRate);
        return;
      }
      candidates.set(deezerId, {
        deezerId,
        albumId: id(album?.id) ?? null,
        title,
        artist,
        album: str(album?.title) ?? null,
        coverUrl: str(album?.cover_medium) ?? null,
        score: weight * (1 - skipRate),
        reason,
      });
    };

    for (const [rank, seed] of seeds.entries()) {
      const weight = 1 - rank / (seeds.length * 2);
      const reason = `Porque você ouve ${seed.name}`;
      const found = await this.deezer((api) => api.search("artist", seed.name));
      const match = list(found).find((a) => artistKey(str(a.name) ?? "") === artistKey(seed.name));
      const seedId = id(match?.id);
      if (!seedId) continue;
      const related = list(await this.deezer((api) => api.call(`artist/${seedId}/related`)))
        .filter((a) => !ownedArtists.has(artistKey(str(a.name) ?? "")))
        .slice(0, RELATED_PER_SEED);
      for (const artist of related) {
        const relatedId = id(artist.id);
        if (!relatedId) continue;
        const top = list(await this.deezer((api) => api.artistTop(relatedId))).slice(0, TOP_PER_RELATED);
        for (const track of top) add(track, weight, reason);
      }
      // A rádio do artista mistura ele com parecidos: só os outros artistas interessam.
      for (const track of list(await this.deezer((api) => api.call(`artist/${seedId}/radio`)))) {
        if (!ownedArtists.has(artistKey(str(obj(track.artist)?.name) ?? ""))) add(track, weight * 0.8, reason);
      }
    }

    const picked = this.pick([...candidates.values()]);
    if (picked.length === 0) throw new DiscoverError("Não achei músicas novas desta vez. Tente de novo mais tarde.");
    for (const c of picked) {
      const row = this.db
        .query<{ id: number }, Record<string, string | number | null>>(
          `INSERT INTO discoveries (user_id, deezer_track_id, deezer_album_id, title, artist, album, cover_url, reason,
             status, created_at)
           VALUES ($userId, $deezerId, $albumId, $title, $artist, $album, $coverUrl, $reason, 'pending', $now)
           RETURNING id`,
        )
        .get({
          userId,
          deezerId: c.deezerId,
          albumId: c.albumId,
          title: c.title,
          artist: c.artist,
          album: c.album,
          coverUrl: c.coverUrl,
          reason: c.reason,
          now,
        }) as { id: number };
      try {
        this.downloader.enqueue(
          { type: "track", id: c.deezerId, title: `${c.artist} — ${c.title}` },
          { dir: DISCOVERY_DIR, onDone: (job, paths) => this.downloaded(row.id, job, paths) },
        );
      } catch (error) {
        this.fail(row.id, error instanceof Error ? error.message : String(error));
      }
    }
    return picked.length;
  }

  /** As melhores, com um pouco de sorte no meio e no máximo 2 por artista. */
  private pick(candidates: Candidate[]): Candidate[] {
    const ranked = candidates
      .map((c) => ({ c, order: c.score * (0.7 + Math.random() * 0.6) }))
      .sort((a, b) => b.order - a.order);
    const perArtist = new Map<string, number>();
    const out: Candidate[] = [];
    for (const { c } of ranked) {
      if (out.length >= this.options.count) break;
      const key = artistKey(c.artist);
      if ((perArtist.get(key) ?? 0) >= MAX_PER_ARTIST) continue;
      perArtist.set(key, (perArtist.get(key) ?? 0) + 1);
      out.push(c);
    }
    return out;
  }

  private async downloaded(discoveryId: number, job: DownloadJob, paths: string[]) {
    const trackId = this.trackIdByPaths(paths.filter(isDiscoveryPath));
    if (trackId === null) {
      this.fail(discoveryId, job.error ?? "O Deezer não entregou a música.");
      return;
    }
    this.db
      .query(
        "UPDATE discoveries SET status = 'ready', track_id = $trackId, expires_at = $expires WHERE id = $id AND status = 'pending'",
      )
      .run({ id: discoveryId, trackId, expires: this.now() + DISCOVERY_TTL_MS });
  }

  private fail(discoveryId: number, error: string) {
    this.db
      .query("UPDATE discoveries SET status = 'failed', error = $error WHERE id = $id")
      .run({ id: discoveryId, error });
  }

  private get(userId: number, discoveryId: number): Row {
    const row = this.db
      .query<Row, { id: number; userId: number }>("SELECT * FROM discoveries WHERE id = $id AND user_id = $userId")
      .get({ id: discoveryId, userId });
    if (!row) throw new DiscoverError("Descoberta não encontrada.");
    return row;
  }

  /** "Gostei": baixa o álbum inteiro; a cópia em Descobertas/ sai quando ele chega. */
  keep(userId: number, discoveryId: number): void {
    const row = this.get(userId, discoveryId);
    if (row.status === "keeping" || row.status === "kept") return;
    if (row.status !== "ready") throw new DiscoverError("Esta música ainda não está pronta.");
    const type = row.deezer_album_id ? "album" : "track";
    const target = row.deezer_album_id ?? row.deezer_track_id;
    this.downloader.enqueue(
      { type, id: target, title: row.album ? `${row.artist} — ${row.album}` : `${row.artist} — ${row.title}` },
      { onDone: (job, paths) => this.albumArrived(row.id, job, paths) },
    );
    this.db.query("UPDATE discoveries SET status = 'keeping', error = NULL WHERE id = $id").run({ id: row.id });
  }

  private async albumArrived(discoveryId: number, job: DownloadJob, paths: string[]) {
    const row = this.db.query<Row, { id: number }>("SELECT * FROM discoveries WHERE id = $id").get({ id: discoveryId });
    if (!row) return;
    const fresh = paths.filter((p) => !isDiscoveryPath(p));
    if (fresh.length === 0) {
      this.db
        .query("UPDATE discoveries SET status = 'ready', error = $error WHERE id = $id")
        .run({ id: row.id, error: `Não deu para baixar o álbum: ${job.error ?? "o Deezer não entregou as músicas."}` });
      return;
    }
    const newTracks = this.db
      .query<{ id: number; title: string }, string[]>(
        `SELECT id, title FROM tracks WHERE path IN (${fresh.map(() => "?").join(",")})`,
      )
      .all(...fresh);
    const match = newTracks.find((t) => titleKey(t.title) === titleKey(row.title));
    const old = row.track_id;
    if (old !== null && match) this.remapTrack(old, match.id);
    this.db
      .query(
        "UPDATE discoveries SET status = 'kept', error = NULL, expires_at = NULL, track_id = $trackId WHERE id = $id",
      )
      .run({ id: row.id, trackId: match?.id ?? null });
    if (old !== null) await this.removeCopy(old);
  }

  /** Passa playlists, favoritas, escutas e pulos de uma faixa para outra (antes de apagar a cópia). */
  remapTrack(from: number, to: number) {
    this.db.transaction(() => {
      this.db.query("UPDATE playlist_tracks SET track_id = $to WHERE track_id = $from").run({ from, to });
      this.db
        .query(
          "INSERT OR IGNORE INTO favorites (user_id, track_id, created_at) SELECT user_id, $to, created_at FROM favorites WHERE track_id = $from",
        )
        .run({ from, to });
      this.db.query("UPDATE plays SET track_id = $to WHERE track_id = $from").run({ from, to });
      this.db.query("UPDATE OR IGNORE skips SET track_id = $to WHERE track_id = $from").run({ from, to });
      this.db
        .query("UPDATE discoveries SET track_id = $to WHERE track_id = $from AND status IN ('kept', 'keeping')")
        .run({ from, to });
    })();
  }

  /** "Não gostei": apaga a cópia na hora. */
  async reject(userId: number, discoveryId: number) {
    const row = this.get(userId, discoveryId);
    if (row.status === "kept" || row.status === "keeping") {
      throw new DiscoverError("Esta música já foi para a biblioteca.");
    }
    this.db.query("UPDATE discoveries SET status = 'rejected' WHERE id = $id").run({ id: row.id });
    if (row.track_id !== null) await this.removeCopy(row.track_id);
  }

  /** Apaga as que passaram de 30 dias sem "Gostei". Devolve quantas. */
  async expire(): Promise<number> {
    const rows = this.db
      .query<{ id: number; track_id: number | null }, { now: number }>(
        "SELECT id, track_id FROM discoveries WHERE status = 'ready' AND expires_at <= $now",
      )
      .all({ now: this.now() });
    for (const row of rows) {
      this.db.query("UPDATE discoveries SET status = 'expired' WHERE id = $id").run({ id: row.id });
      if (row.track_id !== null) await this.removeCopy(row.track_id);
    }
    return rows.length;
  }

  /** Apaga o arquivo de Descobertas/, a não ser que outra conta ainda esteja com ele. */
  private async removeCopy(trackId: number) {
    const track = this.db
      .query<{ path: string }, { id: number }>("SELECT path FROM tracks WHERE id = $id")
      .get({ id: trackId });
    if (!track || !isDiscoveryPath(track.path)) return;
    const inUse = this.db
      .query<{ n: number }, { id: number }>(
        `SELECT COUNT(*) AS n FROM discoveries WHERE track_id = $id AND status IN (${ACTIVE.map((s) => `'${s}'`).join(",")})`,
      )
      .get({ id: trackId });
    if (inUse && inUse.n > 0) return;
    await this.library.withScanLock(() => deletePath(this.library, track.path)).catch(() => {});
    // As pastas de artista e álbum que ficaram vazias também saem (a de Descobertas/ fica).
    const parts = track.path.split("/").slice(0, -1);
    while (parts.length > 1) {
      const dir = toAbsolute(this.library.root, parts.join("/"));
      if ((await readdir(dir).catch(() => ["?"])).length > 0) break;
      await rmdir(dir).catch(() => {});
      parts.pop();
    }
  }

  private trackIdByPaths(paths: string[]): number | null {
    if (paths.length === 0) return null;
    const row = this.db
      .query<{ id: number }, string[]>(
        `SELECT id FROM tracks WHERE path IN (${paths.map(() => "?").join(",")}) LIMIT 1`,
      )
      .get(...paths);
    return row?.id ?? null;
  }

  /** "artista<TAB>título" (normalizados) de tudo que a biblioteca já tem, por todos os artistas da faixa. */
  private librarySongs(): Set<string> {
    const rows = this.db
      .query<{ title: string; name: string }, []>(
        `SELECT t.title, a.name FROM tracks t JOIN track_artists ta ON ta.track_id = t.id
         JOIN artists a ON a.id = ta.artist_id WHERE ${notDiscovery()}`,
      )
      .all();
    return new Set(rows.map((r) => `${artistKey(r.name)}\t${titleKey(r.title)}`));
  }

  private skippedArtists(userId: number, now: number): Map<string, number> {
    const rates = artistSkipRates(this.db, userId, now);
    if (rates.size === 0) return new Map();
    const names = this.db
      .query<{ id: number; name: string }, []>("SELECT id, name FROM artists")
      .all()
      .filter((a) => rates.has(a.id));
    return new Map(names.map((a) => [artistKey(a.name), rates.get(a.id) as number]));
  }

  /** Uma chamada ao Deezer; erro vira lista vazia (um artista sem relacionados não para a geração). */
  private async deezer(call: (api: DeezerApi) => Promise<unknown>): Promise<unknown> {
    if (this.options.delayMs) await Bun.sleep(this.options.delayMs);
    try {
      return await call(this.downloader.deezer);
    } catch {
      return { data: [] };
    }
  }
}
