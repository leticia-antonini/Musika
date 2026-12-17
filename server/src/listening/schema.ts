import type { DB } from "../db/index.ts";
import { albumKey, artistKey, titleKey } from "./keys.ts";

/**
 * Migração: cada escuta passa a guardar um retrato da faixa (título, artista, álbum, duração e as chaves
 * normalizadas). Assim o histórico sobrevive à faixa sair da biblioteca (`track_id` vira NULL em vez de
 * a escuta ser apagada) e escutas importadas do Last.fm, que não estão na biblioteca, cabem na mesma
 * tabela. O SQLite não muda uma FK no lugar, então a tabela é recriada.
 */
export function snapshotPlays(db: DB) {
  db.run(`
    CREATE TABLE plays_new (
      id INTEGER PRIMARY KEY,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      track_id INTEGER REFERENCES tracks(id) ON DELETE SET NULL,
      played_at INTEGER NOT NULL,
      title TEXT NOT NULL DEFAULT '',
      artist TEXT NOT NULL DEFAULT '',
      album TEXT NOT NULL DEFAULT '',
      duration REAL,
      title_key TEXT NOT NULL DEFAULT '',
      artist_key TEXT NOT NULL DEFAULT '',
      album_key TEXT NOT NULL DEFAULT '',
      source TEXT NOT NULL DEFAULT 'musika' CHECK (source IN ('musika', 'lastfm'))
    )`);
  const rows = db
    .query<
      {
        id: number;
        user_id: number;
        track_id: number;
        played_at: number;
        title: string;
        artist: string;
        album: string;
        duration: number;
      },
      []
    >(
      `SELECT p.id, p.user_id, p.track_id, p.played_at, t.title, ar.name AS artist, al.title AS album, t.duration
       FROM plays p JOIN tracks t ON t.id = p.track_id
       JOIN artists ar ON ar.id = t.artist_id JOIN albums al ON al.id = t.album_id`,
    )
    .all();
  const insert = db.query(
    `INSERT OR IGNORE INTO plays_new
       (id, user_id, track_id, played_at, title, artist, album, duration, title_key, artist_key, album_key, source)
     VALUES ($id, $userId, $trackId, $playedAt, $title, $artist, $album, $duration, $titleKey, $artistKey, $albumKey, 'musika')`,
  );
  for (const r of rows) {
    insert.run({
      id: r.id,
      userId: r.user_id,
      trackId: r.track_id,
      playedAt: r.played_at,
      title: r.title,
      artist: r.artist,
      album: r.album,
      duration: r.duration || null,
      titleKey: titleKey(r.title),
      artistKey: artistKey(r.artist),
      albumKey: albumKey(r.album),
    });
  }
  db.run("DROP TABLE plays");
  db.run("ALTER TABLE plays_new RENAME TO plays");
  db.run(`
    CREATE INDEX plays_user_time ON plays(user_id, played_at DESC);
    CREATE INDEX plays_user_artist ON plays(user_id, artist_key);
    CREATE INDEX plays_user_track ON plays(user_id, track_id);
    CREATE INDEX plays_unlinked ON plays(artist_key, title_key) WHERE track_id IS NULL;
    CREATE UNIQUE INDEX plays_unique ON plays(user_id, played_at, artist_key, title_key);
    CREATE TABLE user_lastfm (
      user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      username TEXT NOT NULL,
      last_uts INTEGER NOT NULL DEFAULT 0,
      imported_at INTEGER
    );
  `);
}
