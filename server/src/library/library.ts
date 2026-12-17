import { mkdirSync } from "node:fs";
import { readdir, stat } from "node:fs/promises";
import { basename, dirname, extname, join } from "node:path";
import { type IAudioMetadata, parseFile, updateFile } from "music-metadata/node";
import type { DB } from "../db/index.ts";
import { relinkPlays } from "../listening/matching.ts";
import {
  getOrCreateAlbum,
  getOrCreateArtist,
  getTrack,
  pruneOrphans,
  setTrackArtists,
  splitArtists,
  splitCommaCredit,
  type TrackDto,
  UNKNOWN_ARTIST,
} from "./catalog.ts";
import { audioMime, parentOf, toAbsolute, toRel } from "./paths.ts";

export interface ScanResult {
  added: number;
  updated: number;
  removed: number;
  unchanged: number;
  errors: { path: string; error: string }[];
  startedAt: number;
  finishedAt: number;
}

/** Varredura cancelada antes de remover faixas, porque a biblioteca parece indisponível. */
export class ScanAbortedError extends Error {}

export interface MetadataEdit {
  title: string;
  /** Um ou mais artistas, separados por ";" ou "/". */
  artist: string;
  album: string;
  albumArtist: string;
  year: number | null;
  trackNo: number | null;
  discNo: number | null;
  genre: string | null;
}

interface ExistingRow {
  id: number;
  size: number;
  mtime: number;
  metadata_locked: number;
}

export const FOLDER_COVER_NAMES = ["cover", "folder", "front", "album"];
const COVER_EXT: Record<string, string> = { "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp" };
export const COVER_ID_RE = /^[a-f0-9]{40}\.(jpg|png|webp)$/;

/**
 * A biblioteca: a árvore de pastas em `root` é a fonte dos arquivos, e o banco guarda
 * metadados e o caminho relativo de cada faixa. Mover/renomear arquivos deve passar por
 * `files.ts`, que atualiza os caminhos no banco sem trocar os ids das faixas.
 */
export class Library {
  readonly coversDir: string;
  private running: Promise<ScanResult> | null = null;
  /** Operação que move arquivos em massa; a varredura completa espera ela terminar. */
  private lock: Promise<unknown> | null = null;
  lastScan: ScanResult | null = null;
  /** Motivo da última varredura completa ter falhado; limpo quando uma varredura termina bem. */
  lastScanError: { message: string; at: number } | null = null;
  /** Chamados depois de cada varredura (completa ou de arquivos), por exemplo para analisar o áudio novo. */
  private readonly scanListeners: (() => void)[] = [];

  constructor(
    readonly db: DB,
    readonly root: string,
    dataDir: string,
  ) {
    this.coversDir = join(dataDir, "covers");
    mkdirSync(this.root, { recursive: true });
    mkdirSync(this.coversDir, { recursive: true });
  }

  /** Registra [fn] para rodar depois de cada varredura. */
  afterScan(fn: () => void) {
    this.scanListeners.push(fn);
  }

  private scanned() {
    for (const fn of this.scanListeners) {
      try {
        fn();
      } catch (error) {
        console.error("Falha depois da varredura:", error);
      }
    }
  }

  get scanning() {
    return this.running !== null;
  }

  /** Varredura completa. Chamadas simultâneas reaproveitam a varredura em andamento. */
  scan(): Promise<ScanResult> {
    if (!this.running) {
      const lock = this.lock;
      this.running = (lock ? lock.then(noop, noop).then(() => this.fullScan()) : this.fullScan())
        .then(
          (r) => {
            this.lastScanError = null;
            return r;
          },
          (e: unknown) => {
            this.lastScanError = { message: e instanceof Error ? e.message : String(e), at: Date.now() };
            throw e;
          },
        )
        .finally(() => {
          this.running = null;
        });
    }
    return this.running;
  }

