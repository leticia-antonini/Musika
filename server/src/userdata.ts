import type { DB } from "./db/index.ts";
import { getTracksByIds, type TrackDto } from "./library/catalog.ts";

/**
 * Dados por conta (playlists, favoritos, histórico). Toda consulta aqui recebe o userId
 * e filtra por ele: é isso que isola as contas umas das outras.
 */

export interface PlaylistDto {
  id: number;
  name: string;
  trackCount: number;
  duration: number;
  coverId: string | null;
  createdAt: number;
  updatedAt: number;
}

const PLAYLIST_SELECT = `
  SELECT p.id, p.name, p.created_at AS createdAt, p.updated_at AS updatedAt,
         (SELECT COUNT(*) FROM playlist_tracks pt WHERE pt.playlist_id = p.id) AS trackCount,
         (SELECT COALESCE(SUM(t.duration), 0) FROM playlist_tracks pt JOIN tracks t ON t.id = pt.track_id
            WHERE pt.playlist_id = p.id) AS duration,
         (SELECT COALESCE(t.cover_id, al.cover_id) FROM playlist_tracks pt JOIN tracks t ON t.id = pt.track_id
            JOIN albums al ON al.id = t.album_id
            WHERE pt.playlist_id = p.id AND COALESCE(t.cover_id, al.cover_id) IS NOT NULL
            ORDER BY pt.position LIMIT 1) AS coverId
  FROM playlists p`;

export function listPlaylists(db: DB, userId: number): PlaylistDto[] {
  return db
    .query<PlaylistDto, { userId: number }>(
      `${PLAYLIST_SELECT} WHERE p.user_id = $userId ORDER BY p.name COLLATE NOCASE`,
    )
    .all({ userId });
}

export function getPlaylist(db: DB, userId: number, id: number): (PlaylistDto & { tracks: TrackDto[] }) | null {
  const playlist = db
    .query<PlaylistDto, { userId: number; id: number }>(`${PLAYLIST_SELECT} WHERE p.user_id = $userId AND p.id = $id`)
    .get({ userId, id });
  if (!playlist) return null;
  const ids = db
    .query<{ track_id: number }, { id: number }>(
      "SELECT track_id FROM playlist_tracks WHERE playlist_id = $id ORDER BY position",
    )
    .all({ id })
    .map((r) => r.track_id);
  return { ...playlist, tracks: getTracksByIds(db, ids) };
}

function existingTrackIds(db: DB, ids: number[]): number[] {
  if (ids.length === 0) return [];
  const found = new Set(
    db
      .query<{ id: number }, number[]>(`SELECT id FROM tracks WHERE id IN (${ids.map(() => "?").join(",")})`)
      .all(...ids)
      .map((r) => r.id),
  );
  return ids.filter((id) => found.has(id));
}

function writeTracks(db: DB, playlistId: number, trackIds: number[]) {
  db.query("DELETE FROM playlist_tracks WHERE playlist_id = $playlistId").run({ playlistId });
  const ins = db.query(
    "INSERT INTO playlist_tracks (playlist_id, position, track_id) VALUES ($playlistId, $position, $trackId)",
  );
  existingTrackIds(db, trackIds).forEach((trackId, position) => {
    ins.run({ playlistId, position, trackId });
  });
}

export function createPlaylist(db: DB, userId: number, name: string, trackIds: number[] = []): number {
  return db.transaction(() => {
    const now = Date.now();
    const { id } = db
      .query<{ id: number }, { userId: number; name: string; now: number }>(
        "INSERT INTO playlists (user_id, name, created_at, updated_at) VALUES ($userId, $name, $now, $now) RETURNING id",
      )
      .get({ userId, name, now }) as { id: number };
    writeTracks(db, id, trackIds);
    return id;
  })();
}

/** Atualiza nome e/ou a lista completa de faixas (a ordem do array é a ordem da playlist). */
export function updatePlaylist(
  db: DB,
  userId: number,
  id: number,
  patch: { name?: string; trackIds?: number[] },
): boolean {
  return db.transaction(() => {
    const owned = db
      .query<{ id: number }, { id: number; userId: number }>(
        "SELECT id FROM playlists WHERE id = $id AND user_id = $userId",
      )
      .get({ id, userId });
    if (!owned) return false;
    if (patch.name !== undefined)
      db.query("UPDATE playlists SET name = $name WHERE id = $id").run({ name: patch.name, id });
    if (patch.trackIds !== undefined) writeTracks(db, id, patch.trackIds);
    db.query("UPDATE playlists SET updated_at = $now WHERE id = $id").run({ now: Date.now(), id });
    return true;
  })();
}

export function appendToPlaylist(db: DB, userId: number, id: number, trackIds: number[]): boolean {
  const current = getPlaylist(db, userId, id);
  if (!current) return false;
  return updatePlaylist(db, userId, id, { trackIds: [...current.tracks.map((t) => t.id), ...trackIds] });
}

export function deletePlaylist(db: DB, userId: number, id: number): boolean {
  return db.query("DELETE FROM playlists WHERE id = $id AND user_id = $userId").run({ id, userId }).changes > 0;
}

export function listFavorites(db: DB, userId: number): TrackDto[] {
  const ids = db
    .query<{ track_id: number }, { userId: number }>(
      "SELECT track_id FROM favorites WHERE user_id = $userId ORDER BY created_at DESC",
    )
    .all({ userId })
    .map((r) => r.track_id);
  return getTracksByIds(db, ids);
}

export function favoriteIds(db: DB, userId: number): number[] {
  return db
    .query<{ track_id: number }, { userId: number }>("SELECT track_id FROM favorites WHERE user_id = $userId")
    .all({ userId })
    .map((r) => r.track_id);
}

export function setFavorite(db: DB, userId: number, trackId: number, favorite: boolean): boolean {
  if (existingTrackIds(db, [trackId]).length === 0) return false;
  if (favorite) {
    db.query("INSERT OR IGNORE INTO favorites (user_id, track_id, created_at) VALUES ($userId, $trackId, $now)").run({
      userId,
      trackId,
      now: Date.now(),
    });
  } else {
    db.query("DELETE FROM favorites WHERE user_id = $userId AND track_id = $trackId").run({ userId, trackId });
  }
  return true;
}

export function recordPlay(db: DB, userId: number, trackId: number): boolean {
  if (existingTrackIds(db, [trackId]).length === 0) return false;
  db.query("INSERT INTO plays (user_id, track_id, played_at) VALUES ($userId, $trackId, $now)").run({
    userId,
    trackId,
    now: Date.now(),
  });
  return true;
}

/** Faixas tocadas recentemente, sem repetição, da mais recente para a mais antiga. */
export function recentlyPlayed(db: DB, userId: number, limit: number): TrackDto[] {
  const ids = db
    .query<{ track_id: number }, { userId: number; limit: number }>(
      `SELECT track_id FROM plays WHERE user_id = $userId GROUP BY track_id ORDER BY MAX(played_at) DESC LIMIT $limit`,
    )
    .all({ userId, limit })
    .map((r) => r.track_id);
  return getTracksByIds(db, ids);
}

/** Faixas mais tocadas pela conta. */
export function mostPlayed(db: DB, userId: number, limit: number): TrackDto[] {
  const ids = db
    .query<{ track_id: number }, { userId: number; limit: number }>(
      `SELECT track_id FROM plays WHERE user_id = $userId GROUP BY track_id ORDER BY COUNT(*) DESC, MAX(played_at) DESC
       LIMIT $limit`,
    )
    .all({ userId, limit })
    .map((r) => r.track_id);
  return getTracksByIds(db, ids);
}
