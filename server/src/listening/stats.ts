import type { DB } from "../db/index.ts";
import { getAlbum, getArtist, getTracksByIds, type TrackDto } from "../library/catalog.ts";
import { artistKey } from "./keys.ts";

/**
 * Estatísticas de escuta de uma conta num período. Toda consulta filtra por user_id e pelo intervalo
 * [from, to) em ms. O app manda `utcOffset` (minutos, ex.: -180) para agrupar por dia/hora no fuso dele.
 */

/** Duração usada para escutas sem duração conhecida (importadas que não estão na biblioteca). */
export const ESTIMATED_DURATION = 210;

export interface Range {
  from: number;
  to: number;
  /** Minutos somados ao UTC para chegar na hora local. */
  utcOffset: number;
}

export interface Totals {
  plays: number;
  seconds: number;
  /** Parte do tempo foi estimada (escutas sem duração). */
  estimated: boolean;
  tracks: number;
  artists: number;
  albums: number;
  /** Dias com pelo menos uma escuta. */
  days: number;
}

export interface TopArtist {
  key: string;
  name: string;
  plays: number;
  seconds: number;
  artistId: number | null;
  coverId: string | null;
}

export interface TopAlbum {
  key: string;
  title: string;
  artist: string;
  plays: number;
  seconds: number;
  albumId: number | null;
  coverId: string | null;
}

export interface TopTrack {
  key: string;
  title: string;
  artist: string;
  album: string;
  plays: number;
  seconds: number;
  track: TrackDto | null;
}

export type TimeUnit = "day" | "month" | "year";

export interface Bucket {
  /** "2026-12-17", "2026-12" ou "2026", na hora local. */
  key: string;
  plays: number;
  seconds: number;
}

export interface Overview {
  from: number;
  to: number;
  totals: Totals;
  /** O mesmo período imediatamente antes (null em "sempre"). */
  previous: Totals | null;
  topArtists: TopArtist[];
  topAlbums: TopAlbum[];
  topTracks: TopTrack[];
  timeline: { unit: TimeUnit; buckets: Bucket[] };
  /** Escutas por hora do dia (0–23). */
  hours: number[];
  /** Escutas por dia da semana, segunda = 0. */
  weekdays: number[];
  /** Artistas ouvidos pela primeira vez no período. */
  newArtists: number;
}

export type TopKind = "artists" | "albums" | "tracks";

const DAY_MS = 86_400_000;

/** `plays p LEFT JOIN tracks t` filtrado pela conta e pelo intervalo. */
const FROM_RANGE = `
  FROM plays p LEFT JOIN tracks t ON t.id = p.track_id
  WHERE p.user_id = $userId AND p.played_at >= $from AND p.played_at < $to`;
const SECONDS = `COALESCE(p.duration, t.duration, ${ESTIMATED_DURATION})`;
/** Segundos locais (para strftime) a partir de played_at. */
const LOCAL = "(p.played_at / 1000 + $offset)";

type Params = { userId: number; from: number; to: number };
type OffsetParams = Params & { offset: number };

const params = (userId: number, r: { from: number; to: number }): Params => ({ userId, from: r.from, to: r.to });
const offsetParams = (userId: number, r: Range): OffsetParams => ({ ...params(userId, r), offset: r.utcOffset * 60 });

export function totals(db: DB, userId: number, range: Range): Totals {
  const row = db
    .query<Omit<Totals, "estimated"> & { estimated: number }, OffsetParams>(
      `SELECT COUNT(*) AS plays, COALESCE(SUM(${SECONDS}), 0) AS seconds,
              COALESCE(MAX(p.duration IS NULL AND t.duration IS NULL), 0) AS estimated,
              COUNT(DISTINCT p.artist_key || char(9) || p.title_key) AS tracks,
              COUNT(DISTINCT p.artist_key) AS artists,
              COUNT(DISTINCT CASE WHEN p.album_key <> '' THEN p.artist_key || char(9) || p.album_key END) AS albums,
              COUNT(DISTINCT strftime('%Y-%m-%d', ${LOCAL}, 'unixepoch')) AS days
       ${FROM_RANGE}`,
    )
    .get(offsetParams(userId, range));
  return {
    plays: row?.plays ?? 0,
    seconds: Math.round(row?.seconds ?? 0),
    estimated: row?.estimated === 1,
    tracks: row?.tracks ?? 0,
    artists: row?.artists ?? 0,
    albums: row?.albums ?? 0,
    days: row?.days ?? 0,
  };
}

