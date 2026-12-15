import { basename, extname, join } from "node:path";
import { updateFile } from "music-metadata/node";
import type { DB } from "../db/index.ts";
import { mergeCaseFolders } from "./casefold.ts";
import { getTrack } from "./catalog.ts";
import type { Library } from "./library.ts";
import { safeName } from "./organize.ts";
import { parentOf, toAbsolute } from "./paths.ts";

export type RegroupStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

/** Reagrupar álbuns pelas pastas: devolve ao álbum da pasta as faixas que foram parar em outro. */
export interface RegroupJob {
  id: string;
  status: RegroupStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  /** Pastas juntadas a outra que só mudava nas maiúsculas. */
  mergedFolders: number;
  /** Músicas repetidas nessas pastas, que ficaram com " (1)" no nome. */
  duplicates: number;
  /** Faixas fora do álbum da pasta. */
  total: number;
  done: number;
  moved: number;
  failed: number;
  current?: string;
  error?: string;
}

interface TrackRow {
  id: number;
  path: string;
  folder: string;
  trackNo: number | null;
  discNo: number | null;
  coverId: string | null;
  locked: number;
  albumId: number;
  album: string;
  albumArtist: string;
  albumYear: number | null;
  albumCover: string | null;
}

/** O álbum da pasta e a faixa que vai voltar para ele. */
export interface RegroupFix {
  trackId: number;
  path: string;
  from: string;
  album: string;
  albumArtist: string;
  year: number | null;
  trackNo: number | null;
  discNo: number | null;
  /** Capa do álbum em `coversDir`, ou null para buscar a da pasta. */
  coverId: string | null;
}

const sameName = (folderName: string, tag: string) => safeName(tag).toLowerCase() === folderName.toLowerCase();

/** "07 - Título.opus" → 7, como os downloads e o "Organizar pastas" nomeiam. */
export function trackNoFromFile(path: string): number | null {
  const match = /^(\d{1,3})\s*-\s/.exec(basename(path, extname(path)));
  return match ? Number(match[1]) : null;
}

/**
 * Primeiro junta as pastas que só mudam nas maiúsculas (`mergeCaseFolders`). Depois conserta o que o
 * "Baixar de novo em 320" fazia antes: a faixa ficava na pasta `Artista/Álbum`, mas
 * ganhava as tags da versão achada no Deezer (um single, uma coletânea) e saía do álbum. Numa pasta
 * organizada, o nome da pasta é o álbum (e o da pasta de cima, o artista do álbum); as faixas de outro
 * álbum voltam para ele, com o número do nome do arquivo e a capa do álbum, gravados no próprio arquivo.
 * Pastas cujo nome não bate com nenhum álbum (nem com o artista da pasta de cima) ficam como estão, e
 * faixas editadas no painel (travadas) também.
 */
