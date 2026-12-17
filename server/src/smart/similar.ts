import type { DB } from "../db/index.ts";
import { titleKey } from "../listening/keys.ts";
import { centroid, dot, type FeatureIndex, type TrackVector } from "./features.ts";
import { skipPenalties } from "./skips.ts";

/**
 * Músicas da biblioteca parecidas com as sementes (as últimas da fila), para o "continuar tocando".
 * Só a biblioteca local. A nota de cada candidata junta, com pesos:
 * - o som (embedding do analisador), como posição entre as candidatas, para não depender da escala;
 * - os humores (feliz, triste, calma, agitada...) e o BPM;
 * - o gênero das tags e os estilos do analisador;
 * - "ouvidas juntas": escutas da conta a até 30 min de uma escuta de alguma semente;
 * - um bônus pequeno para o mesmo artista.
 * Pesam contra: os pulos da conta e o que ela ouviu nas últimas horas. Sem análise de áudio, sobra o
 * resto. As 3× melhores são sorteadas com peso pela nota, com no máximo 2 por artista e sem o mesmo
 * artista duas vezes seguidas.
 */

export interface SimilarOptions {
  seeds: number[];
  exclude?: number[];
  limit: number;
  /** Faixas que não podem entrar (ex.: as do Descobrir). */
  hidden?: (path: string) => boolean;
  random?: () => number;
  now?: number;
}

const SESSION_MS = 30 * 60_000;
const RECENT_MS = 3 * 3600_000;
const MAX_PER_ARTIST = 2;

interface Candidate {
  id: number;
  artistId: number;
  title: string;
  genre: string | null;
  path: string;
}

/** A mesma música em outro arquivo (ex.: o MP3 e o Opus) conta como repetida. */
const songKey = (c: Candidate) => `${c.artistId}:${titleKey(c.title)}`;

function genreTokens(genre: string | null): string[] {
  return (genre ?? "")
    .toLowerCase()
    .split(/[;,/]/)
    .map((g) => g.trim())
    .filter(Boolean);
}

/** Similaridade entre os estilos do Discogs de duas faixas (soma do mínimo das probabilidades). */
function styleOverlap(a: Map<string, number>, b: Map<string, number>): number {
  let sum = 0;
  for (const [name, score] of a) {
    const other = b.get(name);
    if (other !== undefined) sum += Math.min(score, other);
  }
  return Math.min(sum * 2, 1);
}