/** Artistas da biblioteca por chave normalizada, para ligar o top ao artista certo. */
function libraryArtists(db: DB): Map<string, number> {
  const map = new Map<string, number>();
  for (const a of db.query<{ id: number; name: string }, []>("SELECT id, name FROM artists ORDER BY id").all()) {
    const key = artistKey(a.name);
    if (!map.has(key)) map.set(key, a.id);
  }
  return map;
}

type Page = { limit: number; offset: number };

export function topArtists(db: DB, userId: number, range: Range, page: Page): TopArtist[] {
  const rows = db
    .query<{ key: string; name: string; plays: number; seconds: number }, Params & Page>(
      // `p.artist` sai da linha do MAX(played_at): o nome mais recente.
      `SELECT p.artist_key AS key, p.artist AS name, MAX(p.played_at) AS last, COUNT(*) AS plays,
              SUM(${SECONDS}) AS seconds
       ${FROM_RANGE}
       GROUP BY p.artist_key ORDER BY plays DESC, last DESC LIMIT $limit OFFSET $offset`,
    )
    .all({ ...params(userId, range), ...page });
  if (rows.length === 0) return [];
  const library = libraryArtists(db);
  return rows.map((r) => {
    const artistId = library.get(r.key) ?? null;
    const artist = artistId === null ? null : getArtist(db, artistId);
    return {
      key: r.key,
      name: r.name,
      plays: r.plays,
      seconds: Math.round(r.seconds),
      artistId: artist?.id ?? null,
      coverId: artist?.coverId ?? null,
    };
  });
}

export function topAlbums(db: DB, userId: number, range: Range, page: Page): TopAlbum[] {
  const rows = db
    .query<
      { key: string; title: string; artist: string; plays: number; seconds: number; albumId: number | null },
      Params & Page
    >(
      `SELECT p.artist_key || char(9) || p.album_key AS key, p.album AS title, p.artist,
              MAX(p.played_at) AS last, COUNT(*) AS plays, SUM(${SECONDS}) AS seconds,
              (SELECT t2.album_id FROM plays p2 JOIN tracks t2 ON t2.id = p2.track_id
               WHERE p2.user_id = $userId AND p2.artist_key = p.artist_key AND p2.album_key = p.album_key
               GROUP BY t2.album_id ORDER BY COUNT(*) DESC LIMIT 1) AS albumId
       ${FROM_RANGE} AND p.album_key <> ''
       GROUP BY p.artist_key, p.album_key ORDER BY plays DESC, last DESC LIMIT $limit OFFSET $offset`,
    )
    .all({ ...params(userId, range), ...page });
  return rows.map((r) => {
    const album = r.albumId === null ? null : getAlbum(db, r.albumId);
    return {
      key: r.key,
      title: album?.title ?? r.title,
      artist: album?.artistName ?? r.artist,
      plays: r.plays,
      seconds: Math.round(r.seconds),
      albumId: album?.id ?? null,
      coverId: album?.coverId ?? null,
    };
  });
}

export function topTracks(db: DB, userId: number, range: Range, page: Page): TopTrack[] {
  const rows = db
    .query<
      {
        key: string;
        title: string;
        artist: string;
        album: string;
        plays: number;
        seconds: number;
        trackId: number | null;
      },
      Params & Page
    >(
      `SELECT p.artist_key || char(9) || p.title_key AS key, p.title, p.artist, p.album,
              MAX(p.played_at) AS last, COUNT(*) AS plays, SUM(${SECONDS}) AS seconds,
              (SELECT p2.track_id FROM plays p2 JOIN tracks t2 ON t2.id = p2.track_id
               WHERE p2.user_id = $userId AND p2.artist_key = p.artist_key AND p2.title_key = p.title_key
               GROUP BY p2.track_id ORDER BY COUNT(*) DESC LIMIT 1) AS trackId
       ${FROM_RANGE}
       GROUP BY p.artist_key, p.title_key ORDER BY plays DESC, last DESC LIMIT $limit OFFSET $offset`,
    )
    .all({ ...params(userId, range), ...page });
  const tracks = new Map(
    getTracksByIds(
      db,
      rows.flatMap((r) => (r.trackId === null ? [] : [r.trackId])),
    ).map((t) => [t.id, t]),
  );
  return rows.map(({ trackId, ...r }) => ({
    ...r,
    seconds: Math.round(r.seconds),
    track: trackId === null ? null : (tracks.get(trackId) ?? null),
  }));
}

export function top(db: DB, userId: number, kind: TopKind, range: Range, page: Page) {
  if (kind === "artists") return topArtists(db, userId, range, page);
  if (kind === "albums") return topAlbums(db, userId, range, page);
  return topTracks(db, userId, range, page);
}

