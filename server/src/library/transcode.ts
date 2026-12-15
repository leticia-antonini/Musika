import { readdir, rename, rm, stat } from "node:fs/promises";
import { basename, dirname, extname, join } from "node:path";
import { parseFile } from "music-metadata/node";
import { replaceTrackFile } from "./files.ts";
import { FOLDER_COVER_NAMES, type Library, walk } from "./library.ts";
import { audioMime, normalizeRel, PathError, toAbsolute, toRel } from "./paths.ts";

export interface TranscoderConfig {
  /** Executável do ffmpeg (nome no PATH ou caminho absoluto). */
  ffmpegPath: string;
}

/** Bitrate fixo do Opus, em kbps. */
export const OPUS_BITRATE = 128;

export type TranscodeStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

/** Conversão para Opus de um arquivo ou pasta que já está na biblioteca. */
export interface TranscodeJob {
  id: string;
  path: string;
  status: TranscodeStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  total: number;
  done: number;
  failed: number;
  current?: string;
  error?: string;
}

export interface Picture {
  format: string;
  data: Uint8Array;
}

/** A capa embutida no original (a primeira; capas enormes ficam de fora) e o bitrate dele, em kbps. */
export async function readSource(abs: string): Promise<{ picture: Picture | null; bitrate: number | null }> {
  try {
    const meta = await parseFile(abs, { skipPostHeaders: true });
    const bitrate = meta.format.bitrate ? Math.round(meta.format.bitrate / 1000) : null;
    const pic = meta.common.picture?.[0];
    if (!pic || pic.data.length === 0 || pic.data.length > 8 * 1024 * 1024) return { picture: null, bitrate };
    return {
      picture: { format: pic.format.includes("/") ? pic.format : `image/${pic.format}`, data: pic.data },
      bitrate,
    };
  } catch {
    // Sem capa: a faixa só fica sem arte, não é motivo para falhar a conversão.
    return { picture: null, bitrate: null };
  }
}

