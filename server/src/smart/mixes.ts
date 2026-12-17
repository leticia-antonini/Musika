import type { DB } from "../db/index.ts";
import { type FeatureScore, MIN_ANALYSIS_VERSION } from "../library/analyze.ts";
import { getTracksByIds, type TrackDto } from "../library/catalog.ts";
import { titleKey } from "../listening/keys.ts";
import { topTracks } from "../listening/stats.ts";
import type { FeatureIndex } from "./features.ts";
import { similarTracks } from "./similar.ts";
import { skipPenalties } from "./skips.ts";

/**
 * Mixes automáticos da conta:
 * - humores, a partir da análise de áudio (`track_features`): cada um é uma regra sobre as
 *   probabilidades dos classificadores. As mais fortes, com um empurrão para as favoritas e as
 *   ouvidas e um freio nas puladas, são embaralhadas com uma semente do dia: mudam todo dia e ficam
 *   iguais durante o dia;
 * - tops: "Seu dia" (as mais ouvidas de ontem) e "Sua semana" (de segunda a domingo da semana
 *   passada), no fuso do aparelho. Com poucas, completa com parecidas.
 */

const DAY_MS = 86_400_000;
const MOOD_SIZE = 50;
const MOOD_MIN = 8;
const TOP_SIZE = 50;
const TOP_MIN = 10;

type Scores = Record<FeatureScore, number>;

interface MoodRule {
  key: string;
  name: string;
  description: string;
  /** Nota de 0 a 1, ou null quando a faixa não serve para o humor. */
  score: (s: Scores) => number | null;
}

const MOODS: MoodRule[] = [
  {
    key: "mood-happy",
    name: "Animada",
    description: "Músicas alegres para levantar o astral",
    score: (s) => (s.happy >= 0.5 && s.sad < 0.5 ? s.happy * 0.7 + s.danceability * 0.3 : null),
  },
  {
    key: "mood-calm",
    name: "Calma",
    description: "Para desacelerar",
    score: (s) => (s.relaxed >= 0.6 && s.aggressive < 0.3 && s.party < 0.5 ? s.relaxed : null),
  },
  {
    key: "mood-sad",
    name: "Melancólica",
    description: "Para os dias nublados",
    score: (s) => (s.sad >= 0.5 && s.happy < 0.5 ? s.sad : null),
  },
  {
    key: "mood-focus",
    name: "Foco",
    description: "Instrumentais tranquilas para concentrar",
    score: (s) =>
      s.instrumental >= 0.6 && s.aggressive < 0.4 && s.party < 0.5 ? s.instrumental * 0.6 + s.relaxed * 0.4 : null,
  },
  {
    key: "mood-party",
    name: "Festa",
    description: "Para dançar",
    score: (s) => (s.party >= 0.5 || s.danceability >= 0.7 ? (s.party + s.danceability) / 2 : null),
  },
  {
    key: "mood-intense",
    name: "Intensa",
    description: "Pesada e com energia",
    score: (s) => (s.aggressive >= 0.5 ? s.aggressive : null),
  },
];

export const TOP_KEYS = ["day", "week"] as const;

export interface MixDto {
  key: string;
  name: string;
  description: string;
  kind: "mood" | "top";
  /** Capas de até 4 álbuns diferentes, para o mosaico. */
  coverIds: string[];
  trackCount: number;
}

export interface MixDetail extends MixDto {
  tracks: TrackDto[];
}

export interface MixOptions {
  /** Minutos somados ao UTC para chegar na hora local do aparelho. */
  utcOffset: number;
  now?: number;
  /** Faixas que não entram (ex.: as do Descobrir). */
  hidden?: (path: string) => boolean;
}

/** "artista<TAB>título" com o título normalizado. */
function songKey(raw: string): string {
  const [artist, title = ""] = raw.split("\t");
  return `${artist}\t${titleKey(title)}`;
}

/** Dia local (dias desde 1970-01-01) do instante `now`. */
function localDay(now: number, utcOffset: number): number {
  return Math.floor((now + utcOffset * 60_000) / DAY_MS);
}

/** Instante UTC em que começa o dia local `day`. */
function dayStart(day: number, utcOffset: number): number {
  return day * DAY_MS - utcOffset * 60_000;
}

/** Período [from, to) de "Seu dia" (ontem) e "Sua semana" (seg–dom da semana passada). */
export function topRange(key: (typeof TOP_KEYS)[number], now: number, utcOffset: number) {
  const today = localDay(now, utcOffset);
  if (key === "day") return { from: dayStart(today - 1, utcOffset), to: dayStart(today, utcOffset), utcOffset };
  // 1970-01-01 foi uma quinta: segunda = 0.
  const monday = today - ((today + 3) % 7);
  return { from: dayStart(monday - 7, utcOffset), to: dayStart(monday, utcOffset), utcOffset };
}

