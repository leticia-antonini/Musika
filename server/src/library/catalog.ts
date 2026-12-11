import type { DB } from "../db/index.ts";

export const UNKNOWN_ARTIST = "Artista desconhecido";

/** Formato de faixa exposto pela API (plano, fácil de mapear no app). */
export interface TrackDto {
  id: number;
  title: string;
  artistId: number;
  artistName: string;
  albumId: number;
  albumTitle: string;
  albumArtistName: string;
  trackNo: number | null;
  discNo: number | null;
  year: number | null;
  genre: string | null;
  duration: number;
  bitrate: number | null;
  mime: string;
  size: number;
  coverId: string | null;
  path: string;
  folder: string;
  metadataLocked: boolean;
}

export interface AlbumDto {
  id: number;
  title: string;
  artistId: number;
  artistName: string;
  year: number | null;
  coverId: string | null;
  trackCount: number;
  duration: number;
}

export interface ArtistDto {
  id: number;
  name: string;
  albumCount: number;
  trackCount: number;
  coverId: string | null;
}

const TRACK_SELECT = `
  SELECT t.id, t.title, t.artist_id AS artistId, ar.name AS artistName,
         t.album_id AS albumId, al.title AS albumTitle, aar.name AS albumArtistName,
         t.track_no AS trackNo, t.disc_no AS discNo, t.year, t.genre, t.duration, t.bitrate,
         t.mime, t.size, COALESCE(t.cover_id, al.cover_id) AS coverId, t.path, t.folder,
         t.metadata_locked AS metadataLocked
  FROM tracks t
  JOIN artists ar ON ar.id = t.artist_id
  JOIN albums al ON al.id = t.album_id
  JOIN artists aar ON aar.id = al.artist_id`;

const ALBUM_SELECT = `
  SELECT al.id, al.title, al.artist_id AS artistId, ar.name AS artistName, al.year, al.cover_id AS coverId,
         (SELECT COUNT(*) FROM tracks t WHERE t.album_id = al.id) AS trackCount,
         (SELECT COALESCE(SUM(duration), 0) FROM tracks t WHERE t.album_id = al.id) AS duration
  FROM albums al JOIN artists ar ON ar.id = al.artist_id`;

const ARTIST_SELECT = `
  SELECT ar.id, ar.name,
         (SELECT COUNT(*) FROM albums al WHERE al.artist_id = ar.id) AS albumCount,
         (SELECT COUNT(*) FROM tracks t WHERE t.artist_id = ar.id) AS trackCount,
         (SELECT al.cover_id FROM albums al WHERE al.artist_id = ar.id AND al.cover_id IS NOT NULL LIMIT 1) AS coverId
  FROM artists ar`;

type Row = Omit<TrackDto, "metadataLocked"> & { metadataLocked: number };
const toTrack = (r: Row): TrackDto => ({ ...r, metadataLocked: r.metadataLocked === 1 });

export type Page = {
  limit: number;
  offset: number;
};

export function getOrCreateArtist(db: DB, name: string): number {
  const clean = name.trim() || UNKNOWN_ARTIST;
  const row = db
    .query<{ id: number }, { name: string }>("SELECT id FROM artists WHERE name = $name")
    .get({ name: clean });
  if (row) return row.id;
  return (
    db.query<{ id: number }, { name: string }>("INSERT INTO artists (name) VALUES ($name) RETURNING id").get({
      name: clean,
    }) as { id: number }
  ).id;
}

export function getOrCreateAlbum(
  db: DB,
  title: string,
  artistId: number,
  year: number | null,
  coverId: string | null,
): number {
  const row = db
    .query<{ id: number; year: number | null; cover_id: string | null }, { title: string; artistId: number }>(
      "SELECT id, year, cover_id FROM albums WHERE title = $title AND artist_id = $artistId",
    )
    .get({ title, artistId });
  if (row) {
    if ((row.cover_id === null && coverId) || (row.year === null && year)) {
      db.query(
        "UPDATE albums SET cover_id = COALESCE(cover_id, $coverId), year = COALESCE(year, $year) WHERE id = $id",
      ).run({ coverId, year, id: row.id });
    }
    return row.id;
  }
  return (
    db
      .query<{ id: number }, { title: string; artistId: number; year: number | null; coverId: string | null }>(
        "INSERT INTO albums (title, artist_id, year, cover_id) VALUES ($title, $artistId, $year, $coverId) RETURNING id",
      )
      .get({ title, artistId, year, coverId }) as { id: number }
  ).id;
}