  /** Roda `fn` sem nenhuma varredura completa ao mesmo tempo (espera a atual terminar). */
  async withScanLock<T>(fn: () => Promise<T>): Promise<T> {
    while (this.running) await this.running.then(noop, noop);
    const task = fn();
    this.lock = task;
    try {
      return await task;
    } finally {
      if (this.lock === task) this.lock = null;
    }
  }

  private async fullScan(): Promise<ScanResult> {
    const result = emptyResult();
    const seen = new Set<string>();
    // Qualquer pasta que não possa ser lida cancela a varredura antes de remover faixas: com um HD
    // desmontado ou um volume que não subiu, apagar "o que sumiu" levaria playlists, favoritos e
    // histórico de todas as contas junto.
    for await (const abs of walk(this.root)) {
      const rel = toRel(this.root, abs);
      seen.add(rel);
      await this.scanOne(rel, result);
    }
    const all = this.db.query<{ id: number; path: string }, []>("SELECT id, path FROM tracks").all();
    if (seen.size === 0 && all.length > 0) {
      throw new ScanAbortedError(
        `A pasta de músicas (${this.root}) está vazia, mas o banco tem ${all.length} faixa(s). ` +
          "A varredura foi cancelada sem remover nada. Confira se a pasta está montada.",
      );
    }
    const del = this.db.query("DELETE FROM tracks WHERE id = $id");
    this.db.transaction(() => {
      for (const row of all) {
        if (!seen.has(row.path)) {
          del.run({ id: row.id });
          result.removed++;
        }
      }
      pruneOrphans(this.db);
    })();
    // Escutas sem faixa (importadas, ou de faixas que saíram e voltaram) que agora casam com a biblioteca.
    relinkPlays(this.db);
    result.finishedAt = Date.now();
    this.lastScan = result;
    this.scanned();
    return result;
  }

  /** Indexa (ou reindexa) arquivos específicos, por exemplo logo após um upload. */
  async scanPaths(rels: string[]): Promise<ScanResult> {
    const result = emptyResult();
    for (const rel of rels) await this.scanOne(rel, result, true);
    pruneOrphans(this.db);
    relinkPlays(this.db);
    result.finishedAt = Date.now();
    this.scanned();
    return result;
  }

  private async scanOne(rel: string, result: ScanResult, force = false) {
    const abs = toAbsolute(this.root, rel);
    const mime = audioMime(abs);
    if (!mime) return;
    try {
      const st = await stat(abs);
      const mtime = Math.floor(st.mtimeMs);
      const existing = this.db
        .query<ExistingRow, { path: string }>("SELECT id, size, mtime, metadata_locked FROM tracks WHERE path = $path")
        .get({ path: rel });
      if (existing && !force && existing.size === st.size && existing.mtime === mtime) {
        result.unchanged++;
        return;
      }
      const meta = await parseFile(abs, { duration: true });
      const coverId = (await this.saveEmbeddedCover(meta)) ?? (await this.findFolderCover(dirname(abs)));
      const technical = {
        duration: meta.format.duration ?? 0,
        bitrate: meta.format.bitrate ? Math.round(meta.format.bitrate / 1000) : null,
        mime,
        size: st.size,
        mtime,
        coverId,
        now: Date.now(),
      };
      if (existing?.metadata_locked) {
        this.db
          .query(
            `UPDATE tracks SET duration = $duration, bitrate = $bitrate, mime = $mime, size = $size, mtime = $mtime,
               cover_id = $coverId, updated_at = $now WHERE id = $id`,
          )
          .run({ ...technical, id: existing.id });
        result.updated++;
        return;
      }
      const tags = tagsFrom(meta, rel);
      this.db.transaction(() => {
        const artistIds = tags.artists.map((name) => getOrCreateArtist(this.db, name));
        const artistId = artistIds[0] as number;
        const albumArtistId = getOrCreateArtist(this.db, tags.albumArtist);
        const albumId = getOrCreateAlbum(this.db, tags.album, albumArtistId, tags.year, coverId);
        const params = {
          ...technical,
          path: rel,
          folder: parentOf(rel),
          title: tags.title,
          artistId,
          albumId,
          trackNo: tags.trackNo,
          discNo: tags.discNo,
          year: tags.year,
          genre: tags.genre,
        };
        if (existing) {
          this.db
            .query(
              `UPDATE tracks SET title = $title, artist_id = $artistId, album_id = $albumId, track_no = $trackNo,
                 disc_no = $discNo, year = $year, genre = $genre, duration = $duration, bitrate = $bitrate,
                 mime = $mime, size = $size, mtime = $mtime, cover_id = $coverId, updated_at = $now
               WHERE path = $path`,
            )
            .run(params);
          setTrackArtists(this.db, existing.id, artistIds);
          result.updated++;
        } else {
          const inserted = this.db
            .query<{ id: number }, typeof params>(
              `INSERT INTO tracks (path, folder, title, artist_id, album_id, track_no, disc_no, year, genre, duration,
                 bitrate, mime, size, mtime, cover_id, added_at, updated_at)
               VALUES ($path, $folder, $title, $artistId, $albumId, $trackNo, $discNo, $year, $genre, $duration,
                 $bitrate, $mime, $size, $mtime, $coverId, $now, $now)
               RETURNING id`,
            )
            .get(params) as { id: number };
          setTrackArtists(this.db, inserted.id, artistIds);
          result.added++;
        }
      })();
    } catch (err) {
      result.errors.push({ path: rel, error: err instanceof Error ? err.message : String(err) });
    }
  }

