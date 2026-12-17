import type { DB } from "../db/index.ts";
import { MAX_PLAY_AGE_MS } from "../listening/history.ts";

/**
 * Pulos: a conta passou para a próxima música com menos de 30 s tocados. Cada pulo vem do app (com a
 * fila offline, como as escutas) e pesa contra a música no rádio, nos humores e no Descobrir. Tudo por
 * conta.
 */

/** Só os pulos recentes contam: o gosto muda. */
export const SKIP_WINDOW_MS = 90 * 24 * 3600_000;
const MAX_FUTURE_MS = 5 * 60_000;

export interface NewSkip {
  trackId: number;
  skippedAt: number;
  positionMs?: number;
}

/** Grava os pulos de faixas que existem; repetidos (mesmo momento) e muito antigos são ignorados. */
export function recordSkips(db: DB, userId: number, skips: NewSkip[], now = Date.now()): number {
  const insert = db.query(
    `INSERT OR IGNORE INTO skips (user_id, track_id, skipped_at, position_ms)
     SELECT $userId, $trackId, $skippedAt, $positionMs WHERE EXISTS (SELECT 1 FROM tracks WHERE id = $trackId)`,
  );
  let saved = 0;
  db.transaction(() => {
    for (const s of skips) {
      if (s.skippedAt < now - MAX_PLAY_AGE_MS || s.skippedAt > now + MAX_FUTURE_MS) continue;
      saved += insert.run({
        userId,
        trackId: s.trackId,
        skippedAt: s.skippedAt,
        positionMs: Math.max(0, Math.round(s.positionMs ?? 0)),
      }).changes;
    }
  })();
  return saved;
}

/**
 * Quanto cada música foi rejeitada, de 0 a 1: pulos contra escutas completas nos últimos 90 dias.
 * Um pulo sem escuta dá 0,5; três pulos, 0,75; um pulo e cinco escutas, 0,14.
 */
export function skipPenalties(db: DB, userId: number, now = Date.now()): Map<number, number> {
  const since = now - SKIP_WINDOW_MS;
  const rows = db
    .query<{ trackId: number; skips: number; plays: number }, { userId: number; since: number }>(
      `SELECT s.track_id AS trackId, COUNT(*) AS skips,
              (SELECT COUNT(*) FROM plays p WHERE p.user_id = $userId AND p.track_id = s.track_id
                 AND p.played_at >= $since) AS plays
       FROM skips s WHERE s.user_id = $userId AND s.skipped_at >= $since
       GROUP BY s.track_id`,
    )
    .all({ userId, since });
  return new Map(rows.map((r) => [r.trackId, r.skips / (r.skips + r.plays + 1)]));
}

/**
 * Quanto cada artista principal é pulado, de 0 a 1 (mesma conta das músicas, somando as faixas dele).
 * Só artistas com pelo menos 3 pulos, para um pulo isolado não esconder ninguém.
 */
export function artistSkipRates(db: DB, userId: number, now = Date.now()): Map<number, number> {
  const since = now - SKIP_WINDOW_MS;
  const rows = db
    .query<{ artistId: number; skips: number; plays: number }, { userId: number; since: number }>(
      `SELECT t.artist_id AS artistId, COUNT(*) AS skips,
              (SELECT COUNT(*) FROM plays p JOIN tracks pt ON pt.id = p.track_id
               WHERE p.user_id = $userId AND pt.artist_id = t.artist_id AND p.played_at >= $since) AS plays
       FROM skips s JOIN tracks t ON t.id = s.track_id
       WHERE s.user_id = $userId AND s.skipped_at >= $since
       GROUP BY t.artist_id HAVING COUNT(*) >= 3`,
    )
    .all({ userId, since });
  return new Map(rows.map((r) => [r.artistId, r.skips / (r.skips + r.plays + 1)]));
}
