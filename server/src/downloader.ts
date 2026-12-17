import { rm } from "node:fs/promises";
import { extname } from "node:path";
import { Deezer, TrackFormats } from "@karlincoder/deezer-sdk";
import { mergeCaseFolders } from "./library/casefold.ts";
import { albumTitlesByArtist, trackTitlesByArtist } from "./library/catalog.ts";
import type { Library } from "./library/library.ts";
import type { LyricsFetcher } from "./library/lrclib.ts";
import { normalizeRel, toAbsolute, toRel } from "./library/paths.ts";
import type { Transcoder } from "./library/transcode.ts";

type DeemixJobStatus = "queued" | "downloading" | "transcoding" | "completed" | "completed_with_errors" | "failed";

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

/** Chamadas à API pública do Deezer (sem login); devolvem o JSON cru. Injetáveis nos testes. */
export interface DeezerApi {
  search: DeezerSearchApi;
  artist: (id: string) => Promise<unknown>;
  artistTop: (id: string) => Promise<unknown>;
  artistAlbums: (id: string) => Promise<unknown>;
  /** Qualquer rota pública (`artist/1/related`, `track/2/radio`...), para o Descobrir e os lançamentos. */
  call: (path: string) => Promise<unknown>;
}

/** Opções de um download pedido pelo próprio servidor (Descobrir). */
export interface EnqueueOptions {
  /** Subpasta da biblioteca onde o deemix monta Artista/Álbum (ex.: "Descobertas"). */
  dir?: string;
  /** Chamado no fim, com os caminhos relativos das faixas que ficaram (já convertidas). */
  onDone?: (job: DownloadJob, paths: string[]) => void | Promise<void>;
}

export const RECORD_TYPES = ["album", "ep", "single", "compile"] as const;
export type RecordType = (typeof RECORD_TYPES)[number];

/** Um lançamento (álbum, EP, single ou coletânea) na página de um artista do Deezer. */
export interface DeezerRelease {
  id: string;
  title: string;
  coverUrl?: string;
  recordType: RecordType;
  year?: number;
  tracks?: number;
  inLibrary: boolean;
}

export interface DeezerTopTrack extends DownloadSearchResult {
  inLibrary: boolean;
}

export interface DeezerArtistPage {
  artist: { id: string; name: string; pictureUrl?: string; albums?: number; fans?: number };
  top: DeezerTopTrack[];
  releases: DeezerRelease[];
}

/** Uma sessão logada no Deezer que baixa uma faixa (pelo id) para `dir` e devolve o caminho absoluto. */
export interface DeezerSession {
  download: (deezerId: string, dir: string) => Promise<string>;
}

/** O Deezer não conhece o item pedido. */
export class DeezerNotFoundError extends Error {}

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

/** Todo download é em MP3 320 e vira Opus 128 com o ffmpeg depois (em Opus 128 o FLAC não faz diferença). */
const DOWNLOAD_FORMAT = TrackFormats.MP3_320;
const JOB_BITRATE = "opus";

const SEARCH_LIMIT = 15;

/** Motivos de falha do deemix (`errid`), em português. */
const DEEMIX_ERRORS: Record<string, string> = {
  notOnDeezer: "a faixa não está no Deezer",
  notEncoded: "a faixa ainda não foi codificada pelo Deezer",
  notEncodedNoAlternative: "a faixa ainda não foi codificada pelo Deezer",
  wrongBitrate: "a faixa não existe nessa qualidade",
  wrongBitrateNoAlternative: "a faixa não existe nessa qualidade",
  wrongLicense: "a conta do Deezer não tem acesso a essa qualidade",
  notAvailable: "a faixa não está disponível nos servidores do Deezer",
  notAvailableNoAlternative: "a faixa não está disponível nos servidores do Deezer",
  noSpaceLeft: "sem espaço no disco do servidor",
  albumDoesntExists: "o álbum da faixa não existe mais no Deezer",
  notLoggedIn: "o login no Deezer não vale para baixar (confira o ARL ou a conta)",
  wrongGeolocation: "a faixa não está disponível no país da conta",
  wrongGeolocationNoAlternative: "a faixa não está disponível no país da conta",
};

/** ": motivo (3); outro (1)", do mais comum ao menos; vazio sem motivos conhecidos. */
export function reasonsText(reasons: Map<string, number>): string {
  if (reasons.size === 0) return "";
  const list = [...reasons].sort((a, b) => b[1] - a[1]).map(([reason, count]) => `${reason} (${count})`);
  return `: ${list.join("; ")}`;
}