/** Gerador determinístico (mulberry32) a partir de um texto. */
export function seededRandom(text: string): () => number {
  let h = 2166136261;
  for (let i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619);
  let a = h >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function shuffle<T>(items: T[], random: () => number): T[] {
  const out = [...items];
  for (let i = out.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [out[i], out[j]] = [out[j] as T, out[i] as T];
  }
  return out;
}

export class Mixes {
  constructor(
    private readonly db: DB,
    private readonly index: FeatureIndex,
  ) {}

  list(userId: number, opts: MixOptions): MixDto[] {
    const out: MixDto[] = [];
    for (const key of TOP_KEYS) {
      const mix = this.get(userId, key, opts);
      if (mix && mix.trackCount > 0) out.push(summary(mix));
    }
    const moods = this.moodTracks(userId, opts);
    for (const rule of MOODS) {
      const ids = moods.get(rule.key) ?? [];
      if (ids.length < MOOD_MIN) continue;
      out.push(summary(this.detail(rule.key, rule.name, rule.description, "mood", ids)));
    }
    return out;
  }

  get(userId: number, key: string, opts: MixOptions): MixDetail | null {
    if (key === "day" || key === "week") return this.top(userId, key, opts);
    const rule = MOODS.find((m) => m.key === key);
    if (!rule) return null;
    const ids = this.moodTracks(userId, opts).get(key) ?? [];
    if (ids.length < MOOD_MIN) return null;
    return this.detail(rule.key, rule.name, rule.description, "mood", ids);
  }

  /** Nome para salvar o mix como playlist, com a data, para guardar o histórico. */
  playlistName(mix: MixDto, opts: MixOptions): string {
    const now = opts.now ?? Date.now();
    const date = (ms: number) => {
      const d = new Date(ms + opts.utcOffset * 60_000);
      return `${String(d.getUTCDate()).padStart(2, "0")}/${String(d.getUTCMonth() + 1).padStart(2, "0")}/${d.getUTCFullYear()}`;
    };
    if (mix.kind === "top") {
      const range = topRange(mix.key as (typeof TOP_KEYS)[number], now, opts.utcOffset);
      return mix.key === "day"
        ? `${mix.name} · ${date(range.from)}`
        : `${mix.name} · ${date(range.from)} a ${date(range.to - 1)}`;
    }
    return `${mix.name} · ${date(now)}`;
  }

  private top(userId: number, key: (typeof TOP_KEYS)[number], opts: MixOptions): MixDetail {
    const now = opts.now ?? Date.now();
    const range = topRange(key, now, opts.utcOffset);
    const ids: number[] = [];
    for (const row of topTracks(this.db, userId, range, { limit: TOP_SIZE * 2, offset: 0 })) {
      if (row.track && !opts.hidden?.(row.track.path) && !ids.includes(row.track.id)) ids.push(row.track.id);
      if (ids.length >= TOP_SIZE) break;
    }
    if (ids.length > 0 && ids.length < TOP_MIN) {
      const more = similarTracks(this.db, this.index, userId, {
        seeds: ids,
        exclude: ids,
        limit: TOP_MIN - ids.length,
        hidden: opts.hidden,
        random: seededRandom(`${userId}:${key}:${range.from}`),
        now,
      });
      ids.push(...more);
    }
    return key === "day"
      ? this.detail("day", "Seu dia", "As mais ouvidas de ontem", "top", ids)
      : this.detail("week", "Sua semana", "As mais ouvidas da semana passada", "top", ids);
  }

  /** Faixas de cada humor, já sorteadas para hoje. */
  private moodTracks(userId: number, opts: MixOptions): Map<string, number[]> {
    const now = opts.now ?? Date.now();
    const rows = this.db
      .query<
        Scores & { id: number; path: string; song: string; favorite: number; plays: number },
        { userId: number; min: number }
      >(
        `SELECT t.id, t.path, t.artist_id || char(9) || t.title AS song, f.happy, f.sad, f.relaxed, f.aggressive, f.party, f.acoustic, f.electronic,
                f.danceability, f.instrumental,
                EXISTS (SELECT 1 FROM favorites fv WHERE fv.user_id = $userId AND fv.track_id = t.id) AS favorite,
                (SELECT COUNT(*) FROM plays p WHERE p.user_id = $userId AND p.track_id = t.id) AS plays
         FROM track_features f JOIN tracks t ON t.id = f.track_id
         WHERE f.error IS NULL AND f.version >= $min`,
      )
      .all({ userId, min: MIN_ANALYSIS_VERSION })
      .filter((r) => !opts.hidden?.(r.path));
    const skips = skipPenalties(this.db, userId, now);
    const day = localDay(now, opts.utcOffset);
    const out = new Map<string, number[]>();
    for (const rule of MOODS) {
      const seen = new Set<string>();
      const ranked = rows
        .flatMap((r) => {
          const base = rule.score(r);
          if (base === null) return [];
          const boost = 1 + (r.favorite ? 0.3 : 0) + Math.min(r.plays / 5, 1) * 0.2;
          return [{ id: r.id, song: songKey(r.song), score: base * boost - (skips.get(r.id) ?? 0) * 0.5 }];
        })
        .filter((r) => r.score > 0)
        .sort((a, b) => b.score - a.score)
        // A mesma música em dois arquivos (ex.: MP3 e Opus) entra uma vez só.
        .filter((r) => !seen.has(r.song) && seen.add(r.song) !== undefined)
        .slice(0, MOOD_SIZE * 2)
        .map((r) => r.id);
      out.set(rule.key, shuffle(ranked, seededRandom(`${userId}:${rule.key}:${day}`)).slice(0, MOOD_SIZE));
    }
    return out;
  }

  private detail(key: string, name: string, description: string, kind: MixDto["kind"], ids: number[]): MixDetail {
    const tracks = getTracksByIds(this.db, ids);
    const covers: string[] = [];
    const albums = new Set<number>();
    for (const t of tracks) {
      if (covers.length >= 4) break;
      if (!t.coverId || albums.has(t.albumId)) continue;
      albums.add(t.albumId);
      covers.push(t.coverId);
    }
    return { key, name, description, kind, coverIds: covers, trackCount: tracks.length, tracks };
  }
}

function summary({ tracks: _, ...mix }: MixDetail): MixDto {
  return mix;
}
