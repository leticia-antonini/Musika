import { Deezer, TrackFormats } from "@karlincoder/deezer-sdk";

import type { Library } from "./library/library.ts";

type DeemixJobStatus = "queued" | "downloading" | "completed" | "completed_with_errors" | "failed";

export interface DownloadJob {
  id: string;
  url: string;
  bitrate: string;
  status: DeemixJobStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  progress: number;
  currentTrack?: string;
  completedTracks: number;
  failedTracks: number;
  error?: string;
}

export interface DownloaderConfig {
  arl: string | undefined;
  bitrate: string;
  maxConcurrent: number;
}

type DeemixDownloadObject = {
  size: number;
  downloaded: number;
  failed: number;
  title: string;
  isCanceled: boolean;
};

type DeemixListenerData = Record<string, unknown>;

type DeemixRuntime = {
  DEFAULT_SETTINGS: Record<string, unknown>;
  OverwriteOption: { DONT_OVERWRITE: string };
  Downloader: new (
    deezer: Deezer,
    downloadObject: DeemixDownloadObject,
    settings: Record<string, unknown>,
    listener: { send: (event: string, data?: DeemixListenerData) => void },
  ) => { start: () => Promise<void> };
  generateDownloadObject: (
    deezer: Deezer,
    url: string,
    bitrate: number,
    plugins: Record<string, never>,
    listener: { send: (event: string, data?: DeemixListenerData) => void },
  ) => Promise<DeemixDownloadObject | DeemixDownloadObject[]>;
};

const FORMATS: Record<string, number> = {
  "128": TrackFormats.MP3_128,
  "320": TrackFormats.MP3_320,
  flac: TrackFormats.FLAC,
};

/** Integra a biblioteca deemix no processo Bun e indexa as faixas após cada job. */
export class Downloader {
  private readonly jobs = new Map<string, DownloadJob>();
  private active = 0;
  private sequence = 0;

  constructor(
    private readonly library: Library,
    private readonly config: DownloaderConfig,
  ) {}

  get enabled() {
    return Boolean(this.config.arl?.trim());
  }

  enqueue(url: string, bitrate = this.config.bitrate): DownloadJob {
    if (!this.enabled) throw new Error("Configure MUSIKA_DEEMIX_ARL no servidor para habilitar downloads.");
    this.validateUrl(url);
    if (!(bitrate in FORMATS)) throw new Error("Qualidade inválida.");

    const job: DownloadJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      url,
      bitrate,
      status: "queued",
      createdAt: Date.now(),
      progress: 0,
      completedTracks: 0,
      failedTracks: 0,
    };
    this.jobs.set(job.id, job);
    void this.pump();
    return job;
  }

  list(): DownloadJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  get(id: string) {
    return this.jobs.get(id);
  }

  private validateUrl(input: string) {
    let url: URL;
    try {
      url = new URL(input);
    } catch {
      throw new Error("Informe um link válido do Deezer.");
    }
    const host = url.hostname.toLowerCase();
    const deezerHost = host === "deezer.com" || host.endsWith(".deezer.com") || host === "deezer.page.link";
    if (url.protocol !== "https:" || !deezerHost || url.username || url.password) {
      throw new Error("Use um link HTTPS de faixa, álbum, playlist ou artista do Deezer.");
    }
  }

  private async pump() {
    while (this.active < this.config.maxConcurrent) {
      const job = [...this.jobs.values()].find((candidate) => candidate.status === "queued");
      if (!job) return;
      this.active++;
      void this.run(job).finally(() => {
        this.active--;
        void this.pump();
      });
    }
  }

  private async run(job: DownloadJob) {
    job.status = "downloading";
    job.startedAt = Date.now();
    try {
      const [{ DEFAULT_SETTINGS, Downloader: DeemixEngine, OverwriteOption, generateDownloadObject }, arl] =
        await Promise.all([
          import("@karlincoder/deemix").then((module) => module as unknown as DeemixRuntime),
          Promise.resolve(this.config.arl?.trim()),
        ]);
      if (!arl) throw new Error("O ARL do Deezer não está configurado.");

      const format = FORMATS[job.bitrate];
      if (format === undefined) throw new Error("Qualidade inválida.");

      const deezer = new Deezer();
      if (!(await deezer.loginViaArl(arl))) throw new Error("Não foi possível autenticar no Deezer. Verifique o ARL.");

      const listener = {
        send: (event: string, data?: DeemixListenerData) => {
          if (event !== "updateQueue" || !data) return;
          if (typeof data.progress === "number") job.progress = Math.max(job.progress, data.progress);
          if (typeof data.data === "object" && data.data !== null) {
            const track = data.data as Record<string, unknown>;
            if (typeof track.title === "string") {
              const artist = typeof track.artist === "string" ? `${track.artist} — ` : "";
              job.currentTrack = `${artist}${track.title}`;
            }
          }
          if (data.downloaded === true) job.completedTracks++;
          if (data.failed === true) job.failedTracks++;
        },
      };

      const downloadObjects = await generateDownloadObject(deezer, job.url, format, {}, listener);
      const items = Array.isArray(downloadObjects) ? downloadObjects : [downloadObjects];
      if (items.length === 0) throw new Error("O link não contém itens para baixar.");

      const settings = {
        ...DEFAULT_SETTINGS,
        downloadLocation: `${this.library.root}/`,
        maxBitrate: format,
        queueConcurrency: 3,
        createArtistFolder: false,
        createAlbumFolder: true,
        createSingleFolder: false,
        overwriteFile: OverwriteOption.DONT_OVERWRITE,
        executeCommand: "",
        tags: { ...(DEFAULT_SETTINGS.tags as Record<string, unknown>), syncedLyrics: true },
      };

      for (const [index, item] of items.entries()) {
        const completedBefore = job.completedTracks;
        const failedBefore = job.failedTracks;
        const itemListener = {
          send: (event: string, data?: DeemixListenerData) => {
            listener.send(event, data);
            if (event === "updateQueue" && typeof data?.progress === "number") {
              job.progress = Math.min(99, Math.floor(((index + data.progress / 100) / items.length) * 100));
            }
          },
        };
        const engine = new DeemixEngine(deezer, item, settings, itemListener);
        await engine.start();
        job.completedTracks = completedBefore + Math.max(job.completedTracks - completedBefore, item.downloaded);
        job.failedTracks = failedBefore + Math.max(job.failedTracks - failedBefore, item.failed);
        job.progress = Math.min(99, Math.floor(((index + 1) / items.length) * 100));
      }

      let scanError: string | undefined;
      try {
        await this.library.scan();
      } catch (error) {
        scanError = `Arquivos baixados, mas a varredura falhou: ${error instanceof Error ? error.message : String(error)}`;
      }
      job.progress = 100;
      job.status = job.failedTracks > 0 || scanError ? "completed_with_errors" : "completed";
      const errors = [
        job.failedTracks > 0 ? `${job.failedTracks} faixa(s) não puderam ser baixadas.` : undefined,
        scanError,
      ].filter(Boolean);
      if (errors.length) job.error = errors.join(" ");
    } catch (error) {
      job.status = "failed";
      job.error = error instanceof Error ? error.message : String(error);
    } finally {
      job.finishedAt = Date.now();
      this.trimHistory();
    }
  }

  private trimHistory() {
    const finished = this.list().filter((job) => job.status !== "queued" && job.status !== "downloading");
    for (const job of finished.slice(100)) this.jobs.delete(job.id);
  }
}
