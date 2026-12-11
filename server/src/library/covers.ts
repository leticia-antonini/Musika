import { readdir, rm } from "node:fs/promises";
import { basename, extname, join } from "node:path";
import type { DB } from "../db/index.ts";
import { titleKey } from "../downloader.ts";
import { FOLDER_COVER_NAMES, type Library } from "./library.ts";
import { toAbsolute } from "./paths.ts";

/** Busca de álbuns no Deezer (`search/album`) e download da imagem. Injetáveis nos testes. */
export interface CoverSources {
  searchAlbums: (query: string) => Promise<unknown>;
  download: (url: string) => Promise<{ data: Uint8Array; mime: string } | null>;
}

export type CoverJobStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

export interface CoverJob {
  id: string;
  status: CoverJobStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  /** Álbuns sem capa ou com a mesma capa de outro álbum. */
  total: number;
  done: number;
  found: number;
  notFound: number;
  failed: number;
  current?: string;
  error?: string;
}

interface AlbumRow {
  id: number;
  title: string;
  artist: string;
  coverId: string | null;
}

export const httpCoverDownload: CoverSources["download"] = async (url) => {
  const res = await fetch(url, { signal: AbortSignal.timeout(20_000) });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`A imagem respondeu ${res.status}.`);
  const mime = res.headers.get("content-type")?.split(";")[0] ?? "image/jpeg";
  if (!mime.startsWith("image/")) throw new Error("A resposta não é uma imagem.");
  return { data: new Uint8Array(await res.arrayBuffer()), mime };
};

/**
 * Corrige capas pelo Deezer: álbuns sem capa e álbuns que dividem a capa com outro de nome diferente
 * (músicas avulsas baixadas na mesma pasta pegavam todas o mesmo `cover.jpg`). Só troca quando o
 * Deezer tem um álbum com o mesmo título e artista; a capa vale para o álbum e as faixas dele, e vira
 * o `cover.jpg` da pasta quando a pasta é só desse álbum.
 */
export class CoverFetcher {
  private readonly jobs = new Map<string, CoverJob>();
  private tail: Promise<void> = Promise.resolve();
  private sequence = 0;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
    private readonly sources: CoverSources,
  ) {}

  start(): CoverJob {
    const pending = this.list().find((j) => j.status === "queued" || j.status === "running");
    if (pending) return pending;
    const job: CoverJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      status: "queued",
      createdAt: Date.now(),
      total: 0,
      done: 0,
      found: 0,
      notFound: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    this.tail = this.tail.then(() => this.run(job));
    return job;
  }

  list(): CoverJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  get(id: string) {
    return this.jobs.get(id);
  }

  idle() {
    return this.tail;
  }

  /** Álbuns sem capa, ou cuja capa também é de outro álbum com título diferente. */
  suspects(): AlbumRow[] {
    const albums = this.db
      .query<AlbumRow, []>(
        `SELECT al.id, al.title, ar.name AS artist, al.cover_id AS coverId
         FROM albums al JOIN artists ar ON ar.id = al.artist_id
         WHERE EXISTS (SELECT 1 FROM tracks t WHERE t.album_id = al.id)
         ORDER BY ar.name, al.title`,
      )
      .all();
    const titlesByCover = new Map<string, Set<string>>();
    for (const album of albums) {
      if (!album.coverId) continue;
      const titles = titlesByCover.get(album.coverId) ?? new Set<string>();
      titles.add(titleKey(album.title));
      titlesByCover.set(album.coverId, titles);
    }
    return albums.filter((a) => !a.coverId || (titlesByCover.get(a.coverId)?.size ?? 0) > 1);
  }

  private async run(job: CoverJob) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    try {
      const albums = this.suspects();
      job.total = albums.length;
      for (const album of albums) {
        job.current = `${album.artist} — ${album.title}`;
        try {
          if (await this.fix(album)) job.found++;
          else job.notFound++;
        } catch (error) {
          job.failed++;
          if (errors.length < 5) errors.push(`${job.current}: ${errorMessage(error)}`);
        }
        job.done++;
        // A API pública do Deezer limita a ~50 requisições a cada 5 s.
        await Bun.sleep(150);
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

  private async fix(album: AlbumRow): Promise<boolean> {
    // A busca avançada às vezes não acha singles; a busca simples cobre esses casos.
    let url: string | undefined;
    for (const query of [`artist:"${album.artist}" album:"${album.title}"`, `${album.artist} ${album.title}`]) {
      url = coverUrl(await this.sources.searchAlbums(query), album);
      if (url) break;
    }
    if (!url) return false;
    const image = await this.sources.download(url);
    if (!image || image.data.length === 0) return false;
    const coverId = await this.library.storeCover(image.data, image.mime);
    if (!coverId) return false;
    this.db.transaction(() => {
      this.db.query("UPDATE albums SET cover_id = $coverId WHERE id = $id").run({ coverId, id: album.id });
      // A capa errada das faixas veio da pasta (ou não havia); capas próprias de outras faixas ficam.
      this.db
        .query("UPDATE tracks SET cover_id = $coverId WHERE album_id = $id AND (cover_id IS NULL OR cover_id IS $old)")
        .run({ coverId, id: album.id, old: album.coverId });
    })();
    await this.writeFolderCover(album.id, image);
    return true;
  }

  /** Grava `cover.<ext>` na pasta do álbum quando só ele tem músicas lá (substitui a capa antiga). */
  private async writeFolderCover(albumId: number, image: { data: Uint8Array; mime: string }) {
    const folders = this.db
      .query<{ folder: string; others: number }, { id: number }>(
        `SELECT t.folder,
                (SELECT COUNT(*) FROM tracks o WHERE o.folder = t.folder AND o.album_id <> $id) AS others
         FROM tracks t WHERE t.album_id = $id GROUP BY t.folder`,
      )
      .all({ id: albumId });
    if (folders.length !== 1 || folders[0]?.others !== 0) return;
    const dir = toAbsolute(this.library.root, folders[0].folder);
    for (const name of await readdir(dir).catch(() => [] as string[])) {
      if (
        FOLDER_COVER_NAMES.includes(basename(name, extname(name)).toLowerCase()) &&
        /^\.(jpe?g|png|webp)$/i.test(extname(name))
      ) {
        await rm(join(dir, name), { force: true });
      }
    }
    const ext = image.mime.includes("png") ? "png" : image.mime.includes("webp") ? "webp" : "jpg";
    await Bun.write(join(dir, `cover.${ext}`), image.data);
  }
}

type Json = Record<string, unknown>;
const obj = (v: unknown): Json | undefined =>
  typeof v === "object" && v !== null && !Array.isArray(v) ? (v as Json) : undefined;
const str = (v: unknown) => (typeof v === "string" && v ? v : undefined);

/** A maior capa do primeiro resultado com o mesmo título e artista (comparados sem acentos e sufixos). */
export function coverUrl(body: unknown, album: { title: string; artist: string }): string | undefined {
  const data = obj(body)?.data;
  if (!Array.isArray(data)) return undefined;
  const title = titleKey(album.title);
  const artist = titleKey(album.artist);
  for (const raw of data) {
    const item = obj(raw);
    if (!item || titleKey(str(item.title) ?? "") !== title) continue;
    if (titleKey(str(obj(item.artist)?.name) ?? "") !== artist) continue;
    const url = str(item.cover_xl) ?? str(item.cover_big) ?? str(item.cover_medium);
    if (url) return url;
  }
  return undefined;
}

const errorMessage = (error: unknown) => (error instanceof Error ? error.message : String(error));