/** Remove álbuns e artistas que ficaram sem faixas. */
export function pruneOrphans(db: DB) {
  db.run("DELETE FROM albums WHERE id NOT IN (SELECT DISTINCT album_id FROM tracks)");
  db.run(
    `DELETE FROM artists WHERE id NOT IN (SELECT DISTINCT artist_id FROM tracks)
       AND id NOT IN (SELECT DISTINCT artist_id FROM albums)`,
  );
}

export function getTrack(db: DB, id: number): TrackDto | null {
  const r = db.query<Row, { id: number }>(`${TRACK_SELECT} WHERE t.id = $id`).get({ id });
  return r ? toTrack(r) : null;
}

export function getTracksByIds(db: DB, ids: number[]): TrackDto[] {
  if (ids.length === 0) return [];
  const rows = db.query<Row, number[]>(`${TRACK_SELECT} WHERE t.id IN (${ids.map(() => "?").join(",")})`).all(...ids);
  const byId = new Map(rows.map((r) => [r.id, toTrack(r)]));
  return ids.flatMap((id) => byId.get(id) ?? []);
}

export function listTracks(
  db: DB,
  page: Page,
  filter: { albumId?: number; artistId?: number; folder?: string } = {},
): TrackDto[] {
  const where: string[] = [];
  const params: Record<string, string | number> = { limit: page.limit, offset: page.offset };
  if (filter.albumId !== undefined) {
    where.push("t.album_id = $albumId");
    params.albumId = filter.albumId;
  }
  if (filter.artistId !== undefined) {
    where.push("t.artist_id = $artistId");
    params.artistId = filter.artistId;
  }
  if (filter.folder !== undefined) {
    where.push("t.folder = $folder");
    params.folder = filter.folder;
  }
  const order =
    filter.albumId !== undefined
      ? "ORDER BY COALESCE(t.disc_no, 1), COALESCE(t.track_no, 9999), t.title"
      : "ORDER BY t.title COLLATE NOCASE";
  const sql = `${TRACK_SELECT} ${where.length ? `WHERE ${where.join(" AND ")}` : ""} ${order} LIMIT $limit OFFSET $offset`;
  return db.query<Row, typeof params>(sql).all(params).map(toTrack);
}

export function listAlbums(db: DB, page: Page, filter: { artistId?: number } = {}): AlbumDto[] {
  if (filter.artistId !== undefined) {
    return db
      .query<AlbumDto, { artistId: number; limit: number; offset: number }>(
        `${ALBUM_SELECT} WHERE al.artist_id = $artistId ORDER BY al.year, al.title LIMIT $limit OFFSET $offset`,
      )
      .all({ artistId: filter.artistId, ...page });
  }
  return db
    .query<AlbumDto, Page>(`${ALBUM_SELECT} ORDER BY al.title COLLATE NOCASE LIMIT $limit OFFSET $offset`)
    .all(page);
}

export function getAlbum(db: DB, id: number): AlbumDto | null {
  return db.query<AlbumDto, { id: number }>(`${ALBUM_SELECT} WHERE al.id = $id`).get({ id });
}

export function listArtists(db: DB, page: Page): ArtistDto[] {
  return db
    .query<ArtistDto, Page>(
      `${ARTIST_SELECT} WHERE EXISTS (SELECT 1 FROM tracks t WHERE t.artist_id = ar.id)
          OR EXISTS (SELECT 1 FROM albums al WHERE al.artist_id = ar.id)
       ORDER BY ar.name COLLATE NOCASE LIMIT $limit OFFSET $offset`,
    )
    .all(page);
}

