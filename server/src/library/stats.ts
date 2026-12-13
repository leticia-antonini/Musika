import { readdir, stat } from "node:fs/promises";
import { basename, extname, join } from "node:path";
import type { DB } from "../db/index.ts";
import { libraryStats } from "./catalog.ts";
import type { Library } from "./library.ts";
import { parseLrc } from "./lyrics.ts";
import { toAbsolute } from "./paths.ts";
import { type LyricsTranslator, translationKey } from "./translate.ts";
import type { Upgrader } from "./upgrade.ts";

/** Números da biblioteca para o painel e para a tela de ferramentas do app. */
export interface LibraryOverview {
  tracks: number;
  albums: number;
  artists: number;
  /** Segundos de áudio. */
  duration: number;
  /** Bytes em disco. */
  size: number;
  users: number;
  lyrics: {
    /** Músicas com um .lrc com texto. */
    with: number;
    /** Das com letra, as sincronizadas (com tempo por linha). */
    synced: number;
    without: number;
    /** Letras com a tradução para português guardada. */
    translated: number;
    /** Letras que já estão em português (não precisam de tradução). */
    portuguese: number;
    /** Letras que o "Traduzir todas as letras" ainda vai traduzir. */
    untranslated: number;
  };
  /** Músicas sem capa. */
  withoutCover: number;
  /** Músicas que o "Baixar de novo em 320" trocaria. */
  lowQuality: number;
  /** Quantidade por formato (extensão em maiúsculas), da maior para a menor. */
  formats: { format: string; count: number }[];
}

interface LrcInfo {
  mtimeMs: number;
  size: number;
  key: string | null;
  synced: boolean;
}

/**
 * Calcula os números da biblioteca. As letras ficam no disco (não no banco), então cada pasta é
 * listada uma vez e cada .lrc só é lido de novo quando muda.
 */
export class LibraryStats {
  private readonly lrc = new Map<string, LrcInfo>();
  private computing: Promise<LibraryOverview> | null = null;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
    private readonly translator: LyricsTranslator,
    private readonly upgrader: Upgrader,
  ) {}

  /** Pedidos ao mesmo tempo (várias abas, app e painel) dividem o mesmo cálculo. */
  overview(): Promise<LibraryOverview> {
    this.computing ??= this.compute().finally(() => {
      this.computing = null;
    });
    return this.computing;
  }

  private async compute(): Promise<LibraryOverview> {
    const base = libraryStats(this.db);
    const tracks = this.db
      .query<{ path: string; folder: string; cover_id: string | null }, []>("SELECT path, folder, cover_id FROM tracks")
      .all();

    const formats = new Map<string, number>();
    const byFolder = new Map<string, string[]>();
    let withoutCover = 0;
    for (const t of tracks) {
      const format = extname(t.path).slice(1).toUpperCase() || "?";
      formats.set(format, (formats.get(format) ?? 0) + 1);
      if (!t.cover_id) withoutCover++;
      const list = byFolder.get(t.folder);
      if (list) list.push(t.path);
      else byFolder.set(t.folder, [t.path]);
    }

    const found: LrcInfo[] = [];
    const seen = new Set<string>();
    await mapLimit([...byFolder], 16, async ([folder, paths]) => {
      const dir = toAbsolute(this.library.root, folder);
      let names: string[];
      try {
        names = await readdir(dir);
      } catch {
        return;
      }
      const lrcs = new Map<string, string>();
      for (const name of names) {
        if (name.toLowerCase().endsWith(".lrc")) lrcs.set(name.toLowerCase(), name);
      }
      if (lrcs.size === 0) return;
      for (const path of paths) {
        const stem = basename(path, extname(path));
        const exact = `${stem}.lrc`;
        const name = names.includes(exact) ? exact : lrcs.get(exact.toLowerCase());
        if (!name) continue;
        const info = await this.readLrc(join(dir, name));
        if (info) found.push(info);
        seen.add(join(dir, name));
      }
    });
    // Esquece os .lrc que sumiram (movidos ou apagados).
    for (const file of this.lrc.keys()) if (!seen.has(file)) this.lrc.delete(file);

    const withText = found.filter((i): i is LrcInfo & { key: string } => i.key !== null);
    const status = await this.translator.cachedStatus([...new Set(withText.map((i) => i.key))]);
    let translated = 0;
    let portuguese = 0;
    for (const info of withText) {
      const s = status.get(info.key);
      if (s === "translated") translated++;
      else if (s === "portuguese") portuguese++;
    }

    return {
      ...base,
      lyrics: {
        with: withText.length,
        synced: withText.filter((i) => i.synced).length,
        without: base.tracks - withText.length,
        translated,
        portuguese,
        untranslated: withText.length - translated - portuguese,
      },
      withoutCover,
      lowQuality: this.upgrader.candidates("").length,
      formats: [...formats]
        .map(([format, count]) => ({ format, count }))
        .sort((a, b) => b.count - a.count || a.format.localeCompare(b.format)),
    };
  }

  private async readLrc(file: string): Promise<LrcInfo | null> {
    let s: { mtimeMs: number; size: number };
    try {
      s = await stat(file);
    } catch {
      return null;
    }
    const cached = this.lrc.get(file);
    if (cached && cached.mtimeMs === s.mtimeMs && cached.size === s.size) return cached;
    let info: LrcInfo;
    try {
      const lyrics = parseLrc(await Bun.file(file).text());
      info = {
        mtimeMs: s.mtimeMs,
        size: s.size,
        key: lyrics.lines.length > 0 ? translationKey(lyrics) : null,
        synced: lyrics.synced,
      };
    } catch {
      return null;
    }
    this.lrc.set(file, info);
    return info;
  }
}

async function mapLimit<T>(items: T[], limit: number, fn: (item: T) => Promise<void>) {
  let next = 0;
  const worker = async () => {
    while (next < items.length) {
      const item = items[next++] as T;
      await fn(item);
    }
  };
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, worker));
}