const FORMATS: Record<TimeUnit, string> = { day: "%Y-%m-%d", month: "%Y-%m", year: "%Y" };

/** Todas as chaves do intervalo (hora local), para o gráfico ter os buracos com zero. */
function bucketKeys(unit: TimeUnit, fromLocal: Date, toLocal: Date): string[] {
  const keys: string[] = [];
  const d = new Date(
    Date.UTC(
      fromLocal.getUTCFullYear(),
      unit === "year" ? 0 : fromLocal.getUTCMonth(),
      unit === "day" ? fromLocal.getUTCDate() : 1,
    ),
  );
  while (d < toLocal && keys.length < 5000) {
    const iso = d.toISOString();
    keys.push(unit === "day" ? iso.slice(0, 10) : unit === "month" ? iso.slice(0, 7) : iso.slice(0, 4));
    if (unit === "day") d.setUTCDate(d.getUTCDate() + 1);
    else if (unit === "month") d.setUTCMonth(d.getUTCMonth() + 1);
    else d.setUTCFullYear(d.getUTCFullYear() + 1);
  }
  return keys;
}

export function timeline(db: DB, userId: number, range: Range): Overview["timeline"] {
    const first =
    db
      .query<{ first: number | null }, Params>(`SELECT MIN(p.played_at) AS first ${FROM_RANGE}`)
      .get(params(userId, range))?.first ?? null;
  // Num período fechado (semana, mês) o gráfico mostra o período inteiro, com zero nos dias sem escuta;
  // em "sempre" vai da primeira escuta até agora.
  const bounded = range.from > 0;
  const start = bounded ? range.from : (first ?? range.to);
  const end = bounded ? range.to : Math.min(range.to, Date.now() + DAY_MS);
  const span = end - start;
  const unit: TimeUnit = span <= 62 * DAY_MS ? "day" : span <= 3 * 366 * DAY_MS ? "month" : "year";
  const rows = db
    .query<Bucket, OffsetParams>(
      `SELECT strftime('${FORMATS[unit]}', ${LOCAL}, 'unixepoch') AS key, COUNT(*) AS plays,
              SUM(${SECONDS}) AS seconds
       ${FROM_RANGE} GROUP BY key`,
    )
    .all(offsetParams(userId, range));
  const byKey = new Map(rows.map((r) => [r.key, r]));
  const shift = range.utcOffset * 60_000;
  const keys = first === null ? [] : bucketKeys(unit, new Date(start + shift), new Date(end + shift));
  return {
    unit,
    buckets: keys.map((key) => {
      const r = byKey.get(key);
      return { key, plays: r?.plays ?? 0, seconds: Math.round(r?.seconds ?? 0) };
    }),
  };
}

function distribution(db: DB, userId: number, range: Range, format: string, size: number): number[] {
  const out = new Array<number>(size).fill(0);
  const rows = db
    .query<{ k: number; plays: number }, OffsetParams>(
      `SELECT CAST(strftime('${format}', ${LOCAL}, 'unixepoch') AS INTEGER) AS k, COUNT(*) AS plays
       ${FROM_RANGE} GROUP BY k`,
    )
    .all(offsetParams(userId, range));
  for (const r of rows) if (r.k >= 0 && r.k < size) out[r.k] = r.plays;
  return out;
}

export function newArtistKeys(db: DB, userId: number, range: { from: number; to: number }): string[] {
  return db
    .query<{ key: string }, Params>(
      `SELECT artist_key AS key FROM plays WHERE user_id = $userId
       GROUP BY artist_key HAVING MIN(played_at) >= $from AND MIN(played_at) < $to`,
    )
    .all(params(userId, range))
    .map((r) => r.key);
}

export function overview(db: DB, userId: number, range: Range, topLimit = 5): Overview {
  const page = { limit: topLimit, offset: 0 };
  const len = range.to - range.from;
  const sunday = distribution(db, userId, range, "%w", 7);
  return {
    from: range.from,
    to: range.to,
    totals: totals(db, userId, range),
    previous: range.from > 0 ? totals(db, userId, { ...range, from: range.from - len, to: range.from }) : null,
    topArtists: topArtists(db, userId, range, page),
    topAlbums: topAlbums(db, userId, range, page),
    topTracks: topTracks(db, userId, range, page),
    timeline: timeline(db, userId, range),
    hours: distribution(db, userId, range, "%H", 24),
    // strftime %w começa no domingo; o app mostra a semana começando na segunda.
    weekdays: [...sunday.slice(1), sunday[0] ?? 0],
    newArtists: newArtistKeys(db, userId, range).length,
  };
}

