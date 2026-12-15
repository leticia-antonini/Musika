import { mkdir, rename, rm, rmdir } from "node:fs/promises";
import { basename, dirname, extname, join } from "node:path";
import { parseFile, updateFile } from "music-metadata/node";
import type { DB } from "../db/index.ts";
import { type DeezerSession, titleKey } from "../downloader.ts";
import { getTrack } from "./catalog.ts";
import { replaceTrackFile } from "./files.ts";
import type { Library } from "./library.ts";
import { normalizeRel, toAbsolute } from "./paths.ts";
import { readSource, type Transcoder } from "./transcode.ts";

/** Abaixo disso (kbps), a faixa é candidata a ser baixada de novo. */
const MIN_BITRATE = 300;
/** Diferença máxima de duração (s) entre a faixa e um resultado da busca no Deezer. */
const DURATION_TOLERANCE = 3;

/** API pública do Deezer e o login para baixar. Injetáveis nos testes. */
export interface UpgradeSources {
  /** `GET /track/isrc:<código>`: o JSON cru, ou um erro se não existir. */
  trackByIsrc: (isrc: string) => Promise<unknown>;
  /** `GET /search/track?q=`: o JSON cru. */
  searchTracks: (query: string) => Promise<unknown>;
  openSession: () => Promise<DeezerSession>;
}

export type UpgradeStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

/** Baixa de novo em MP3 320 e converte para Opus as faixas de qualidade baixa de uma pasta. */
export interface UpgradeJob {
  id: string;
  path: string;
  status: UpgradeStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  total: number;
  done: number;
  upgraded: number;
  notFound: number;
  failed: number;
  current?: string;
  error?: string;
}

interface Candidate {
  id: number;
  path: string;
  title: string;
  duration: number | null;
  artist: string;
}

/**
 * "Baixar de novo em 320": para as músicas em menos de 300 kbps (ou Opus convertidos de um arquivo
 * assim, ou de origem desconhecida), acha a faixa no Deezer pelo ISRC (ou por artista, título e
 * duração), baixa em MP3 320 sem cair para 128, converte para Opus e troca o arquivo no lugar. Só o áudio
 * muda: a faixa mantém o id, a letra .lrc (mesmo nome), a capa e os metadados que tinha (título, artistas,
 * álbum, número), gravados no arquivo novo. A versão achada pode ser de outro lançamento (um single, uma
 * coletânea), e as tags dela tiravam a faixa do álbum.
 */