  /**
   * Edita os metadados de uma faixa. Tenta gravar as tags no próprio arquivo; se o formato
   * não suportar escrita, a edição fica só no banco. Em ambos os casos a faixa fica
   * "travada" para que uma nova varredura não sobrescreva a edição.
   */
  async updateMetadata(id: number, edit: MetadataEdit): Promise<{ track: TrackDto; writtenToFile: boolean }> {
    const current = getTrack(this.db, id);
    if (!current) throw new Error("Faixa não encontrada.");
    const abs = toAbsolute(this.root, current.path);
    const artists = splitArtists([edit.artist]);
    let writtenToFile = false;
    try {
      await updateFile(abs, {
        title: edit.title,
        artist: artists.join("; "),
        album: edit.album,
        albumArtist: edit.albumArtist,
        year: edit.year,
        track: edit.trackNo === null ? null : { no: edit.trackNo },
        disk: edit.discNo === null ? null : { no: edit.discNo },
        genres: edit.genre ? [edit.genre] : null,
      });
      writtenToFile = true;
    } catch {
      writtenToFile = false;
    }
    const st = await stat(abs);
    this.db.transaction(() => {
      const artistIds = artists.map((name) => getOrCreateArtist(this.db, name));
      const artistId = artistIds[0] as number;
      const albumArtist = splitArtists([edit.albumArtist || edit.artist])[0] as string;
      const albumArtistId = getOrCreateArtist(this.db, splitCommaCredit(albumArtist, artists)[0] as string);
      const albumId = getOrCreateAlbum(this.db, edit.album, albumArtistId, edit.year, current.coverId);
      this.db
        .query(
          `UPDATE tracks SET title = $title, artist_id = $artistId, album_id = $albumId, track_no = $trackNo,
             disc_no = $discNo, year = $year, genre = $genre, size = $size, mtime = $mtime,
             metadata_locked = 1, updated_at = $now
           WHERE id = $id`,
        )
        .run({
          id,
          title: edit.title,
          artistId,
          albumId,
          trackNo: edit.trackNo,
          discNo: edit.discNo,
          year: edit.year,
          genre: edit.genre,
          size: st.size,
          mtime: Math.floor(st.mtimeMs),
          now: Date.now(),
        });
      setTrackArtists(this.db, id, artistIds);
      pruneOrphans(this.db);
    })();
    return { track: getTrack(this.db, id) as TrackDto, writtenToFile };
  }

  /** Destrava a faixa e relê as tags do arquivo. */
  async unlockMetadata(id: number) {
    const track = getTrack(this.db, id);
    if (!track) throw new Error("Faixa não encontrada.");
    this.db.query("UPDATE tracks SET metadata_locked = 0 WHERE id = $id").run({ id });
    await this.scanPaths([track.path]);
  }

