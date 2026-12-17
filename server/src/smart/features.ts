import type { DB } from "../db/index.ts";
import { type AudioAnalyzer, FEATURE_SCORES, MIN_ANALYSIS_VERSION } from "../library/analyze.ts";

/** O que a análise de áudio guardou de uma faixa, pronto para comparar. */
export interface TrackVector {
  /** Embedding normalizado (norma 1): o produto escalar é a similaridade de cosseno. */
  embedding: Float32Array;
  /** Humores na ordem de FEATURE_SCORES. */
  moods: Float32Array;
  bpm: number;
  /** Estilos do Discogs com a probabilidade. */
  genres: Map<string, number>;
}

/**
 * As análises de áudio de todas as faixas em memória (uns 5 KB por faixa), recarregadas quando o
 * analisador grava uma nova. O rádio compara a semente com a biblioteca toda a cada pedido.
 */
export class FeatureIndex {
  private cache: Map<number, TrackVector> | null = null;
  private revision = -1;

  constructor(
    private readonly db: DB,
    private readonly analyzer: Pick<AudioAnalyzer, "revision">,
  ) {}

  vectors(): Map<number, TrackVector> {
    if (this.cache && this.revision === this.analyzer.revision) return this.cache;
    const rows = this.db
      .query<Record<string, number | string | Uint8Array | null> & { track_id: number }, { min: number }>(
        `SELECT track_id, embedding, bpm, genres, ${FEATURE_SCORES.join(", ")} FROM track_features
         WHERE error IS NULL AND embedding IS NOT NULL AND version >= $min`,
      )
      .all({ min: MIN_ANALYSIS_VERSION });
    const out = new Map<number, TrackVector>();
    for (const row of rows) {
      const bytes = row.embedding as Uint8Array;
      const raw = new Float32Array(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));
      let norm = 0;
      for (const v of raw) norm += v * v;
      norm = Math.sqrt(norm) || 1;
      for (let i = 0; i < raw.length; i++) raw[i] = (raw[i] as number) / norm;
      const genres = new Map<string, number>();
      try {
        for (const g of JSON.parse(String(row.genres ?? "[]")) as { name: string; score: number }[]) {
          genres.set(g.name, g.score);
        }
      } catch {}
      out.set(row.track_id, {
        embedding: raw,
        moods: Float32Array.from(FEATURE_SCORES.map((k) => Number(row[k]) || 0)),
        bpm: Number(row.bpm) || 0,
        genres,
      });
    }
    this.cache = out;
    this.revision = this.analyzer.revision;
    return out;
  }
}

export function dot(a: Float32Array, b: Float32Array): number {
  let sum = 0;
  const n = Math.min(a.length, b.length);
  for (let i = 0; i < n; i++) sum += (a[i] as number) * (b[i] as number);
  return sum;
}

/** Média das sementes, normalizada. */
export function centroid(vectors: Float32Array[]): Float32Array | null {
  const first = vectors[0];
  if (!first) return null;
  const out = new Float32Array(first.length);
  for (const v of vectors) for (let i = 0; i < out.length; i++) out[i] = (out[i] as number) + (v[i] ?? 0);
  let norm = 0;
  for (const v of out) norm += v * v;
  norm = Math.sqrt(norm) || 1;
  for (let i = 0; i < out.length; i++) out[i] = (out[i] as number) / norm;
  return out;
}