export class AlbumRegrouper {
  private readonly jobs = new Map<string, RegroupJob>();
  private tail: Promise<void> = Promise.resolve();
  private sequence = 0;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
  ) {}

  start(): RegroupJob {
    const pending = this.list().find((j) => j.status === "queued" || j.status === "running");
    if (pending) return pending;
    const job: RegroupJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      status: "queued",
      createdAt: Date.now(),
      mergedFolders: 0,
      duplicates: 0,
      total: 0,
      done: 0,
      moved: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    this.tail = this.tail.then(() => this.run(job));
    return job;
  }

  list(): RegroupJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  idle() {
    return this.tail;
  }

  /** O que seria corrigido agora, pasta por pasta. */
  plan(): RegroupFix[] {
    const rows = this.db
      .query<TrackRow, []>(
        `SELECT t.id, t.path, t.folder, t.track_no AS trackNo, t.disc_no AS discNo, t.cover_id AS coverId,
                t.metadata_locked AS locked, al.id AS albumId, al.title AS album, ar.name AS albumArtist,
                al.year AS albumYear, al.cover_id AS albumCover
         FROM tracks t JOIN albums al ON al.id = t.album_id JOIN artists ar ON ar.id = al.artist_id
         ORDER BY t.path`,
      )
      .all();
    const byFolder = new Map<string, TrackRow[]>();
    for (const row of rows) {
      if (!row.folder) continue;
      const list = byFolder.get(row.folder) ?? [];
      list.push(row);
      byFolder.set(row.folder, list);
    }
    const fixes: RegroupFix[] = [];
    for (const [folder, tracks] of byFolder) fixes.push(...this.planFolder(folder, tracks));
    return fixes;
  }

  private planFolder(folder: string, tracks: TrackRow[]): RegroupFix[] {
    const name = basename(folder);
    const parentName = basename(parentOf(folder));
    const artistMatches = (t: TrackRow) => parentName !== "" && sameName(parentName, t.albumArtist);
    const titled = tracks.filter((t) => sameName(name, t.album));

    let target: { id: number | null; title: string; artist: string; year: number | null; cover: string | null };
    if (titled.length > 0) {
      // Mais de um álbum com o nome da pasta: o do artista da pasta de cima, depois o com mais faixas.
      const pool = titled.some(artistMatches) ? titled.filter(artistMatches) : titled;
      const counts = new Map<number, number>();
      for (const t of pool) counts.set(t.albumId, (counts.get(t.albumId) ?? 0) + 1);
      const best = [...counts].sort((a, b) => b[1] - a[1])[0]?.[0];
      const row = pool.find((t) => t.albumId === best) as TrackRow;
      const covers = new Map<string, number>();
      for (const t of tracks) {
        if (t.albumId === row.albumId && t.coverId) covers.set(t.coverId, (covers.get(t.coverId) ?? 0) + 1);
      }
      const cover = [...covers].sort((a, b) => b[1] - a[1])[0]?.[0] ?? row.albumCover;
      target = { id: row.albumId, title: row.album, artist: row.albumArtist, year: row.albumYear, cover };
    } else {
      // Nenhuma faixa ficou no álbum: vale o nome da pasta, se a de cima é o artista de alguma faixa.
      const byArtist = tracks.find(artistMatches);
      if (!byArtist || new Set(tracks.map((t) => t.albumId)).size < 2) return [];
      target = { id: null, title: name, artist: byArtist.albumArtist, year: null, cover: null };
    }

    const stay = tracks.filter((t) => t.albumId === target.id);
    const discs = new Set(stay.flatMap((t) => (t.discNo === null ? [] : [t.discNo])));
    return tracks
      .filter((t) => t.albumId !== target.id && !t.locked)
      .map((t) => {
        const trackNo = trackNoFromFile(t.path);
        // Disco: o do álbum, se é um só; com vários, o único em que esse número ainda está livre.
        const free = [...discs].filter((d) => !stay.some((s) => s.discNo === d && s.trackNo === trackNo));
        const discNo = discs.size === 1 ? ([...discs][0] as number) : free.length === 1 ? (free[0] as number) : null;
        return {
          trackId: t.id,
          path: t.path,
          from: `${t.albumArtist} — ${t.album}`,
          album: target.title,
          albumArtist: target.artist,
          year: target.year,
          trackNo,
          discNo,
          coverId: target.cover,
        };
      });
  }

  private async run(job: RegroupJob) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    try {
      // Antes: "Clube Da Esquina" e "Clube da Esquina" viram uma pasta só, e o álbum sai pelo nome dela.
      job.current = "Juntando pastas que só mudam nas maiúsculas";
      const merge = await this.library.withScanLock(() => mergeCaseFolders(this.library));
      job.mergedFolders = merge.merged;
      job.duplicates = merge.duplicates;
      errors.push(...merge.errors.slice(0, 5));
      job.failed += merge.errors.length;
      const fixes = this.plan();
      job.total = fixes.length;
      for (const fix of fixes) {
        job.current = fix.path;
        try {
          await this.apply(fix);
          job.moved++;
        } catch (error) {
          job.failed++;
          if (errors.length < 5) errors.push(`${fix.path}: ${errorMessage(error)}`);
        }
        job.done++;
      }
      job.status = job.failed === 0 ? "completed" : job.done > job.failed ? "completed_with_errors" : "failed";
      if (errors.length) job.error = errors.join(" · ");
    } catch (error) {
      job.status = "failed";
      job.error = errorMessage(error);
    } finally {
      job.current = undefined;
      job.finishedAt = Date.now();
      const finished = this.list().filter((j) => j.status !== "queued" && j.status !== "running");
      for (const old of finished.slice(20)) this.jobs.delete(old.id);
    }
  }

  /** Grava o álbum no arquivo e relê a faixa (que mantém o id). */
  private async apply(fix: RegroupFix) {
    const abs = toAbsolute(this.library.root, fix.path);
    await this.library.withScanLock(async () => {
      const coverId = fix.coverId ?? (await this.library.findFolderCover(join(abs, "..")));
      const cover = coverId ? Bun.file(join(this.library.coversDir, coverId)) : null;
      const picture = cover && (await cover.exists()) ? await cover.bytes() : null;
      try {
        await updateFile(abs, {
          album: fix.album,
          albumArtist: fix.albumArtist,
          year: fix.year,
          track: { no: fix.trackNo },
          disk: { no: fix.discNo },
          // Sem a capa do álbum, tira a da outra versão: a varredura cai na capa da pasta.
          picture: picture ? [{ format: cover?.type || "image/jpeg", type: "Cover (front)", data: picture }] : null,
        });
      } catch {
        // Formato que não dá para gravar (MP3 com ID3v2.3, por exemplo): fica só no banco, travada, como
        // uma edição do painel.
        const current = getTrack(this.db, fix.trackId);
        if (!current) throw new Error("A faixa saiu da biblioteca.");
        await this.library.updateMetadata(fix.trackId, {
          title: current.title,
          artist: current.artists.map((a) => a.name).join("; "),
          album: fix.album,
          albumArtist: fix.albumArtist,
          year: fix.year,
          trackNo: fix.trackNo,
          discNo: fix.discNo,
          genre: current.genre,
        });
        if (coverId) {
          this.db.query("UPDATE tracks SET cover_id = $coverId WHERE id = $id").run({ coverId, id: fix.trackId });
        }
        return;
      }
      const scan = await this.library.scanPaths([fix.path]);
      if (scan.errors[0]) throw new Error(scan.errors[0].error);
    });
  }
}

const errorMessage = (error: unknown) => (error instanceof Error ? error.message : String(error));
