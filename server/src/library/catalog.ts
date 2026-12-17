import type { DB } from "../db/index.ts";

export const UNKNOWN_ARTIST = "Artista desconhecido";

/**
 * Nomes de artista que têm um separador mas são um artista só. Sem isso, "AC/DC" viraria
 * "AC" e "DC". Comparação sem diferenciar maiúsculas.
 */
const SINGLE_ARTIST_NAMES = ["AC/DC"];

/**
 * Separa os créditos de artista de uma faixa em nomes individuais, na ordem, sem repetir.
 * Tags com vários valores já chegam como lista; o resto vem junto num texto só ("A/B", "A; B"),
 * que é como o ffmpeg grava vários artistas ao converter para Opus.
 */
export function splitArtists(values: readonly string[]): string[] {
  const names: string[] = [];
  const seen = new Set<string>();
  for (const value of values) {
    let masked = value;
    const kept: string[] = [];
    for (const name of SINGLE_ARTIST_NAMES) {
      const re = new RegExp(name.replace(/[.*+?^${}()|[\]\\/]/g, "\\$&"), "gi");
      masked = masked.replace(re, (m) => `\uE000${kept.push(m) - 1}\uE001`);
    }
    for (const part of masked.split(/\s*[;/]\s*/)) {
      const name = part.replace(/\uE000(\d+)\uE001/g, (_, i: string) => kept[Number(i)] ?? "").trim();
      const key = name.toLowerCase();
      if (name && !seen.has(key)) {
        seen.add(key);
        names.push(name);
      }
    }
  }
  return names.length ? names : [UNKNOWN_ARTIST];
}

export interface ArtistRefDto {
  id: number;
  name: string;
}

/**
 * Separa por vírgula um crédito como "A, B" (é assim que o deemix grava o artista do álbum quando há
 * mais de um), mas só quando cada parte é um dos artistas da faixa: "Tyler, The Creator" continua inteiro.
 */
export function splitCommaCredit(value: string, trackArtists: readonly string[]): string[] {
  const parts = value
    .split(",")
    .map((p) => p.trim())
    .filter(Boolean);
  const known = new Set(trackArtists.map((a) => a.toLowerCase()));
  return parts.length > 1 && parts.every((p) => known.has(p.toLowerCase())) ? parts : [value];
}