export function similarTracks(db: DB, index: FeatureIndex, userId: number, opts: SimilarOptions): number[] {
  const random = opts.random ?? Math.random;
  const now = opts.now ?? Date.now();
  const all = db.query<Candidate, []>("SELECT id, artist_id AS artistId, title, genre, path FROM tracks").all();
  const byId = new Map(all.map((c) => [c.id, c]));
  const seeds = opts.seeds.filter((id) => byId.has(id)).slice(-10);
  const blocked = new Set([...seeds, ...(opts.exclude ?? [])]);
  const blockedSongs = new Set(
    [...blocked].flatMap((id) => (byId.has(id) ? [songKey(byId.get(id) as Candidate)] : [])),
  );
  const candidates = all.filter((c) => !blockedSongs.has(songKey(c)) && !opts.hidden?.(c.path));
  if (candidates.length === 0) return [];

  const vectors = index.vectors();
  const seedVectors = seeds.flatMap((id) => vectors.get(id) ?? []);
  const center = centroid(seedVectors.map((v) => v.embedding));
  const seedMoods = centroid(seedVectors.map((v) => v.moods));
  const seedBpm = seedVectors.length ? seedVectors.reduce((s, v) => s + v.bpm, 0) / seedVectors.length : 0;
  const seedStyles = new Map<string, number>();
  for (const v of seedVectors) {
    for (const [name, score] of v.genres)
      seedStyles.set(name, (seedStyles.get(name) ?? 0) + score / seedVectors.length);
  }
  const seedGenres = new Set(seeds.flatMap((id) => genreTokens(byId.get(id)?.genre ?? null)));
  const seedArtists = new Set(seeds.map((id) => byId.get(id)?.artistId));

  // Ouvidas juntas: escutas perto (30 min) de uma escuta de alguma semente.
  const together = new Map<number, number>();
  if (seeds.length) {
    const rows = db
      .query<{ id: number; n: number }, Record<string, number>>(
        `SELECT p2.track_id AS id, COUNT(*) AS n FROM plays p1
         JOIN plays p2 ON p2.user_id = p1.user_id AND p2.track_id IS NOT NULL AND p2.track_id <> p1.track_id
           AND p2.played_at BETWEEN p1.played_at - $window AND p1.played_at + $window
         WHERE p1.user_id = $userId AND p1.track_id IN (${seeds.map((_, i) => `$s${i}`).join(",")})
         GROUP BY p2.track_id`,
      )
      .all({ userId, window: SESSION_MS, ...Object.fromEntries(seeds.map((id, i) => [`s${i}`, id])) });
    const max = Math.max(1, ...rows.map((r) => r.n));
    for (const r of rows) together.set(r.id, r.n / max);
  }

  const recent = new Set(
    db
      .query<{ id: number }, { userId: number; since: number }>(
        "SELECT DISTINCT track_id AS id FROM plays WHERE user_id = $userId AND played_at >= $since AND track_id IS NOT NULL",
      )
      .all({ userId, since: now - RECENT_MS })
      .map((r) => r.id),
  );
  const skips = skipPenalties(db, userId, now);

  // Posição do som de cada candidata entre todas (0 = a mais diferente, 1 = a mais parecida).
  const soundRank = new Map<number, number>();
  if (center) {
    const scored = candidates
      .flatMap((c) => {
        const v = vectors.get(c.id);
        return v ? [{ id: c.id, sim: dot(center, v.embedding) }] : [];
      })
      .sort((a, b) => a.sim - b.sim);
    scored.forEach((s, i) => {
      soundRank.set(s.id, scored.length > 1 ? i / (scored.length - 1) : 1);
    });
  }

  const scoreOf = (c: Candidate): number => {
    const v: TrackVector | undefined = vectors.get(c.id);
    let score = 0;
    let weight = 0;
    const add = (value: number, w: number) => {
      score += value * w;
      weight += w;
    };
    if (center) {
      add(soundRank.get(c.id) ?? 0, 0.45);
      if (v && seedMoods) add(Math.max(0, dot(seedMoods, centroid([v.moods]) as Float32Array)), 0.15);
      if (v && seedBpm && v.bpm) {
        // O detector às vezes acha a metade ou o dobro do andamento.
        const diff = Math.min(...[v.bpm, v.bpm * 2, v.bpm / 2].map((b) => Math.abs(b - seedBpm)));
        add(1 - Math.min(diff / 30, 1), 0.05);
      }
      if (v && seedStyles.size) add(styleOverlap(seedStyles, v.genres), 0.1);
    }
    if (seedGenres.size) add(genreTokens(c.genre).some((g) => seedGenres.has(g)) ? 1 : 0, 0.1);
    if (seeds.length) add(together.get(c.id) ?? 0, 0.2);
    add(seedArtists.has(c.artistId) ? 1 : 0, 0.05);
    let total = weight ? score / weight : 0;
    total -= (skips.get(c.id) ?? 0) * 0.6;
    if (recent.has(c.id)) total -= 0.3;
    return total;
  };

  const ranked = candidates
    .map((c) => ({ c, score: scoreOf(c) }))
    .sort((a, b) => b.score - a.score)
    .slice(0, Math.max(opts.limit * 3, opts.limit));

  // Sorteio com peso pela nota (a melhor tem mais chance), respeitando a variedade de artistas.
  const minScore = Math.min(...ranked.map((r) => r.score));
  const pool = ranked.map((r) => ({ ...r, weight: (r.score - minScore + 0.05) ** 2 }));
  const perArtist = new Map<number, number>();
  const out: number[] = [];
  let lastArtist = seeds.length ? byId.get(seeds[seeds.length - 1] as number)?.artistId : undefined;
  while (out.length < opts.limit && pool.length) {
    const allowed = pool.filter(
      (p) => (perArtist.get(p.c.artistId) ?? 0) < MAX_PER_ARTIST && p.c.artistId !== lastArtist,
    );
    const choices = allowed.length ? allowed : pool.filter((p) => (perArtist.get(p.c.artistId) ?? 0) < MAX_PER_ARTIST);
    if (choices.length === 0) break;
    const totalWeight = choices.reduce((s, p) => s + p.weight, 0);
    let pick = random() * totalWeight;
    let chosen = choices[choices.length - 1] as (typeof choices)[number];
    for (const p of choices) {
      pick -= p.weight;
      if (pick <= 0) {
        chosen = p;
        break;
      }
    }
    const key = songKey(chosen.c);
    for (let i = pool.length - 1; i >= 0; i--)
      if (songKey((pool[i] as (typeof pool)[number]).c) === key) pool.splice(i, 1);
    out.push(chosen.c.id);
    perArtist.set(chosen.c.artistId, (perArtist.get(chosen.c.artistId) ?? 0) + 1);
    lastArtist = chosen.c.artistId;
  }
  return out;
}