  private async saveEmbeddedCover(meta: IAudioMetadata): Promise<string | null> {
    const pic = meta.common.picture?.[0];
    if (!pic) return null;
    return this.storeCover(pic.data, pic.format);
  }

  /** Capa da pasta (`cover.jpg` e afins), guardada em `coversDir`; o id dela ou null. */
  async findFolderCover(dir: string): Promise<string | null> {
    let entries: string[];
    try {
      entries = await readdir(dir);
    } catch {
      return null;
    }
    for (const name of entries) {
      const ext = extname(name).toLowerCase();
      const stem = basename(name, extname(name)).toLowerCase();
      if (!FOLDER_COVER_NAMES.includes(stem)) continue;
      const mime =
        ext === ".png" ? "image/png" : ext === ".webp" ? "image/webp" : /\.jpe?g$/.test(ext) ? "image/jpeg" : null;
      if (!mime) continue;
      const data = new Uint8Array(await Bun.file(join(dir, name)).arrayBuffer());
      return this.storeCover(data, mime);
    }
    return null;
  }

  /** Capas são guardadas por hash do conteúdo, então álbuns com a mesma arte compartilham o arquivo. */
  async storeCover(data: Uint8Array, format: string): Promise<string | null> {
    const ext = COVER_EXT[format.toLowerCase()] ?? (format.toLowerCase().includes("png") ? "png" : "jpg");
    const hash = new Bun.CryptoHasher("sha1").update(data).digest("hex");
    const id = `${hash}.${ext}`;
    const file = Bun.file(join(this.coversDir, id));
    if (!(await file.exists())) await Bun.write(file, data);
    return id;
  }
}

const noop = () => {};

function emptyResult(): ScanResult {
  return { added: 0, updated: 0, removed: 0, unchanged: 0, errors: [], startedAt: Date.now(), finishedAt: 0 };
}

export async function* walk(dir: string): AsyncGenerator<string> {
  let entries: import("node:fs").Dirent[];
  try {
    entries = await readdir(dir, { withFileTypes: true });
  } catch (err) {
    const reason = err instanceof Error ? err.message : String(err);
    throw new ScanAbortedError(
      `Não foi possível ler a pasta ${dir}; a varredura foi cancelada sem remover nada. (${reason})`,
    );
  }
  for (const entry of entries) {
    if (entry.name.startsWith(".")) continue;
    const abs = join(dir, entry.name);
    if (entry.isDirectory()) yield* walk(abs);
    else if (entry.isFile() && audioMime(entry.name)) yield abs;
  }
}

function firstNumber(value: number | null | undefined): number | null {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function tagsFrom(meta: IAudioMetadata, rel: string) {
  const c = meta.common;
  const fileName = basename(rel, extname(rel));
  const folderName = basename(parentOf(rel)) || "Sem álbum";
  // `artists` vem de tags com vários valores; senão, o texto de `artist` é separado em nomes.
  const credited = c.artists?.length ? c.artists : [c.artist ?? ""];
  let artists = splitArtists(credited);
  let albumArtists = splitArtists(c.albumArtists?.length ? c.albumArtists : [c.albumArtist ?? ""]);
  const hasAlbumArtist = albumArtists[0] !== UNKNOWN_ARTIST;
  if (artists[0] === UNKNOWN_ARTIST && hasAlbumArtist) artists = albumArtists;
  albumArtists = albumArtists.flatMap((name) => splitCommaCredit(name, artists));
  return {
    title: c.title?.trim() || fileName,
    artists,
    // O álbum fica com um artista só (o primeiro), para não repartir o mesmo disco.
    albumArtist: (hasAlbumArtist ? albumArtists[0] : artists[0]) as string,
    album: c.album?.trim() || folderName,
    year: firstNumber(c.year),
    trackNo: firstNumber(c.trackNumber),
    discNo: firstNumber(c.discNumber),
    genre: c.genres?.[0]?.trim() || null,
  };
}
