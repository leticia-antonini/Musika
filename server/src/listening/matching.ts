import type { DB } from "../db/index.ts";
import { artistKey, titleKey } from "./keys.ts";

const pairKey = (artist: string, title: string) => `${artist}\t${title}`;

/**
 * Mapa "artista + título" (chaves normalizadas) → id da faixa na biblioteca. Uma faixa entra com cada
 * um dos seus artistas e também com todos juntos ("A and B"), porque o Last.fm às vezes grava o
 * crédito inteiro como artista.
 */
export function libraryKeyMap(db: DB): Map<string, number> {
  const rows = db
    .query<{ id: number; title: string; names: string }, []>(
      `SELECT t.id, t.title,
              COALESCE((SELECT json_group_array(name) FROM (
                SELECT a.name FROM track_artists ta JOIN artists a ON a.id = ta.artist_id
                WHERE ta.track_id = t.id ORDER BY ta.position)), '[]') AS names
       FROM tracks t ORDER BY t.id`,
    )
    .all();
  const map = new Map<string, number>();
  for (const r of rows) {
    const title = titleKey(r.title);
    const names = JSON.parse(r.names) as string[];
    const keys = names.map(artistKey);
    if (names.length > 1) keys.push(artistKey(names.join(" & ")));
    for (const artist of keys) {
      const key = pairKey(artist, title);
      if (!map.has(key)) map.set(key, r.id);
    }
  }
  return map;
}

export function matchTrack(map: Map<string, number>, artist: string, title: string): number | null {
  return map.get(pairKey(artist, title)) ?? null;
}

/**
 * Liga à biblioteca as escutas sem faixa (importadas, ou de faixas que saíram e voltaram). Roda depois
 * de cada varredura: uma música baixada hoje passa a contar com as escutas antigas dela.
 */
export function relinkPlays(db: DB): number {
  const pending = db
    .query<{ artist_key: string; title_key: string }, []>(
      "SELECT DISTINCT artist_key, title_key FROM plays WHERE track_id IS NULL",
    )
    .all();
  if (pending.length === 0) return 0;
  const map = libraryKeyMap(db);
  const update = db.query(
    `UPDATE plays SET track_id = $trackId
     WHERE track_id IS NULL AND artist_key = $artistKey AND title_key = $titleKey`,
  );
  let linked = 0;
  db.transaction(() => {
    for (const p of pending) {
      const trackId = matchTrack(map, p.artist_key, p.title_key);
      if (trackId !== null) {
        linked += update.run({ trackId, artistKey: p.artist_key, titleKey: p.title_key }).changes;
      }
    }
  })();
  return linked;
}