/** Descreve uma falha de faixa do evento `updateQueue` do deemix. */
export function deemixFailure(data: Record<string, unknown>): string {
  const errid = typeof data.errid === "string" ? data.errid : undefined;
  if (errid && DEEMIX_ERRORS[errid]) return DEEMIX_ERRORS[errid];
  return typeof data.error === "string" && data.error ? data.error : "erro desconhecido";
}

/** A SDK lança `DataException` quando o item não existe (erro 800 da API). */
async function deezerCall(call: () => Promise<unknown>) {
  try {
    return await call();
  } catch (error) {
    if (error instanceof Error && /DataException/.test(`${error.name} ${error.message}`)) {
      throw new DeezerNotFoundError("Não encontrado no Deezer.");
    }
    throw error;
  }
}

/** `GET /track/isrc:<código>` na API pública; lança DeezerNotFoundError se não existir. */
export const deezerTrackByIsrc = (isrc: string) => deezerCall(() => new Deezer().api.call(`track/isrc:${isrc}`));

export const defaultDeezerApi: DeezerApi = {
  search: (endpoint, query) => {
    const { api } = new Deezer();
    const options = { limit: SEARCH_LIMIT };
    if (endpoint === "track") return api.search_track(query, options);
    if (endpoint === "album") return api.search_album(query, options);
    return api.search_artist(query, options);
  },
  artist: (id) => deezerCall(() => new Deezer().api.get_artist(id)),
  artistTop: (id) => deezerCall(() => new Deezer().api.get_artist_top(id, { limit: 10 })),
  artistAlbums: (id) => deezerCall(() => new Deezer().api.get_artist_albums(id, { limit: 500 })),
  call: (path) => deezerCall(() => new Deezer().api.call(path)),
};

type Json = Record<string, unknown>;
const obj = (value: unknown): Json | undefined =>
  typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Json) : undefined;
const str = (value: unknown) => (typeof value === "string" && value ? value : undefined);
const num = (value: unknown) => (typeof value === "number" && Number.isFinite(value) ? value : undefined);
const plural = (n: number, one: string, many: string) => `${n} ${n === 1 ? one : many}`;

/** Erro devolvido no corpo (`{ error: { code, message } }`); 800 é "item não existe". */
function throwApiError(body: unknown) {
  const apiError = obj(obj(body)?.error);
  if (!apiError) return;
  if (apiError.code === 800) throw new DeezerNotFoundError("Não encontrado no Deezer.");
  throw new Error(str(apiError.message) ?? "Erro na API do Deezer.");
}

/**
 * Chave para comparar títulos do Deezer com a biblioteca: minúsculas, sem acentos, sem sufixos entre
 * parênteses/colchetes ("(Deluxe Edition)", "[Remastered]") e sem pontuação.
 */