export interface MissingTrack {
  title: string;
  artist: string;
  plays: number;
}

export interface MissingArtist {
  name: string;
  plays: number;
}

/** O que a conta mais ouviu (no Last.fm, em geral) e não está na biblioteca. */
export function missing(db: DB, userId: number, range: Range, limit: number) {
  const tracks = db
    .query<MissingTrack, Params & { limit: number }>(
      `SELECT p.title, p.artist, MAX(p.played_at) AS last, COUNT(*) AS plays
       ${FROM_RANGE} AND p.track_id IS NULL
       GROUP BY p.artist_key, p.title_key ORDER BY plays DESC, last DESC LIMIT $limit`,
    )
    .all({ ...params(userId, range), limit })
    .map(({ title, artist, plays }) => ({ title, artist, plays }));
  const library = libraryArtists(db);
  const artists = db
    .query<MissingArtist & { key: string }, Params>(
      `SELECT p.artist_key AS key, p.artist AS name, MAX(p.played_at) AS last, COUNT(*) AS plays
       ${FROM_RANGE} AND p.track_id IS NULL
       GROUP BY p.artist_key ORDER BY plays DESC, last DESC`,
    )
    .all(params(userId, range))
    .filter((a) => !library.has(a.key))
    .slice(0, limit)
    .map(({ name, plays }) => ({ name, plays }));
  return { tracks, artists };
}

export function years(db: DB, userId: number, utcOffset: number): number[] {
  return db
    .query<{ year: number }, { userId: number; offset: number }>(
      `SELECT DISTINCT CAST(strftime('%Y', p.played_at / 1000 + $offset, 'unixepoch') AS INTEGER) AS year
       FROM plays p WHERE p.user_id = $userId ORDER BY year DESC`,
    )
    .all({ userId, offset: utcOffset * 60 })
    .map((r) => r.year);
}

export interface YearRecap {
  year: number;
  totals: Totals;
  topArtists: TopArtist[];
  topAlbums: TopAlbum[];
  topTracks: TopTrack[];
  /** Artistas ouvidos pela primeira vez no ano: quantos e os mais ouvidos deles. */
  newArtists: { count: number; top: TopArtist[] };
  /** Escutas por mês (janeiro = 0). */
  months: number[];
  /** Mês com mais escutas (1–12), ou null sem escutas. */
  topMonth: number | null;
  longestStreak: { days: number; start: string; end: string } | null;
  topDay: { date: string; plays: number } | null;
}

export function yearRecap(db: DB, userId: number, year: number, utcOffset: number): YearRecap {
  const shift = utcOffset * 60_000;
  const range: Range = { from: Date.UTC(year, 0, 1) - shift, to: Date.UTC(year + 1, 0, 1) - shift, utcOffset };
  const page = { limit: 5, offset: 0 };
  const months = distribution(db, userId, range, "%m", 13).slice(1);
  const topMonthPlays = Math.max(...months);

  const fresh = new Set(newArtistKeys(db, userId, range));
  const freshTop = fresh.size
    ? topArtists(db, userId, range, { limit: 500, offset: 0 })
        .filter((a) => fresh.has(a.key))
        .slice(0, 5)
    : [];

  const days = db
    .query<{ day: string; plays: number }, OffsetParams>(
      `SELECT strftime('%Y-%m-%d', ${LOCAL}, 'unixepoch') AS day, COUNT(*) AS plays
       ${FROM_RANGE} GROUP BY day ORDER BY day`,
    )
    .all(offsetParams(userId, range));
  let streak: YearRecap["longestStreak"] = null;
  let runStart = 0;
  for (let i = 0; i < days.length; i++) {
    const prev = days[i - 1];
    const cur = days[i] as { day: string };
    if (!prev || Date.parse(cur.day) - Date.parse(prev.day) !== DAY_MS) runStart = i;
    const len = i - runStart + 1;
    if (!streak || len > streak.days)
      streak = { days: len, start: (days[runStart] as { day: string }).day, end: cur.day };
  }
  const best = days.reduce<{ day: string; plays: number } | null>((a, d) => (!a || d.plays > a.plays ? d : a), null);

  return {
    year,
    totals: totals(db, userId, range),
    topArtists: topArtists(db, userId, range, page),
    topAlbums: topAlbums(db, userId, range, page),
    topTracks: topTracks(db, userId, range, page),
    newArtists: { count: fresh.size, top: freshTop },
    months,
    topMonth: topMonthPlays > 0 ? months.indexOf(topMonthPlays) + 1 : null,
    longestStreak: streak,
    topDay: best ? { date: best.day, plays: best.plays } : null,
  };
}