export class Upgrader {
  private readonly jobs = new Map<string, UpgradeJob>();
  private tail: Promise<void> = Promise.resolve();
  private sequence = 0;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
    private readonly transcoder: Transcoder,
    private readonly sources: UpgradeSources,
  ) {}

  /** Faixas da pasta (e subpastas; "" é a biblioteca toda) que seriam baixadas de novo. */
  candidates(rel: string): Candidate[] {
    const folder = normalizeRel(rel);
    return this.db
      .query<Candidate, { folder: string; prefix: string; min: number }>(
        `SELECT t.id, t.path, t.title, t.duration, ar.name AS artist
         FROM tracks t JOIN artists ar ON ar.id = t.artist_id
         WHERE ($folder = '' OR t.folder = $folder OR t.folder LIKE $prefix ESCAPE '\\')
           AND CASE WHEN lower(t.path) LIKE '%.opus' THEN t.source_bitrate IS NULL OR t.source_bitrate < $min
                    ELSE t.bitrate IS NULL OR t.bitrate < $min END
         ORDER BY t.path`,
      )
      .all({ folder, prefix: `${folder.replace(/[\\%_]/g, (c) => `\\${c}`)}/%`, min: MIN_BITRATE });
  }

  start(rel: string): UpgradeJob {
    if (!this.transcoder.available) throw new Error("O ffmpeg não está disponível no servidor.");
    const path = normalizeRel(rel);
    const pending = this.list().find((j) => j.path === path && (j.status === "queued" || j.status === "running"));
    if (pending) return pending;
    const job: UpgradeJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      path,
      status: "queued",
      createdAt: Date.now(),
      total: 0,
      done: 0,
      upgraded: 0,
      notFound: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    this.tail = this.tail.then(() => this.run(job));
    return job;
  }

  list(): UpgradeJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  get(id: string) {
    return this.jobs.get(id);
  }

  idle() {
    return this.tail;
  }

  private async run(job: UpgradeJob) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    // Pasta oculta na biblioteca (a varredura ignora), no mesmo disco: o rename final não copia.
    const tmp = join(this.library.root, ".musika-upgrade", job.id);
    let session: DeezerSession | undefined;
    try {
      const tracks = this.candidates(job.path);
      job.total = tracks.length;
      await mkdir(tmp, { recursive: true });
      for (const track of tracks) {
        job.current = track.path;
        let deezerId: string | null = null;
        try {
          deezerId = await this.findTrack(track);
          if (!deezerId) job.notFound++;
        } catch (error) {
          job.failed++;
          if (errors.length < 5) errors.push(`${track.path}: ${errorMessage(error)}`);
        }
        if (deezerId) {
          // Só faz login quando há algo a baixar; um erro de login para o job inteiro.
          session ??= await this.sources.openSession();
          try {
            await this.upgrade(track, await session.download(deezerId, tmp));
            job.upgraded++;
          } catch (error) {
            job.failed++;
            if (errors.length < 5) errors.push(`${track.path}: ${errorMessage(error)}`);
          }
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
      await rm(tmp, { recursive: true, force: true });
      await rmdir(dirname(tmp)).catch(() => {});
      const finished = this.list().filter((j) => j.status !== "queued" && j.status !== "running");
      for (const old of finished.slice(20)) this.jobs.delete(old.id);
    }
  }

  /** Id da faixa no Deezer: pelo ISRC gravado no arquivo, senão pela busca de artista e título. */
  private async findTrack(track: Candidate): Promise<string | null> {
    const abs = toAbsolute(this.library.root, track.path);
    const meta = await parseFile(abs, { skipCovers: true, skipPostHeaders: true }).catch(() => null);
    // Opus convertidos de MP3 pelo ffmpeg guardam o ISRC como "TSRC", que o music-metadata não mapeia.
    const native = Object.values(meta?.native ?? {})
      .flat()
      .find((tag) => /^(TSRC|ISRC)$/i.test(tag.id) && typeof tag.value === "string")?.value as string | undefined;
    const isrc = (meta?.common.isrcs?.[0] ?? native)?.trim();
    if (isrc && /^[A-Z0-9]{12}$/i.test(isrc)) {
      const found = obj(await this.sources.trackByIsrc(isrc).catch(() => null));
      const id = found?.id;
      if (!obj(found?.error) && (typeof id === "number" || typeof id === "string") && matches(found, track, false)) {
        return String(id);
      }
    }
    for (const query of [`artist:"${track.artist}" track:"${track.title}"`, `${track.artist} ${track.title}`]) {
      const data = obj(await this.sources.searchTracks(query))?.data;
      if (!Array.isArray(data)) continue;
      for (const raw of data) {
        const item = obj(raw);
        if (item && (typeof item.id === "number" || typeof item.id === "string") && matches(item, track, true)) {
          return String(item.id);
        }
      }
    }
    return null;
  }

  /** Converte o MP3 baixado e troca o arquivo da faixa pelo .opus (com o mesmo nome-base). */
  private async upgrade(track: Candidate, downloaded: string) {
    const curAbs = toAbsolute(this.library.root, track.path);
    const dir = dirname(curAbs);
    const stem = basename(curAbs, extname(curAbs));
    const partAbs = join(dir, `.${stem}.opus.part`);
    const dstRel = `${track.path.slice(0, track.path.length - extname(track.path).length)}.opus`;
    const dstAbs = toAbsolute(this.library.root, dstRel);
    const tags = getTrack(this.db, track.id);
    if (!tags) throw new Error("A faixa saiu da biblioteca.");
    let sourceBitrate: number | null;
    try {
      // A capa do arquivo atual (ou nenhuma, e vale a da pasta), não a do lançamento achado no Deezer.
      const { picture } = await readSource(curAbs);
      sourceBitrate = await this.transcoder.encode(downloaded, partAbs, picture);
      if (sourceBitrate !== null && sourceBitrate < MIN_BITRATE) {
        throw new Error(`O Deezer entregou ${sourceBitrate} kbps, não 320.`);
      }
      // Uma varredura completa no meio da troca apagaria a faixa do banco.
      await this.library.withScanLock(async () => {
        if (dstRel !== track.path) {
          if (await Bun.file(dstAbs).exists()) throw new Error(`Já existe ${basename(dstAbs)} nesta pasta.`);
          await rename(partAbs, dstAbs);
          replaceTrackFile(this.library, track.path, dstRel);
          await rm(curAbs, { force: true });
        } else {
          await rename(partAbs, dstAbs);
        }
        try {
          await updateFile(dstAbs, {
            title: tags.title,
            artist: tags.artists.map((a) => a.name).join("; "),
            album: tags.albumTitle,
            albumArtist: tags.albumArtistName,
            year: tags.year,
            track: { no: tags.trackNo },
            disk: { no: tags.discNo },
            genres: tags.genre ? [tags.genre] : null,
          });
        } catch {
          // Sem gravar as tags, a releitura pegaria as do Deezer: a faixa fica travada com as do banco.
          this.db.query("UPDATE tracks SET metadata_locked = 1 WHERE id = $id").run({ id: track.id });
        }
        const scan = await this.library.scanPaths([dstRel]);
        if (scan.errors[0]) throw new Error(`Baixada, mas a leitura do .opus falhou: ${scan.errors[0].error}`);
        this.db
          .query("UPDATE tracks SET source_bitrate = $sourceBitrate WHERE id = $id")
          .run({ sourceBitrate, id: track.id });
      });
    } finally {
      await rm(partAbs, { force: true });
      await rm(downloaded, { force: true });
    }
  }
}

type Json = Record<string, unknown>;
const obj = (v: unknown): Json | undefined =>
  typeof v === "object" && v !== null && !Array.isArray(v) ? (v as Json) : undefined;

/** Mesmo título e artista (sem acentos e sufixos) e duração parecida; pelo ISRC, basta a duração. */
function matches(item: Json | undefined, track: Candidate, byName: boolean): boolean {
  if (!item) return false;
  const duration = typeof item.duration === "number" ? item.duration : null;
  if (duration !== null && track.duration !== null && Math.abs(duration - track.duration) > DURATION_TOLERANCE) {
    return false;
  }
  if (!byName) return true;
  const title = typeof item.title === "string" ? item.title : "";
  const artist = obj(item.artist)?.name;
  return (
    titleKey(title) === titleKey(track.title) &&
    typeof artist === "string" &&
    titleKey(artist) === titleKey(track.artist)
  );
}

const errorMessage = (error: unknown) => (error instanceof Error ? error.message : String(error));
