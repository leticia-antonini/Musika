import { Deezer, TrackFormats } from "@karlincoder/deezer-sdk";

import type { Library } from "./library/library.ts";

type DeemixJobStatus = "queued" | "downloading" | "completed" | "completed_with_errors" | "failed";

export const DOWNLOAD_KINDS = ["track", "album", "artist"] as const;
export type DownloadKind = (typeof DOWNLOAD_KINDS)[number];

/** Um item da busca no Deezer que pode ser baixado. */
export interface DownloadSearchResult {
  type: DownloadKind;
  id: string;
  title: string;
  subtitle: string;
  coverUrl?: string;
}

/** O que baixar: um item escolhido na busca. */
export interface DownloadTarget {
  type: DownloadKind;
  id: string;
  title: string;
}

/** Busca na API pública do Deezer (`search/<endpoint>`); devolve o JSON cru. Injetável nos testes. */
export type DeezerSearchApi = (endpoint: DownloadKind, query: string) => Promise<unknown>;

export interface DownloadJob {
  id: string;
  type: DownloadKind;
  deezerId: string;
  title: string;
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
  email: string | undefined;
  password: string | undefined;
  recaptchaToken: string | undefined;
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

const SEARCH_LIMIT = 15;

const defaultSearchApi: DeezerSearchApi = (endpoint, query) => {
  const { api } = new Deezer();
  const options = { limit: SEARCH_LIMIT };
  if (endpoint === "track") return api.search_track(query, options);
  if (endpoint === "album") return api.search_album(query, options);
  return api.search_artist(query, options);
};

type Json = Record<string, unknown>;
const obj = (value: unknown): Json | undefined =>
  typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Json) : undefined;
const str = (value: unknown) => (typeof value === "string" && value ? value : undefined);
const num = (value: unknown) => (typeof value === "number" && Number.isFinite(value) ? value : undefined);
const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

/** Converte a resposta `{ data: [...] }` de `search/<endpoint>` em resultados. Ignora itens incompletos. */
function parseSearch(endpoint: DownloadKind, body: unknown): DownloadSearchResult[] {
  const response = obj(body);
  const apiError = obj(response?.error);
  if (apiError) throw new Error(str(apiError.message) ?? "Erro na busca do Deezer.");
  const data = Array.isArray(response?.data) ? response.data : [];
  const results: DownloadSearchResult[] = [];
  for (const raw of data) {
    const item = obj(raw);
    const id = num(item?.id);
    if (!item || id === undefined || !Number.isInteger(id) || id <= 0) continue;
    if (endpoint === "track") {
      const title = str(item.title);
      if (!title) continue;
      const artist = str(obj(item.artist)?.name);
      const album = obj(item.album);
      const subtitle = [artist, str(album?.title)].filter(Boolean).join(" — ");
      results.push({ type: "track", id: String(id), title, subtitle, coverUrl: str(album?.cover_medium) });
    } else if (endpoint === "album") {
      const title = str(item.title);
      if (!title) continue;
      const artist = str(obj(item.artist)?.name);
      const tracks = num(item.nb_tracks);
      const subtitle = [artist, tracks === undefined ? undefined : plural(tracks, "faixa", "faixas")]
        .filter(Boolean)
        .join(" · ");
      results.push({ type: "album", id: String(id), title, subtitle, coverUrl: str(item.cover_medium) });
    } else {
      const name = str(item.name);
      if (!name) continue;
      const albums = num(item.nb_album);
      const subtitle = albums === undefined ? "Artista" : `Artista · ${plural(albums, "álbum", "álbuns")}`;
      results.push({ type: "artist", id: String(id), title: name, subtitle, coverUrl: str(item.picture_medium) });
    }
  }
  return results;
}

/** Integra a biblioteca deemix no processo Bun e indexa as faixas após cada job. */
export class Downloader {
  private readonly jobs = new Map<string, DownloadJob>();
  private active = 0;
  private sequence = 0;

  constructor(
    private readonly library: Library,
    private readonly config: DownloaderConfig,
    private readonly searchApi: DeezerSearchApi = defaultSearchApi,
  ) {}

  get enabled() {
    return Boolean(this.config.arl?.trim() || (this.config.email?.trim() && this.config.password));
  }

  /** Busca faixas, álbuns ou artistas no Deezer; sem `type`, os três (nessa ordem). */
  async search(query: string, type?: DownloadKind): Promise<DownloadSearchResult[]> {
    const q = query.trim();
    if (!q) throw new Error("Digite o nome de uma música, álbum ou artista.");
    const kinds = type ? [type] : DOWNLOAD_KINDS;
    const lists = await Promise.all(kinds.map(async (kind) => parseSearch(kind, await this.searchApi(kind, q))));
    return lists.flat();
  }

  enqueue(target: DownloadTarget, bitrate = this.config.bitrate): DownloadJob {
    if (!this.enabled) {
      throw new Error("Configure email e senha do Deezer ou um ARL no servidor para habilitar downloads.");
    }
    if (!DOWNLOAD_KINDS.includes(target.type)) throw new Error("Tipo de item inválido.");
    if (!/^\d{1,20}$/.test(target.id)) throw new Error("Item do Deezer inválido.");
    if (!(bitrate in FORMATS)) throw new Error("Qualidade inválida.");

    const job: DownloadJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      type: target.type,
      deezerId: target.id,
      title: target.title.trim().slice(0, 300) || `${target.type} ${target.id}`,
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

  private async authenticate(deezer: Deezer) {
    const email = this.config.email?.trim();
    const password = this.config.password;
    const arl = this.config.arl?.trim();
    const emailConfigured = Boolean(email && password);
    if (email && password) {
      try {
        if (await deezer.login(email, password, this.config.recaptchaToken?.trim() ?? "")) return;
      } catch {
        // Tenta o ARL como fallback, se foi configurado.
      }
    }

    if (arl && (await deezer.loginViaArl(arl))) return;
    if (emailConfigured) {
      throw new Error(
        "O login do Deezer por email falhou. Verifique as credenciais; se a Deezer exigir reCAPTCHA, configure um token válido em MUSIKA_DEEMIX_RECAPTCHA_TOKEN ou use MUSIKA_DEEMIX_ARL.",
      );
    }
    if (arl) throw new Error("Não foi possível autenticar no Deezer com o ARL configurado.");
    throw new Error("Configure email e senha do Deezer ou um ARL no ambiente do servidor.");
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
      const {
        DEFAULT_SETTINGS,
        Downloader: DeemixEngine,
        OverwriteOption,
        generateDownloadObject,
      } = (await import("@karlincoder/deemix")) as unknown as DeemixRuntime;

      const format = FORMATS[job.bitrate];
      if (format === undefined) throw new Error("Qualidade inválida.");

      const deezer = new Deezer();
      await this.authenticate(deezer);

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

      // O servidor monta a URL a partir do tipo e do id validados; o deemix só aceita links.
      const url = `https://www.deezer.com/${job.type}/${job.deezerId}`;
      const downloadObjects = await generateDownloadObject(deezer, url, format, {}, listener);
      const items = Array.isArray(downloadObjects) ? downloadObjects : [downloadObjects];
      if (items.length === 0) throw new Error("Nada para baixar neste item.");
      if (items.length === 1 && items[0]?.title) job.title = items[0].title;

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
