import { readdir } from "node:fs/promises";
import { basename, dirname, extname, join } from "node:path";

export interface LyricLine {
  /** Início da linha em ms. Em letras não sincronizadas é sempre 0. */
  timeMs: number;
  text: string;
}

export interface Lyrics {
  synced: boolean;
  lines: LyricLine[];
}

const TIME_TAG = /\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]/g;
const META_TAG = /^\[([a-z#]+):(.*)\]$/i;
// Formato "enhanced" (A2): marcações por palavra, como <00:12.34>. Removidas do texto.
const WORD_TAG = /<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>/g;

function toMs(min: string, sec: string, frac: string | undefined): number {
  const fracMs = frac ? Number(frac.padEnd(3, "0").slice(0, 3)) : 0;
  return Number(min) * 60_000 + Number(sec) * 1000 + fracMs;
}

/**
 * Lê o conteúdo de um arquivo LRC. Aceita várias marcações de tempo por linha
 * ("[00:10.00][01:20.00]refrão"), a tag [offset:+/-ms] e o formato enhanced.
 * Um arquivo sem nenhuma marcação de tempo vira letra não sincronizada.
 */
export function parseLrc(content: string): Lyrics {
  const timed: LyricLine[] = [];
  const plain: string[] = [];
  let offset = 0;

  for (const raw of content.replace(/^﻿/, "").split(/\r?\n/)) {
    const line = raw.trim();
    const stamps = [...line.matchAll(TIME_TAG)];
    if (stamps.length === 0) {
      const meta = META_TAG.exec(line);
      if (meta) {
        if (meta[1]?.toLowerCase() === "offset") offset = Number.parseInt(meta[2]?.trim() ?? "0", 10) || 0;
        continue;
      }
      plain.push(line.replace(WORD_TAG, "").trim());
      continue;
    }
    const text = line.replace(TIME_TAG, "").replace(WORD_TAG, "").replace(/\s+/g, " ").trim();
    for (const m of stamps) {
      timed.push({ timeMs: toMs(m[1] as string, m[2] as string, m[3]), text });
    }
  }

  if (timed.length > 0) {
    // Offset positivo adianta a letra (convenção do formato LRC).
    const lines = timed
      .map((l) => ({ timeMs: Math.max(0, l.timeMs - offset), text: l.text }))
      .sort((a, b) => a.timeMs - b.timeMs);
    return { synced: true, lines };
  }

  // Sem marcações: tira linhas vazias das pontas e mantém as do meio (separam estrofes).
  while (plain.length && !plain[0]) plain.shift();
  while (plain.length && !plain[plain.length - 1]) plain.pop();
  return { synced: false, lines: plain.map((text) => ({ timeMs: 0, text })) };
}

/** Caminho do .lrc com o mesmo nome da música, na mesma pasta (extensão sem diferenciar maiúsculas). */
export async function findLrcFile(audioAbs: string): Promise<string | null> {
  const dir = dirname(audioAbs);
  const stem = basename(audioAbs, extname(audioAbs));
  let entries: string[];
  try {
    entries = await readdir(dir);
  } catch {
    return null;
  }
  const exact = `${stem}.lrc`;
  const match =
    entries.find((name) => name === exact) ?? entries.find((name) => name.toLowerCase() === exact.toLowerCase());
  return match ? join(dir, match) : null;
}

export async function readLyrics(audioAbs: string): Promise<Lyrics | null> {
  const file = await findLrcFile(audioAbs);
  if (!file) return null;
  const lyrics = parseLrc(await Bun.file(file).text());
  return lyrics.lines.length > 0 ? lyrics : null;
}