/** Bloco PICTURE do FLAC (capa frontal) em base64, escapado para o formato ffmetadata. */
export function pictureBlock(picture: Picture): string {
  const mime = new TextEncoder().encode(picture.format);
  const block = new Uint8Array(32 + mime.length + picture.data.length);
  const view = new DataView(block.buffer);
  view.setUint32(0, 3); // tipo 3: capa frontal
  view.setUint32(4, mime.length);
  block.set(mime, 8);
  // Descrição vazia, largura, altura, profundidade e cores zerados (permitido pelo formato).
  view.setUint32(28 + mime.length, picture.data.length);
  block.set(picture.data, 32 + mime.length);
  return Buffer.from(block)
    .toString("base64")
    .replace(/[=;#\\]/g, (c) => `\\${c}`);
}

const isOpus = (path: string) => extname(path).toLowerCase() === ".opus";

/**
 * Codifica com o ffmpeg ao lado do deemix. A conversão troca o arquivo no lugar: o .opus ganha o mesmo
 * nome-base (a letra .lrc continua valendo), a faixa mantém o id no banco e o original é apagado.
 */
export class Transcoder {
  private readonly jobs = new Map<string, TranscodeJob>();
  private tail: Promise<void> = Promise.resolve();
  private sequence = 0;

  constructor(
    private readonly library: Library,
    private readonly config: TranscoderConfig,
  ) {}

  get available() {
    return Boolean(Bun.which(this.config.ffmpegPath));
  }

  /**
   * Converte um arquivo de áudio da biblioteca para Opus e devolve o novo caminho relativo. Se algo
   * falhar, o original fica intacto. Arquivos que já são .opus voltam sem mudança.
   */
  async toOpus(rel: string): Promise<string> {
    const src = normalizeRel(rel);
    if (!audioMime(src)) throw new PathError("Não é um arquivo de áudio.");
    if (isOpus(src)) return src;
    const srcAbs = toAbsolute(this.library.root, src);
    const dir = dirname(srcAbs);
    const stem = basename(srcAbs, extname(srcAbs));
    const dstAbs = join(dir, `${stem}.opus`);
    const dst = toRel(this.library.root, dstAbs);
    if (await exists(dstAbs)) throw new PathError(`Já existe ${basename(dstAbs)} nesta pasta.`);

    // Começa com ponto: a varredura e o painel ignoram o temporário enquanto o ffmpeg escreve.
    const tmpAbs = join(dir, `.${stem}.opus.part`);
    let sourceBitrate: number | null;
    try {
      sourceBitrate = await this.encode(srcAbs, tmpAbs);
      await rename(tmpAbs, dstAbs);
    } catch (error) {
      await rm(tmpAbs, { force: true });
      throw error;
    }
    replaceTrackFile(this.library, src, dst);
    await rm(srcAbs, { force: true });
    const scan = await this.library.scanPaths([dst]);
    const scanError = scan.errors[0];
    if (scanError) throw new Error(`Convertida, mas a leitura do .opus falhou: ${scanError.error}`);
    this.library.db
      .query("UPDATE tracks SET source_bitrate = $sourceBitrate WHERE path = $dst")
      .run({ sourceBitrate, dst });
    return dst;
  }

  /**
   * Codifica `srcAbs` em Opus no arquivo `dstAbs` (que deve começar com ponto, para a varredura ignorar
   * enquanto o ffmpeg escreve) e devolve o bitrate do original, em kbps. A capa vai junto: a do original,
   * ou [cover] quando dado (null: sem capa).
   */
  async encode(srcAbs: string, dstAbs: string, cover?: Picture | null): Promise<number | null> {
    const dir = dirname(dstAbs);
    const source = await readSource(srcAbs);
    const picture = cover === undefined ? source.picture : cover;
    // O muxer Ogg do ffmpeg não aceita a capa como stream; ela vai na tag METADATA_BLOCK_PICTURE, por um
    // arquivo ffmetadata (a capa em base64 não cabe numa linha de comando).
    const metaAbs = `${dstAbs}.ffmeta`;
    if (picture) await Bun.write(metaAbs, `;FFMETADATA1\nMETADATA_BLOCK_PICTURE=${pictureBlock(picture)}\n`);
    try {
      await this.run([
        "-i",
        srcAbs,
        ...(picture ? ["-f", "ffmetadata", "-i", metaAbs] : []),
        "-map",
        "0:a:0",
        "-map_metadata",
        "0",
        ...(picture ? ["-map_metadata", "1"] : []),
        "-c:a",
        "libopus",
        "-b:a",
        `${OPUS_BITRATE}k`,
        "-vbr",
        "on",
        "-f",
        "opus",
        dstAbs,
      ]);
      await this.keepCover(picture, dir);
    } finally {
      await rm(metaAbs, { force: true });
    }
    return source.bitrate;
  }

  /** Enfileira a conversão de um arquivo ou de todas as músicas de uma pasta (recursivamente). */
  async convert(rel: string): Promise<TranscodeJob> {
    if (!this.available) throw new TranscoderUnavailableError();
    const path = normalizeRel(rel);
    const abs = toAbsolute(this.library.root, path);
    const st = await stat(abs);
    if (st.isFile() && !audioMime(path)) throw new PathError("Não é um arquivo de áudio.");
    const job: TranscodeJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      path,
      status: "queued",
      createdAt: Date.now(),
      total: 0,
      done: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    this.tail = this.tail.then(() => this.runJob(job, st.isDirectory()));
    return job;
  }

  list(): TranscodeJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  get(id: string) {
    return this.jobs.get(id);
  }

  private async runJob(job: TranscodeJob, isDir: boolean) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    try {
      const files: string[] = [];
      if (isDir) {
        for await (const abs of walk(toAbsolute(this.library.root, job.path))) {
          const rel = toRel(this.library.root, abs);
          if (!isOpus(rel)) files.push(rel);
        }
      } else if (!isOpus(job.path)) {
        files.push(job.path);
      }
      job.total = files.length;
      for (const rel of files) {
        job.current = rel;
        try {
          await this.toOpus(rel);
          job.done++;
        } catch (error) {
          job.failed++;
          if (errors.length < 5) errors.push(`${rel}: ${errorMessage(error)}`);
        }
      }
      job.status = job.failed === 0 ? "completed" : job.done > 0 ? "completed_with_errors" : "failed";
      if (errors.length) job.error = errors.join(" · ");
    } catch (error) {
      job.status = "failed";
      job.error = errorMessage(error);
    } finally {
      job.current = undefined;
      job.finishedAt = Date.now();
      this.trimHistory();
    }
  }

  /** Além de embutida, a capa vira `cover.jpg` da pasta (se ela não tiver), para outros players. */
  private async keepCover(picture: Picture | null, dir: string) {
    if (!picture) return;
    const names = await readdir(dir).catch(() => [] as string[]);
    const hasFolderCover = names.some((name) =>
      FOLDER_COVER_NAMES.includes(basename(name, extname(name)).toLowerCase()),
    );
    if (hasFolderCover) return;
    const ext = picture.format.toLowerCase().includes("png") ? "png" : "jpg";
    await Bun.write(join(dir, `cover.${ext}`), picture.data);
  }

  private async run(args: string[]) {
    const proc = Bun.spawn([this.config.ffmpegPath, "-hide_banner", "-loglevel", "error", "-nostdin", "-y", ...args], {
      stdin: "ignore",
      stdout: "ignore",
      stderr: "pipe",
    });
    const [code, stderr] = await Promise.all([proc.exited, new Response(proc.stderr).text()]);
    if (code !== 0) {
      const detail = stderr.trim().split("\n").at(-1) ?? "";
      throw new Error(`O ffmpeg falhou (código ${code})${detail ? `: ${detail}` : "."}`);
    }
  }

  private trimHistory() {
    const finished = this.list().filter((job) => job.status !== "queued" && job.status !== "running");
    for (const job of finished.slice(50)) this.jobs.delete(job.id);
  }
}

export class TranscoderUnavailableError extends Error {
  constructor() {
    super("O ffmpeg não está disponível no servidor; instale-o ou configure MUSIKA_FFMPEG_PATH.");
  }
}

const errorMessage = (error: unknown) => (error instanceof Error ? error.message : String(error));

async function exists(abs: string) {
  try {
    await stat(abs);
    return true;
  } catch {
    return false;
  }
}