export function titleKey(title: string): string {
  const key = title
    .normalize("NFD")
    .replace(/\p{M}/gu, "")
    .toLowerCase()
    .replace(/\s*[([][^)\]]*[)\]]/g, "")
    .replace(/\s+-\s+(remaster(ed)?|deluxe|live|single|ep)\b.*$/, "")
    .replace(/[^\p{L}\p{N}]+/gu, " ")
    .trim();
  // Um título que é todo entre parênteses ("(Intro)") não pode virar chave vazia.
  return key || title.toLowerCase().trim();
}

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
  private readonly options = new Map<string, EnqueueOptions>();
  private active = 0;
  private sequence = 0;

  private readonly deezerApi: DeezerApi;

  constructor(
    private readonly library: Library,
    private readonly config: DownloaderConfig,
    private readonly transcoder: Transcoder,
    deezerApi: Partial<DeezerApi> = {},
    private readonly lyrics?: LyricsFetcher,
  ) {
    this.deezerApi = { ...defaultDeezerApi, ...deezerApi };
  }

  get enabled() {
    return Boolean(this.config.arl?.trim() || (this.config.email?.trim() && this.config.password));
  }

  /**
   * Login no Deezer para baixar faixas avulsas em MP3 320 (sem cair para 128) numa pasta temporária.
   * Usado por "Baixar de novo em 320" (upgrade.ts).
   */
  async openSession(): Promise<DeezerSession> {
    if (!this.enabled) {
      throw new Error("Configure email e senha do Deezer ou um ARL no servidor para habilitar downloads.");
    }
    const {
      DEFAULT_SETTINGS,
      Downloader: DeemixEngine,
      OverwriteOption,
      generateDownloadObject,
    } = (await import("@karlincoder/deemix")) as unknown as DeemixRuntime;
    const deezer = new Deezer();
    await this.authenticate(deezer);
    if (!deezer.currentUser?.can_stream_hq) {
      throw new Error("A conta do Deezer configurada não tem acesso a MP3 320 (só contas pagas têm).");
    }
    return {
      download: async (deezerId, dir) => {
        if (!/^\d{1,20}$/.test(deezerId)) throw new Error("Item do Deezer inválido.");
        let file: string | undefined;
        let failure: string | undefined;
        const listener = {
          send: (event: string, data?: DeemixListenerData) => {
            if (event !== "updateQueue" || !data) return;
            if (data.downloaded === true && typeof data.downloadPath === "string") file = data.downloadPath;
            if (data.failed === true) failure = deemixFailure(data);
          },
        };
        const url = `https://www.deezer.com/track/${deezerId}`;
        const objects = await generateDownloadObject(deezer, url, TrackFormats.MP3_320, {}, listener);
        const item = Array.isArray(objects) ? objects[0] : objects;
        if (!item) throw new Error("Nada para baixar neste item.");
        const settings = {
          ...DEFAULT_SETTINGS,
          downloadLocation: `${dir}/`,
          maxBitrate: TrackFormats.MP3_320,
          queueConcurrency: 1,
          createArtistFolder: false,
          createAlbumFolder: false,
          createSingleFolder: false,
          createPlaylistFolder: false,
          createCDFolder: false,
          tracknameTemplate: "%track_id%",
          albumTracknameTemplate: "%track_id%",
          saveArtwork: false,
          saveArtworkArtist: false,
          fallbackBitrate: false,
          fallbackSearch: false,
          overwriteFile: OverwriteOption.DONT_OVERWRITE,
          executeCommand: "",
        };
        await new DeemixEngine(deezer, item, settings, listener).start();
        if (!file) throw new Error(failure ?? "O Deezer não entregou a faixa.");
        return file;
      },
    };
  }

  /** Busca faixas, álbuns ou artistas no Deezer; sem `type`, os três (nessa ordem). */
  async search(query: string, type?: DownloadKind): Promise<DownloadSearchResult[]> {
    const q = query.trim();
    if (!q) throw new Error("Digite o nome de uma música, álbum ou artista.");
    const kinds = type ? [type] : DOWNLOAD_KINDS;
    const lists = await Promise.all(kinds.map(async (kind) => parseSearch(kind, await this.deezerApi.search(kind, q))));
    return lists.flat();
  }

  /** A API pública do Deezer (com os fakes dos testes). */
  get deezer(): DeezerApi {
    return this.deezerApi;
  }

  enqueue(target: DownloadTarget, options: EnqueueOptions = {}): DownloadJob {
    if (!this.enabled) {
      throw new Error("Configure email e senha do Deezer ou um ARL no servidor para habilitar downloads.");
    }
    if (!DOWNLOAD_KINDS.includes(target.type)) throw new Error("Tipo de item inválido.");
    if (!/^\d{1,20}$/.test(target.id)) throw new Error("Item do Deezer inválido.");
    if (!this.transcoder.available) {
      throw new Error("O ffmpeg não está disponível no servidor, então não dá para converter para Opus.");
    }

    const job: DownloadJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      type: target.type,
      deezerId: target.id,
      title: target.title.trim().slice(0, 300) || `${target.type} ${target.id}`,
      bitrate: JOB_BITRATE,
      status: "queued",
      createdAt: Date.now(),
      progress: 0,
      completedTracks: 0,
      failedTracks: 0,
    };
    this.jobs.set(job.id, job);
    if (options.dir || options.onDone) this.options.set(job.id, options);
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
    const options = this.options.get(job.id) ?? {};
    this.options.delete(job.id);
    const finalPaths: string[] = [];
    job.status = "downloading";
    job.startedAt = Date.now();
    try {
      const {
        DEFAULT_SETTINGS,
        Downloader: DeemixEngine,
        OverwriteOption,
        generateDownloadObject,
      } = (await import("@karlincoder/deemix")) as unknown as DeemixRuntime;

      const format = DOWNLOAD_FORMAT;

      const deezer = new Deezer();
      await this.authenticate(deezer);
      // Caminhos absolutos que o deemix informa a cada faixa gravada (para converter depois).
      const downloadedFiles: string[] = [];
      // Motivo -> quantas faixas falharam por ele, para a mensagem final do job.
      const failureReasons = new Map<string, number>();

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
          if (data.downloaded === true) {
            job.completedTracks++;
            if (typeof data.downloadPath === "string") downloadedFiles.push(data.downloadPath);
          }
          if (data.failed === true) {
            job.failedTracks++;
            const reason = deemixFailure(data);
            failureReasons.set(reason, (failureReasons.get(reason) ?? 0) + 1);
          }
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
        downloadLocation: options.dir
          ? `${toAbsolute(this.library.root, normalizeRel(options.dir))}/`
          : `${this.library.root}/`,
        maxBitrate: format,
        queueConcurrency: 3,
        // Artista/Álbum/NN - Título.ext, o mesmo formato do "Organizar pastas" (organize.ts). Músicas
        // avulsas também vão para a pasta do álbum, e discos múltiplos não ganham subpasta "CD 1".
        createArtistFolder: true,
        artistNameTemplate: "%artist%",
        createAlbumFolder: true,
        albumNameTemplate: "%album%",
        createSingleFolder: true,
        createCDFolder: false,
        albumTracknameTemplate: "%tracknumber% - %title%",
        padTracks: true,
        paddingSize: 2,
        // Sem cair para uma qualidade menor: uma faixa sem 320 (ou uma conta sem acesso) falha com o
        // motivo, em vez de virar um MP3 128 (ou um Opus feito a partir dele).
        fallbackBitrate: false,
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

      const transcodeErrors = await this.transcodeAll(job, downloadedFiles);
      for (const abs of new Set(downloadedFiles)) {
        const opus = `${abs.slice(0, abs.length - extname(abs).length)}.opus`;
        const kept = (await Bun.file(opus).exists()) ? opus : abs;
        if (await Bun.file(kept).exists()) finalPaths.push(toRel(this.library.root, kept));
      }

      let scanError: string | undefined;
      try {
        await this.library.scan();
      } catch (error) {
        scanError = `Arquivos baixados, mas a varredura falhou: ${error instanceof Error ? error.message : String(error)}`;
      }
      this.queueLyrics(job, downloadedFiles);
      // O Deezer nem sempre repete as maiúsculas ("Of"/"of"): o que caiu numa pasta nova vai para a que já existia.
      // Numa subpasta (Descobrir) não há o que juntar: as pastas de artista ficam lá dentro.
      const roots = new Set(
        options.dir
          ? []
          : downloadedFiles.map((abs) => toRel(this.library.root, abs).split("/")[0]?.toLowerCase() ?? ""),
      );
      const merge = await this.library
        .withScanLock(() => mergeCaseFolders(this.library, roots))
        .catch((error) => ({ errors: [error instanceof Error ? error.message : String(error)] }));
      if (merge.errors.length) scanError = `Baixado, mas não deu para juntar as pastas: ${merge.errors[0]}`;
      job.progress = 100;
      job.status = job.failedTracks > 0 || scanError || transcodeErrors.length ? "completed_with_errors" : "completed";
      const errors = [
        job.failedTracks > 0
          ? `${job.failedTracks} faixa(s) não puderam ser baixadas${reasonsText(failureReasons)}.`
          : undefined,
        transcodeErrors.length
          ? `${transcodeErrors.length} faixa(s) não foram convertidas para Opus: ${transcodeErrors.slice(0, 3).join(" · ")}`
          : undefined,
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
    if (options.onDone) {
      try {
        await options.onDone(job, finalPaths);
      } catch (error) {
        console.error(`Depois do download ${job.title}:`, error);
      }
    }
  }

  /**
   * Busca no LRCLIB a letra das faixas baixadas que vieram sem .lrc do Deezer. Roda na fila de letras,
   * depois do download, sem segurar o job.
   */
  private queueLyrics(job: DownloadJob, files: string[]) {
    if (!this.lyrics?.available || files.length === 0) return;
    const paths = new Set<string>();
    for (const abs of files) {
      const rel = toRel(this.library.root, abs);
      paths.add(rel);
      // Depois da conversão, a faixa está no .opus com o mesmo nome.
      paths.add(`${rel.slice(0, rel.length - extname(rel).length)}.opus`);
    }
    const list = [...paths];
    const ids = this.library.db
      .query<{ id: number }, string[]>(`SELECT id FROM tracks WHERE path IN (${list.map(() => "?").join(",")})`)
      .all(...list)
      .map((r) => r.id);
    if (ids.length) this.lyrics.fetchTracks(job.title, ids);
  }

  /** Converte para Opus o que o job baixou; devolve as mensagens das faixas que falharam. */
  private async transcodeAll(job: DownloadJob, files: string[]): Promise<string[]> {
    job.status = "transcoding";
    const errors: string[] = [];
    const unique = [...new Set(files)];
    for (const [index, abs] of unique.entries()) {
      const rel = toRel(this.library.root, abs);
      job.currentTrack = rel.split("/").at(-1);
      try {
        // Numa nova tentativa, faixas já convertidas são baixadas de novo: fica o .opus que já existia.
        const existing = `${abs.slice(0, abs.length - extname(abs).length)}.opus`;
        if (extname(abs).toLowerCase() !== ".opus" && (await Bun.file(existing).exists())) {
          await rm(abs, { force: true });
          continue;
        }
        await this.transcoder.toOpus(rel);
      } catch (error) {
        errors.push(`${job.currentTrack}: ${error instanceof Error ? error.message : String(error)}`);
      }
      job.progress = Math.min(99, 90 + Math.floor(((index + 1) / unique.length) * 9));
    }
    job.currentTrack = undefined;
    return errors;
  }

  /**
   * Página de um artista: top músicas e lançamentos (álbuns, EPs, singles e coletâneas, do mais novo ao
   * mais antigo), marcando o que já existe na biblioteca pelo título normalizado.
   */
  async artistPage(id: string): Promise<DeezerArtistPage> {
    if (!/^\d{1,20}$/.test(id)) throw new DeezerNotFoundError("Artista inválido.");
    const [artistBody, topBody, albumsBody] = await Promise.all([
      this.deezerApi.artist(id),
      this.deezerApi.artistTop(id),
      this.deezerApi.artistAlbums(id),
    ]);
    throwApiError(artistBody);
    const raw = obj(artistBody);
    const name = str(raw?.name);
    if (!raw || !name) throw new DeezerNotFoundError("Artista não encontrado no Deezer.");

    const ownedAlbums = new Set(albumTitlesByArtist(this.library.db, name).map(titleKey));
    const ownedTracks = new Set(trackTitlesByArtist(this.library.db, name).map(titleKey));

    throwApiError(topBody);
    const top = parseSearch("track", topBody).map((track) => ({
      ...track,
      inLibrary: ownedTracks.has(titleKey(track.title)),
    }));

    throwApiError(albumsBody);
    const releases: (DeezerRelease & { date: string })[] = [];
    const seen = new Set<string>();
    const albumData = obj(albumsBody)?.data;
    for (const value of Array.isArray(albumData) ? albumData : []) {
      const item = obj(value);
      const releaseId = num(item?.id);
      const title = str(item?.title);
      if (!item || !title || releaseId === undefined || !Number.isInteger(releaseId) || releaseId <= 0) continue;
      if (seen.has(String(releaseId))) continue;
      seen.add(String(releaseId));
      const type = str(item.record_type);
      const recordType = RECORD_TYPES.find((t) => t === type) ?? "album";
      const date = str(item.release_date) ?? "";
      const year = Number.parseInt(date.slice(0, 4), 10);
      releases.push({
        id: String(releaseId),
        title,
        coverUrl: str(item.cover_medium),
        recordType,
        year: Number.isFinite(year) ? year : undefined,
        tracks: num(item.nb_tracks),
        inLibrary: ownedAlbums.has(titleKey(title)),
        date,
      });
    }
    releases.sort((a, b) => b.date.localeCompare(a.date));

    return {
      artist: {
        id,
        name,
        pictureUrl: str(raw.picture_xl) ?? str(raw.picture_big) ?? str(raw.picture_medium),
        albums: num(raw.nb_album),
        fans: num(raw.nb_fan),
      },
      top,
      releases: releases.map(({ date: _date, ...release }) => release),
    };
  }

  private trimHistory() {
    const finished = this.list().filter(
      (job) => job.status !== "queued" && job.status !== "downloading" && job.status !== "transcoding",
    );
    for (const job of finished.slice(100)) this.jobs.delete(job.id);
  }
}