/** Formato de faixa exposto pela API (plano, fácil de mapear no app). */
export interface TrackDto {
  id: number;
  title: string;
  /** Artista principal (o primeiro de `artists`). */
  artistId: number;
  /** Todos os artistas da faixa juntos, para exibir ("A, B"). */
  artistName: string;
  /** Artistas da faixa, na ordem das tags. */
  artists: ArtistRefDto[];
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

/**
 * Pasta das músicas do Descobrir (smart/discover.ts). Ficam fora de álbuns, artistas, busca e
 * aleatório até a pessoa gostar (aí o álbum inteiro é baixado no lugar de sempre).
 */
export const DISCOVERY_DIR = "Descobertas";
export const isDiscoveryPath = (path: string) => path.startsWith(`${DISCOVERY_DIR}/`);
/** Condição SQL: a faixa `alias` não é do Descobrir. */
export const notDiscovery = (alias = "t") => `${alias}.path NOT LIKE '${DISCOVERY_DIR}/%'`;
const VISIBLE_ALBUM = `EXISTS (SELECT 1 FROM tracks vt WHERE vt.album_id = al.id AND ${notDiscovery("vt")})`;
const VISIBLE_ARTIST = `(EXISTS (SELECT 1 FROM track_artists ta JOIN tracks vt ON vt.id = ta.track_id
    WHERE ta.artist_id = ar.id AND ${notDiscovery("vt")})
  OR EXISTS (SELECT 1 FROM albums al WHERE al.artist_id = ar.id AND ${VISIBLE_ALBUM}))`;

const TRACK_SELECT = `
  SELECT t.id, t.title, t.artist_id AS artistId,
         COALESCE((SELECT group_concat(name, ', ') FROM (
           SELECT a.name FROM track_artists ta JOIN artists a ON a.id = ta.artist_id
           WHERE ta.track_id = t.id ORDER BY ta.position)), ar.name) AS artistName,
         (SELECT json_group_array(json_object('id', id, 'name', name)) FROM (
           SELECT a.id, a.name FROM track_artists ta JOIN artists a ON a.id = ta.artist_id
           WHERE ta.track_id = t.id ORDER BY ta.position)) AS artists,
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
         (SELECT COUNT(*) FROM tracks t WHERE t.album_id = al.id AND ${notDiscovery()}) AS trackCount,
         (SELECT COALESCE(SUM(duration), 0) FROM tracks t WHERE t.album_id = al.id AND ${notDiscovery()}) AS duration
  FROM albums al JOIN artists ar ON ar.id = al.artist_id`;

const ARTIST_SELECT = `
  SELECT ar.id, ar.name,
         (SELECT COUNT(*) FROM albums al WHERE al.artist_id = ar.id AND ${VISIBLE_ALBUM}) AS albumCount,
         (SELECT COUNT(*) FROM track_artists ta JOIN tracks t ON t.id = ta.track_id
          WHERE ta.artist_id = ar.id AND ${notDiscovery()}) AS trackCount,
         COALESCE(
           (SELECT al.cover_id FROM albums al WHERE al.artist_id = ar.id AND al.cover_id IS NOT NULL LIMIT 1),
           (SELECT COALESCE(t.cover_id, al.cover_id) FROM track_artists ta JOIN tracks t ON t.id = ta.track_id
              JOIN albums al ON al.id = t.album_id
            WHERE ta.artist_id = ar.id AND COALESCE(t.cover_id, al.cover_id) IS NOT NULL LIMIT 1)
         ) AS coverId
  FROM artists ar`;

type Row = Omit<TrackDto, "metadataLocked" | "artists"> & { metadataLocked: number; artists: string | null };
const toTrack = (r: Row): TrackDto => {
  const artists = JSON.parse(r.artists ?? "[]") as ArtistRefDto[];
  return {
    ...r,
    artists: artists.length ? artists : [{ id: r.artistId, name: r.artistName }],
    metadataLocked: r.metadataLocked === 1,
  };
};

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

/** Liga a faixa aos artistas (ids na ordem) e aponta `tracks.artist_id` para o primeiro. */
export function setTrackArtists(db: DB, trackId: number, artistIds: readonly number[]) {
  const ids = [...new Set(artistIds)];
  if (ids.length === 0) throw new Error("Uma faixa precisa de pelo menos um artista.");
  db.query("DELETE FROM track_artists WHERE track_id = $trackId").run({ trackId });
  const insert = db.query(
    "INSERT INTO track_artists (track_id, artist_id, position) VALUES ($trackId, $artistId, $position)",
  );
  ids.forEach((artistId, position) => {
    insert.run({ trackId, artistId, position });
  });
  db.query("UPDATE tracks SET artist_id = $artistId WHERE id = $trackId").run({ trackId, artistId: ids[0] as number });
}

/**
 * Corrige artistas criados com vários nomes juntos ("A/B"): as faixas passam a apontar para cada
 * um e os álbuns para o primeiro. Usado na migração; também vale para faixas travadas, que a
 * varredura não relê.
 */
export function splitExistingArtists(db: DB) {
  const joined = db
    .query<{ id: number; name: string }, []>("SELECT id, name FROM artists")
    .all()
    .filter((a) => splitArtists([a.name]).length > 1);
  if (joined.length === 0) return;
  const ids = new Set(joined.map((a) => a.id));

  const trackIds = db
    .query<{ track_id: number }, []>(
      `SELECT DISTINCT track_id FROM track_artists WHERE artist_id IN (${[...ids].join(",")})`,
    )
    .all()
    .map((r) => r.track_id);
  const linked = db.query<{ name: string }, { trackId: number }>(
    `SELECT a.name FROM track_artists ta JOIN artists a ON a.id = ta.artist_id
     WHERE ta.track_id = $trackId ORDER BY ta.position`,
  );
  for (const trackId of trackIds) {
    const names = splitArtists(linked.all({ trackId }).map((r) => r.name));
    setTrackArtists(
      db,
      trackId,
      names.map((name) => getOrCreateArtist(db, name)),
    );
  }

  const albums = db
    .query<{ id: number; title: string; name: string; year: number | null; cover_id: string | null }, []>(
      `SELECT al.id, al.title, ar.name, al.year, al.cover_id FROM albums al JOIN artists ar ON ar.id = al.artist_id
       WHERE al.artist_id IN (${[...ids].join(",")})`,
    )
    .all();
  for (const album of albums) {
    const artistId = getOrCreateArtist(db, splitArtists([album.name])[0] as string);
    const target = getOrCreateAlbum(db, album.title, artistId, album.year, album.cover_id);
    db.query("UPDATE tracks SET album_id = $target WHERE album_id = $id").run({ target, id: album.id });
  }
  pruneOrphans(db);
}

/**
 * Corrige álbuns cujo artista é "A, B" (vários artistas juntos por vírgula): o álbum passa para o
 * primeiro, desde que todos sejam artistas das faixas do álbum. Usado na migração.
 */
export function splitCommaAlbumArtists(db: DB) {
  const albums = db
    .query<{ id: number; title: string; name: string; year: number | null; cover_id: string | null }, []>(
      `SELECT al.id, al.title, ar.name, al.year, al.cover_id FROM albums al JOIN artists ar ON ar.id = al.artist_id
       WHERE ar.name LIKE '%,%'`,
    )
    .all();
  const trackArtists = db.query<{ name: string }, { albumId: number }>(
    `SELECT DISTINCT a.name FROM tracks t JOIN track_artists ta ON ta.track_id = t.id
       JOIN artists a ON a.id = ta.artist_id WHERE t.album_id = $albumId`,
  );
  for (const album of albums) {
    const names = trackArtists.all({ albumId: album.id }).map((r) => r.name);
    const parts = splitCommaCredit(album.name, names);
    if (parts.length < 2) continue;
    const artistId = getOrCreateArtist(db, parts[0] as string);
    const target = getOrCreateAlbum(db, album.title, artistId, album.year, album.cover_id);
    db.query("UPDATE tracks SET album_id = $target WHERE album_id = $id").run({ target, id: album.id });
  }
  pruneOrphans(db);
}

/** Remove álbuns e artistas que ficaram sem faixas. */
export function pruneOrphans(db: DB) {
  db.run("DELETE FROM albums WHERE id NOT IN (SELECT DISTINCT album_id FROM tracks)");
  db.run(
    `DELETE FROM artists WHERE id NOT IN (SELECT DISTINCT artist_id FROM tracks)
       AND id NOT IN (SELECT DISTINCT artist_id FROM track_artists)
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
    where.push("EXISTS (SELECT 1 FROM track_artists ta WHERE ta.track_id = t.id AND ta.artist_id = $artistId)");
    params.artistId = filter.artistId;
  }
  if (filter.folder !== undefined) {
    where.push("t.folder = $folder");
    params.folder = filter.folder;
  } else {
    where.push(notDiscovery());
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
        `${ALBUM_SELECT} WHERE al.artist_id = $artistId AND ${VISIBLE_ALBUM} ORDER BY al.year, al.title LIMIT $limit OFFSET $offset`,
      )
      .all({ artistId: filter.artistId, ...page });
  }
  return db
    .query<AlbumDto, Page>(
      `${ALBUM_SELECT} WHERE ${VISIBLE_ALBUM} ORDER BY al.title COLLATE NOCASE LIMIT $limit OFFSET $offset`,
    )
    .all(page);
}

export function getAlbum(db: DB, id: number): AlbumDto | null {
  return db.query<AlbumDto, { id: number }>(`${ALBUM_SELECT} WHERE al.id = $id`).get({ id });
}

export function listArtists(db: DB, page: Page): ArtistDto[] {
  return db
    .query<ArtistDto, Page>(
      `${ARTIST_SELECT} WHERE ${VISIBLE_ARTIST}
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
        `${TRACK_SELECT} WHERE (t.title LIKE $pattern ESCAPE '\\' OR al.title LIKE $pattern ESCAPE '\\'
           OR EXISTS (SELECT 1 FROM track_artists ta JOIN artists a ON a.id = ta.artist_id
                      WHERE ta.track_id = t.id AND a.name LIKE $pattern ESCAPE '\\'))
           AND ${notDiscovery()}
         ORDER BY t.title COLLATE NOCASE LIMIT $limit`,
      )
      .all({ pattern, limit })
      .map(toTrack),
    albums: db
      .query<AlbumDto, { pattern: string; limit: number }>(
        `${ALBUM_SELECT} WHERE (al.title LIKE $pattern ESCAPE '\\' OR ar.name LIKE $pattern ESCAPE '\\')
           AND ${VISIBLE_ALBUM}
         ORDER BY al.title COLLATE NOCASE LIMIT $limit`,
      )
      .all({ pattern, limit }),
    artists: db
      .query<ArtistDto, { pattern: string; limit: number }>(
        `${ARTIST_SELECT} WHERE ar.name LIKE $pattern ESCAPE '\\' AND ${VISIBLE_ARTIST} ORDER BY ar.name COLLATE NOCASE LIMIT $limit`,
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
      `${ALBUM_SELECT} WHERE ${VISIBLE_ALBUM}
       ORDER BY (SELECT MAX(added_at) FROM tracks t WHERE t.album_id = al.id AND ${notDiscovery()}) DESC LIMIT $limit`,
    )
    .all({ limit });
}

/** Faixas aleatórias, para o "modo aleatório" da biblioteca inteira. */
export function randomTracks(db: DB, limit: number): TrackDto[] {
  return db
    .query<Row, { limit: number }>(`${TRACK_SELECT} WHERE ${notDiscovery()} ORDER BY RANDOM() LIMIT $limit`)
    .all({ limit })
    .map(toTrack);
}

/** Títulos dos álbuns de um artista (como artista do álbum ou de alguma faixa), para marcar o que já existe. */
export function albumTitlesByArtist(db: DB, name: string): string[] {
  return db
    .query<{ title: string }, { name: string }>(
      `SELECT al.title FROM albums al JOIN artists ar ON ar.id = al.artist_id WHERE ar.name = $name AND ${VISIBLE_ALBUM}
       UNION
       SELECT al.title FROM track_artists ta JOIN artists ar ON ar.id = ta.artist_id
         JOIN tracks t ON t.id = ta.track_id JOIN albums al ON al.id = t.album_id
       WHERE ar.name = $name AND ${notDiscovery()}`,
    )
    .all({ name })
    .map((row) => row.title);
}

/** Títulos das faixas de um artista. */
export function trackTitlesByArtist(db: DB, name: string): string[] {
  return db
    .query<{ title: string }, { name: string }>(
      `SELECT DISTINCT t.title FROM track_artists ta JOIN artists ar ON ar.id = ta.artist_id
         JOIN tracks t ON t.id = ta.track_id WHERE ar.name = $name AND ${notDiscovery()}`,
    )
    .all({ name })
    .map((row) => row.title);
}