export function getArtist(db: DB, id: number): ArtistDto | null {
  return db.query<ArtistDto, { id: number }>(`${ARTIST_SELECT} WHERE ar.id = $id`).get({ id });
}

function likePattern(q: string) {
  return `%${q.replace(/[\\%_]/g, (m) => `\\${m}`)}%`;
}

export function search(db: DB, q: string, limit: number) {
  const pattern = likePattern(q.trim());
  return {
    tracks: db
      .query<Row, { pattern: string; limit: number }>(
        `${TRACK_SELECT} WHERE t.title LIKE $pattern ESCAPE '\\' OR ar.name LIKE $pattern ESCAPE '\\'
           OR al.title LIKE $pattern ESCAPE '\\'
         ORDER BY t.title COLLATE NOCASE LIMIT $limit`,
      )
      .all({ pattern, limit })
      .map(toTrack),
    albums: db
      .query<AlbumDto, { pattern: string; limit: number }>(
        `${ALBUM_SELECT} WHERE al.title LIKE $pattern ESCAPE '\\' OR ar.name LIKE $pattern ESCAPE '\\'
         ORDER BY al.title COLLATE NOCASE LIMIT $limit`,
      )
      .all({ pattern, limit }),
    artists: db
      .query<ArtistDto, { pattern: string; limit: number }>(
        `${ARTIST_SELECT} WHERE ar.name LIKE $pattern ESCAPE '\\' ORDER BY ar.name COLLATE NOCASE LIMIT $limit`,
      )
      .all({ pattern, limit }),
  };
}

export function libraryStats(db: DB) {
  return db
    .query<{ tracks: number; albums: number; artists: number; duration: number; size: number; users: number }, []>(
      `SELECT (SELECT COUNT(*) FROM tracks) AS tracks, (SELECT COUNT(*) FROM albums) AS albums,
              (SELECT COUNT(*) FROM artists) AS artists,
              (SELECT COALESCE(SUM(duration), 0) FROM tracks) AS duration,
              (SELECT COALESCE(SUM(size), 0) FROM tracks) AS size,
              (SELECT COUNT(*) FROM users) AS users`,
    )
    .get() as { tracks: number; albums: number; artists: number; duration: number; size: number; users: number };
}

/** Álbuns com faixas adicionadas mais recentemente. */
export function recentAlbums(db: DB, limit: number): AlbumDto[] {
  return db
    .query<AlbumDto, { limit: number }>(
      `${ALBUM_SELECT} ORDER BY (SELECT MAX(added_at) FROM tracks t WHERE t.album_id = al.id) DESC LIMIT $limit`,
    )
    .all({ limit });
}

/** Faixas aleatórias, para o "modo aleatório" da biblioteca inteira. */
export function randomTracks(db: DB, limit: number): TrackDto[] {
  return db.query<Row, { limit: number }>(`${TRACK_SELECT} ORDER BY RANDOM() LIMIT $limit`).all({ limit }).map(toTrack);
}

/** Títulos dos álbuns de um artista (como artista do álbum ou de alguma faixa), para marcar o que já existe. */
export function albumTitlesByArtist(db: DB, name: string): string[] {
  return db
    .query<{ title: string }, { name: string }>(
      `SELECT al.title FROM albums al JOIN artists ar ON ar.id = al.artist_id WHERE ar.name = $name
       UNION
       SELECT al.title FROM tracks t JOIN artists ar ON ar.id = t.artist_id JOIN albums al ON al.id = t.album_id
       WHERE ar.name = $name`,
    )
    .all({ name })
    .map((row) => row.title);
}

/** Títulos das faixas de um artista. */
export function trackTitlesByArtist(db: DB, name: string): string[] {
  return db
    .query<{ title: string }, { name: string }>(
      "SELECT DISTINCT t.title FROM tracks t JOIN artists ar ON ar.id = t.artist_id WHERE ar.name = $name",
    )
    .all({ name })
    .map((row) => row.title);
}
