import { copyFile, mkdir, readdir, rm, rmdir, stat } from "node:fs/promises";
import { basename, extname, join } from "node:path";
import type { DB } from "../db/index.ts";
import { movePath } from "./files.ts";
import { FOLDER_COVER_NAMES, type Library } from "./library.ts";
import { audioMime, parentOf, toAbsolute } from "./paths.ts";

export type OrganizeStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

/** Reorganização da biblioteca em `Artista/Álbum/NN - Título.ext`. */
export interface OrganizeJob {
  id: string;
  status: OrganizeStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  total: number;
  /** Faixas já verificadas (movidas ou que já estavam no lugar). */
  done: number;
  moved: number;
  failed: number;
  current?: string;
  error?: string;
}

interface TrackRow {
  id: number;
  path: string;
  title: string;
  trackNo: number | null;
  album: string;
  albumArtist: string;
}

/** Troca o que não pode ir num nome de arquivo (como o deemix faz) e evita nomes ocultos ou vazios. */
export function safeName(name: string): string {
  const cleaned = name
    // biome-ignore lint/suspicious/noControlCharactersInRegex: caracteres de controle não podem ir em nomes de arquivo.
    .replace(/[\\/:*?"<>|\u0000-\u001f]/g, "_")
    .replace(/\s+/g, " ")
    .trim()
    .replace(/^\.+/, (m) => "_".repeat(m.length))
    .replace(/[. ]+$/, "")
    .slice(0, 150)
    .trim();
  return cleaned || "_";
}

/** Caminho relativo onde a faixa deveria estar: `Artista do álbum/Álbum/NN - Título.ext`. */
export function targetPath(track: Omit<TrackRow, "id">): string {
  const ext = extname(track.path).toLowerCase();
  const number = track.trackNo !== null && track.trackNo > 0 ? `${String(track.trackNo).padStart(2, "0")} - ` : "";
  return `${safeName(track.albumArtist)}/${safeName(track.album)}/${safeName(`${number}${track.title}`)}${ext}`;
}

/**
 * Move as músicas para `Artista/Álbum/NN - Título.ext` (o mesmo formato dos downloads), pelos metadados
 * do banco. Passa por `movePath`, então as faixas mantêm o id e a letra .lrc vai junto. A capa da pasta
 * de origem é copiada, e pastas que ficam sem músicas são apagadas se não sobrar nada além da capa.
 */
export class Organizer {
  private readonly jobs = new Map<string, OrganizeJob>();
  private tail: Promise<void> = Promise.resolve();
  private sequence = 0;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
  ) {}

  /** Enfileira a reorganização da biblioteca toda (reaproveita uma que ainda não terminou). */
  start(): OrganizeJob {
    const pending = this.list().find((j) => j.status === "queued" || j.status === "running");
    if (pending) return pending;
    const job: OrganizeJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      status: "queued",
      createdAt: Date.now(),
      total: 0,
      done: 0,
      moved: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    // Sem varredura completa ao mesmo tempo: ela apagaria do banco as faixas no meio da mudança.
    this.tail = this.tail.then(() => this.library.withScanLock(() => this.run(job)));
    return job;
  }

  list(): OrganizeJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  get(id: string) {
    return this.jobs.get(id);
  }

  /** Espera a fila esvaziar (testes). */
  idle() {
    return this.tail;
  }

  private async run(job: OrganizeJob) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    // Pastas de onde saíram músicas, para copiar a capa e limpar as que ficarem vazias.
    const touched = new Set<string>();
    try {
      const tracks = this.db
        .query<TrackRow, []>(
          `SELECT t.id, t.path, t.title, t.track_no AS trackNo, al.title AS album, ar.name AS albumArtist
           FROM tracks t JOIN albums al ON al.id = t.album_id JOIN artists ar ON ar.id = al.artist_id
           ORDER BY t.path`,
        )
        .all();
      job.total = tracks.length;
      // Calculado antes de mover: conforme as músicas saem, a pasta mista pareceria de um álbum só.
      this.mixedFolders = new Set(
        this.db
          .query<{ folder: string }, []>(
            "SELECT folder FROM tracks GROUP BY folder HAVING COUNT(DISTINCT album_id) > 1",
          )
          .all()
          .map((r) => r.folder),
      );
      const taken = new Set(tracks.map((t) => t.path.toLowerCase()));
      for (const track of tracks) {
        job.current = track.path;
        try {
          const target = targetPath(track);
          if (target !== track.path) {
            const dst = await this.freePath(target, track.path, taken);
            if (dst !== track.path) {
              await this.carryCover(parentOf(track.path), parentOf(dst));
              await movePath(this.library, track.path, dst);
              taken.delete(track.path.toLowerCase());
              taken.add(dst.toLowerCase());
              touched.add(parentOf(track.path));
              job.moved++;
            }
          }
        } catch (error) {
          job.failed++;
          if (errors.length < 5) errors.push(`${track.path}: ${errorMessage(error)}`);
        }
        job.done++;
      }
      job.current = undefined;
      for (const dir of touched) await this.removeIfEmpty(dir);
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

  /**
   * O destino, ou "Nome (1).ext" se já houver outra música lá. Devolve o próprio caminho atual quando a
   * única diferença para o destino é um sufixo desses (a faixa já está no lugar).
   */
  private async freePath(target: string, current: string, taken: Set<string>): Promise<string> {
    const ext = extname(target);
    const stem = target.slice(0, target.length - ext.length);
    for (let i = 0; ; i++) {
      const candidate = i === 0 ? target : `${stem} (${i})${ext}`;
      if (candidate === current) return current;
      // A própria faixa numa pasta que só muda nas maiúsculas ("Of" → "of") não ocupa o destino.
      if (
        candidate.toLowerCase() === current.toLowerCase() &&
        !(await exists(toAbsolute(this.library.root, candidate)))
      ) {
        return candidate;
      }
      if (!taken.has(candidate.toLowerCase()) && !(await exists(toAbsolute(this.library.root, candidate)))) {
        return candidate;
      }
    }
  }

  /**
   * As capas de pasta (cover.jpg etc.) valem para o álbum; o destino ganha uma cópia se não tiver. Só
   * quando a pasta de origem é de um álbum só: numa pasta com músicas de vários álbuns (as avulsas que o
   * deemix soltava na raiz), a capa é de um deles e espalharia a arte errada.
   */
  private mixedFolders = new Set<string>();

  private async carryCover(fromDir: string, toDir: string) {
    if (fromDir === toDir) return;
    if (this.mixedFolders.has(fromDir)) return;
    const from = await coverFiles(toAbsolute(this.library.root, fromDir));
    if (from.length === 0) return;
    const toAbs = toAbsolute(this.library.root, toDir);
    if ((await coverFiles(toAbs)).length > 0) return;
    await mkdir(toAbs, { recursive: true });
    for (const abs of from) await copyFile(abs, join(toAbs, basename(abs)));
  }

  /** Apaga a pasta (e as pastas-mãe) se não sobrou nada além de capas. */
  private async removeIfEmpty(dir: string) {
    for (let rel = dir; rel; rel = parentOf(rel)) {
      const abs = toAbsolute(this.library.root, rel);
      let names: string[];
      try {
        names = await readdir(abs);
      } catch {
        continue;
      }
      const covers = await coverFiles(abs);
      if (names.length !== covers.length) return;
      for (const cover of covers) await rm(cover, { force: true });
      await rmdir(abs).catch(() => {});
    }
  }
}

async function coverFiles(dirAbs: string): Promise<string[]> {
  const names = await readdir(dirAbs).catch(() => [] as string[]);
  return names
    .filter((name) => {
      const stem = basename(name, extname(name)).toLowerCase();
      return FOLDER_COVER_NAMES.includes(stem) && /^\.(jpe?g|png|webp)$/i.test(extname(name)) && !audioMime(name);
    })
    .map((name) => join(dirAbs, name));
}

async function exists(abs: string) {
  try {
    await stat(abs);
    return true;
  } catch {
    return false;
  }
}

const errorMessage = (error: unknown) => (error instanceof Error ? error.message : String(error));
