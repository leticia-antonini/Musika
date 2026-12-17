import type { DB } from "../db/index.ts";
import { type Downloader, titleKey } from "../downloader.ts";
import { albumTitlesByArtist } from "../library/catalog.ts";
import { artistKey } from "../listening/keys.ts";
import { topArtists } from "../listening/stats.ts";

/**
 * Lançamentos dos artistas que a conta mais ouve (90 dias): álbuns, EPs e singles do Deezer lançados
 * nos últimos 30 dias que a biblioteca não tem. A busca roda quando a lista é pedida e está velha
 * (uma vez por semana), em segundo plano; a resposta mostra o que já foi achado.
 */

const SEED_DAYS = 90;
const SEED_ARTISTS = 30;
const RECENT_DAYS = 30;
const STALE_MS = 7 * 86_400_000;

export interface ReleaseDto {
  id: number;
  deezerAlbumId: string;
  artist: string;
  title: string;
  coverUrl: string | null;
  recordType: string;
  releaseDate: string;
  status: "new" | "downloading" | "downloaded" | "dismissed";
}

interface Row {
  id: number;
  deezer_album_id: string;
  artist: string;
  title: string;
  cover_url: string | null;
  record_type: string;
  release_date: string;
  status: ReleaseDto["status"];
}

type Json = Record<string, unknown>;
const obj = (v: unknown): Json | undefined =>
  typeof v === "object" && v !== null && !Array.isArray(v) ? (v as Json) : undefined;
const str = (v: unknown) => (typeof v === "string" && v ? v : undefined);
const list = (body: unknown): Json[] => {
  const data = obj(body)?.data;
  return Array.isArray(data)
    ? data.flatMap((d): Json[] => {
        const o = obj(d);
        return o ? [o] : [];
      })
    : [];
};

export class ReleaseError extends Error {}

export class Releases {
  private readonly scanning = new Set<number>();

  constructor(
    private readonly db: DB,
    private readonly downloader: Pick<Downloader, "enabled" | "enqueue" | "deezer">,
    private readonly options: { delayMs?: number; now?: () => number } = {},
  ) {}

  private now() {
    return this.options.now?.() ?? Date.now();
  }

  /** Os lançamentos ainda sem resposta; se a última busca for velha, começa outra em segundo plano. */
  list(userId: number): ReleaseDto[] {
    const last = this.db
      .query<{ value: number }, { key: string }>("SELECT value FROM smart_state WHERE key = $key")
      .get({ key: `releases:${userId}` })?.value;
    if (last === undefined || this.now() - last > STALE_MS) this.start(userId);
    return this.db
      .query<Row, { userId: number }>(
        `SELECT * FROM releases WHERE user_id = $userId AND status IN ('new', 'downloading')
         ORDER BY release_date DESC, id DESC`,
      )
      .all({ userId })
      .filter((r) => r.status === "downloading" || !this.owned(r.artist, r.title))
      .map(toDto);
  }

  start(userId: number) {
    if (this.scanning.has(userId)) return;
    this.scanning.add(userId);
    this.db
      .query("INSERT INTO smart_state (key, value) VALUES ($key, $now) ON CONFLICT(key) DO UPDATE SET value = $now")
      .run({ key: `releases:${userId}`, now: this.now() });
    void this.scan(userId)
      .catch((error) => console.error("Lançamentos:", error))
      .finally(() => this.scanning.delete(userId));
  }

  /** Procura lançamentos novos; devolve quantos entraram. */
  async scan(userId: number): Promise<number> {
    const now = this.now();
    const artists = topArtists(
      this.db,
      userId,
      { from: now - SEED_DAYS * 86_400_000, to: now + 60_000, utcOffset: 0 },
      { limit: SEED_ARTISTS, offset: 0 },
    );
    const since = new Date(now - RECENT_DAYS * 86_400_000).toISOString().slice(0, 10);
    const today = new Date(now).toISOString().slice(0, 10);
    let added = 0;
    for (const seed of artists) {
      const found = list(await this.deezer(() => this.downloader.deezer.search("artist", seed.name)));
      const match = found.find((a) => artistKey(str(a.name) ?? "") === artistKey(seed.name));
      const deezerId = typeof match?.id === "number" ? String(match.id) : undefined;
      const name = str(match?.name);
      if (!deezerId || !name) continue;
      for (const album of list(await this.deezer(() => this.downloader.deezer.artistAlbums(deezerId)))) {
        const id = typeof album.id === "number" ? String(album.id) : undefined;
        const title = str(album.title);
        const date = str(album.release_date) ?? "";
        if (!id || !title || date < since || date > today) continue;
        if (this.owned(name, title)) continue;
        const result = this.db
          .query(
            `INSERT OR IGNORE INTO releases (user_id, deezer_album_id, artist, title, cover_url, record_type, release_date,
               status, found_at)
             VALUES ($userId, $id, $artist, $title, $cover, $type, $date, 'new', $now)`,
          )
          .run({
            userId,
            id,
            artist: name,
            title,
            cover: str(album.cover_medium) ?? null,
            type: str(album.record_type) ?? "album",
            date,
            now,
          });
        added += result.changes;
      }
    }
    return added;
  }

  /** Baixa o lançamento para a biblioteca (só admin, conferido na rota). */
  download(userId: number, id: number): ReleaseDto {
    const row = this.get(userId, id);
    if (row.status === "downloading") return toDto(row);
    this.downloader.enqueue(
      { type: "album", id: row.deezer_album_id, title: `${row.artist} — ${row.title}` },
      {
        onDone: (_job, paths) => {
          this.db
            .query("UPDATE releases SET status = $status WHERE id = $id")
            .run({ id: row.id, status: paths.length ? "downloaded" : "new" });
        },
      },
    );
    this.db.query("UPDATE releases SET status = 'downloading' WHERE id = $id").run({ id: row.id });
    return toDto({ ...row, status: "downloading" });
  }

  dismiss(userId: number, id: number) {
    const row = this.get(userId, id);
    this.db.query("UPDATE releases SET status = 'dismissed' WHERE id = $id").run({ id: row.id });
  }

  private get(userId: number, id: number): Row {
    const row = this.db
      .query<Row, { id: number; userId: number }>("SELECT * FROM releases WHERE id = $id AND user_id = $userId")
      .get({ id, userId });
    if (!row) throw new ReleaseError("Lançamento não encontrado.");
    return row;
  }

  private owned(artist: string, title: string) {
    const key = titleKey(title);
    return albumTitlesByArtist(this.db, artist).some((t) => titleKey(t) === key);
  }

  private async deezer(call: () => Promise<unknown>): Promise<unknown> {
    if (this.options.delayMs) await Bun.sleep(this.options.delayMs);
    try {
      return await call();
    } catch {
      return { data: [] };
    }
  }
}

function toDto(r: Row): ReleaseDto {
  return {
    id: r.id,
    deezerAlbumId: r.deezer_album_id,
    artist: r.artist,
    title: r.title,
    coverUrl: r.cover_url,
    recordType: r.record_type,
    releaseDate: r.release_date,
    status: r.status,
  };
}
