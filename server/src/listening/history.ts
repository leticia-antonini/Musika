import type { DB } from "../db/index.ts";
import { getTracksByIds, type TrackDto } from "../library/catalog.ts";
import { albumKey, artistKey, titleKey } from "./keys.ts";

/**
 * Histórico de escutas por conta. Toda consulta recebe o userId e filtra por ele.
 */

/** Quanto tempo uma escuta guardada no aparelho (sem internet) ainda é aceita. */
export const MAX_PLAY_AGE_MS = 30 * 24 * 3600_000;
const MAX_FUTURE_MS = 5 * 60_000;

export type PlaySource = "musika" | "lastfm";

export interface PlayDto {
  id: number;
  playedAt: number;
  title: string;
  artist: string;
  album: string;
  source: PlaySource;
  /** A faixa da biblioteca, quando a escuta está ligada a uma. */
  track: TrackDto | null;
}

export interface NewPlay {
  trackId: number;
  playedAt?: number;
}

/** Retrato de uma faixa da biblioteca no momento da escuta. */
interface TrackSnapshot {
  title: string;
  artist: string;
  album: string;
  duration: number;
}

function snapshot(db: DB, trackId: number): TrackSnapshot | null {
  return db
    .query<TrackSnapshot, { id: number }>(
      `SELECT t.title, ar.name AS artist, al.title AS album, t.duration
       FROM tracks t JOIN artists ar ON ar.id = t.artist_id JOIN albums al ON al.id = t.album_id
       WHERE t.id = $id`,
    )
    .get({ id: trackId });
}

export interface PlayRow {
  trackId: number | null;
  playedAt: number;
  title: string;
  artist: string;
  album: string;
  duration: number | null;
  source: PlaySource;
}

/** Grava uma escuta já montada; devolve false quando ela já existia (mesmo momento e música). */
export function insertPlay(db: DB, userId: number, p: PlayRow): boolean {
  return (
    db
      .query(
        `INSERT OR IGNORE INTO plays
           (user_id, track_id, played_at, title, artist, album, duration, title_key, artist_key, album_key, source)
         VALUES ($userId, $trackId, $playedAt, $title, $artist, $album, $duration, $titleKey, $artistKey, $albumKey, $source)`,
      )
      .run({
        userId,
        trackId: p.trackId,
        playedAt: p.playedAt,
        title: p.title,
        artist: p.artist,
        album: p.album,
        duration: p.duration,
        titleKey: titleKey(p.title),
        artistKey: artistKey(p.artist),
        albumKey: albumKey(p.album),
        source: p.source,
      }).changes > 0
  );
}

/**
 * Grava escutas do app. As que apontam para faixas que não existem são ignoradas; um `playedAt` fora
 * da janela aceita (muito antigo ou no futuro) vira "agora". Devolve quantas foram gravadas.
 */
export function recordPlays(db: DB, userId: number, plays: NewPlay[], now = Date.now()): number {
  let saved = 0;
  db.transaction(() => {
    for (const p of plays) {
      const snap = snapshot(db, p.trackId);
      if (!snap) continue;
      const at = p.playedAt;
      const playedAt = at !== undefined && at >= now - MAX_PLAY_AGE_MS && at <= now + MAX_FUTURE_MS ? at : now;
      if (insertPlay(db, userId, { ...snap, trackId: p.trackId, playedAt, source: "musika" })) saved++;
    }
  })();
  return saved;
}

/** Escutas da conta, da mais recente para a mais antiga, antes de [before] (ms). */
export function listPlays(db: DB, userId: number, before: number | undefined, limit: number): PlayDto[] {
  const rows = db
    .query<Omit<PlayDto, "track"> & { trackId: number | null }, { userId: number; before: number; limit: number }>(
      `SELECT id, played_at AS playedAt, title, artist, album, source, track_id AS trackId
       FROM plays WHERE user_id = $userId AND played_at < $before
       ORDER BY played_at DESC, id DESC LIMIT $limit`,
    )
    .all({ userId, before: before ?? Number.MAX_SAFE_INTEGER, limit });
  const tracks = new Map(
    getTracksByIds(db, [...new Set(rows.flatMap((r) => (r.trackId === null ? [] : [r.trackId])))]).map((t) => [
      t.id,
      t,
    ]),
  );
  return rows.map(({ trackId, ...r }) => ({ ...r, track: trackId === null ? null : (tracks.get(trackId) ?? null) }));
}

export function deletePlay(db: DB, userId: number, id: number): boolean {
  return db.query("DELETE FROM plays WHERE id = $id AND user_id = $userId").run({ id, userId }).changes > 0;
}

/** Apaga todas as escutas importadas do Last.fm pela conta e esquece até onde a importação chegou. */
export function deleteImported(db: DB, userId: number): number {
  const removed = db.query("DELETE FROM plays WHERE user_id = $userId AND source = 'lastfm'").run({ userId }).changes;
  db.query("UPDATE user_lastfm SET last_uts = 0, imported_at = NULL WHERE user_id = $userId").run({ userId });
  return removed;
}
