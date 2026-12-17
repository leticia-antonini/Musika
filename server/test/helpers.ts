import { mkdirSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { updateBuffer } from "music-metadata/node";
import { createApp } from "../src/app.ts";
import { LoginLimiter } from "../src/auth/ratelimit.ts";
import { createUser, type Role } from "../src/auth/users.ts";
import { loadConfig } from "../src/config.ts";
import { openDatabase } from "../src/db/index.ts";
import { type DeezerApi, type DeezerSearchApi, Downloader } from "../src/downloader.ts";
import { JobEvents } from "../src/events.ts";
import type { Deps } from "../src/http.ts";
import { type AnalyzeApi, AudioAnalyzer, type AudioFeatures } from "../src/library/analyze.ts";
import { CoverFetcher, type CoverSources } from "../src/library/covers.ts";
import { Library } from "../src/library/library.ts";
import { type LrclibApi, LyricsFetcher } from "../src/library/lrclib.ts";
import { Organizer } from "../src/library/organize.ts";
import { AlbumRegrouper } from "../src/library/regroup.ts";
import { LibraryStats } from "../src/library/stats.ts";
import { Transcoder } from "../src/library/transcode.ts";
import { LyricsTranslator, type TranslateApi } from "../src/library/translate.ts";
import { Upgrader, type UpgradeSources } from "../src/library/upgrade.ts";
import { type LastfmApi, LastfmImporter } from "../src/listening/lastfm.ts";
import { Discover } from "../src/smart/discover.ts";
import { FeatureIndex } from "../src/smart/features.ts";
import { Releases } from "../src/smart/releases.ts";
import { type WsData, websocketHandlers } from "../src/ws.ts";

/** Resultado falso do analisador de áudio. */
export function fakeFeatures(seed: number, overrides: Partial<AudioFeatures> = {}): AudioFeatures {
  return {
    version: 1,
    bpm: 100 + seed,
    key: "C major",
    loudness: -12,
    happy: 0.5,
    sad: 0.5,
    relaxed: 0.5,
    aggressive: 0.1,
    party: 0.3,
    acoustic: 0.3,
    electronic: 0.3,
    danceability: 0.5,
    instrumental: 0.1,
    genres: [{ name: "Pop---Ballad", score: 0.4 }],
    embedding: Float32Array.from({ length: 8 }, (_, i) => Math.sin(seed + i)),
    ...overrides,
  };
}

/** WAV PCM 16-bit mono de silêncio. */
export function makeWav(seconds = 1, sampleRate = 8000): Uint8Array {
  const dataLen = seconds * sampleRate * 2;
  const buf = new ArrayBuffer(44 + dataLen);
  const v = new DataView(buf);
  const str = (off: number, s: string) => {
    for (let i = 0; i < s.length; i++) v.setUint8(off + i, s.charCodeAt(i));
  };
  str(0, "RIFF");
  v.setUint32(4, 36 + dataLen, true);
  str(8, "WAVE");
  str(12, "fmt ");
  v.setUint32(16, 16, true);
  v.setUint16(20, 1, true);
  v.setUint16(22, 1, true);
  v.setUint32(24, sampleRate, true);
  v.setUint32(28, sampleRate * 2, true);
  v.setUint16(32, 2, true);
  v.setUint16(34, 16, true);
  str(36, "data");
  v.setUint32(40, dataLen, true);
  return new Uint8Array(buf);
}

export async function makeTaggedWav(tags: {
  title?: string;
  artist?: string;
  album?: string;
  albumArtist?: string;
  track?: number;
}) {
  return updateBuffer(makeWav(), {
    title: tags.title,
    artist: tags.artist,
    albumArtist: tags.albumArtist,
    album: tags.album,
    track: tags.track ? { no: tags.track } : undefined,
  });
}

export async function setup(
  options: {
    searchApi?: DeezerSearchApi;
    deezerApi?: Partial<DeezerApi>;
    deemixArl?: string;
    ffmpegPath?: string;
    /** LRCLIB falso; sem ele, a busca de letras falha como se estivesse sem rede. */
    lrclibApi?: LrclibApi | null;
    /** Deezer falso para a busca de capas; sem ele, falha como se estivesse sem rede. */
    coverSources?: Partial<CoverSources>;
    /** Deezer falso para "Baixar de novo em 320". */
    upgradeSources?: Partial<UpgradeSources>;
    /** Tradutor falso; sem ele, a tradução de letras fica desligada. */
    translateApi?: TranslateApi | TranslateApi[];
    /** Last.fm falso; sem ele, a importação fica desligada. */
    lastfmApi?: LastfmApi;
    /** Analisador de áudio falso; sem ele, a análise fica desligada. */
    analyzeApi?: AnalyzeApi | AnalyzeApi[];
  } = {},
) {
  const root = mkdtempSync(join(tmpdir(), "musika-test-"));
  const libraryDir = join(root, "music");
  const dataDir = join(root, "data");
  mkdirSync(libraryDir, { recursive: true });
  const config = loadConfig({ MUSIKA_LIBRARY_DIR: libraryDir, MUSIKA_DATA_DIR: dataDir });
  const db = openDatabase(":memory:");
  const library = new Library(db, libraryDir, dataDir);
  const transcoder = new Transcoder(library, {
    ffmpegPath: options.ffmpegPath ?? config.ffmpegPath,
  });
  const offline = () => Promise.reject(new Error("Sem rede nos testes."));
  const lyrics = new LyricsFetcher(db, library, options.lrclibApi === undefined ? offline : options.lrclibApi);
  const downloader = new Downloader(
    library,
    {
      arl: options.deemixArl ?? config.deemixArl,
      email: config.deemixEmail,
      password: config.deemixPassword,
      recaptchaToken: config.deemixRecaptchaToken,
      maxConcurrent: config.downloaderMaxConcurrent,
    },
    transcoder,
    {
      search: options.searchApi ?? offline,
      artist: offline,
      artistTop: offline,
      artistAlbums: offline,
      call: offline,
      ...options.deezerApi,
    },
    lyrics,
  );
  const translator = new LyricsTranslator(db, library, dataDir, options.translateApi ?? null);
  const organizer = new Organizer(db, library);
  const regrouper = new AlbumRegrouper(db, library);
  const upgrader = new Upgrader(db, library, transcoder, {
    trackByIsrc: offline,
    searchTracks: offline,
    openSession: offline,
    ...options.upgradeSources,
  });
  const covers = new CoverFetcher(db, library, { searchAlbums: offline, download: offline, ...options.coverSources });
  const deps: Omit<Deps, "events"> = {
    config,
    db,
    library,
    downloader,
    transcoder,
    lyrics,
    translator,
    organizer,
    regrouper,
    covers,
    upgrader,
    loginLimiter: new LoginLimiter(),
    stats: new LibraryStats(db, library, translator, upgrader),
    lastfm: new LastfmImporter(db, options.lastfmApi ?? null, { delayMs: 0, retryDelayMs: 1 }),
    analyzer: new AudioAnalyzer(db, library, options.analyzeApi ?? null),
    features: undefined as unknown as FeatureIndex,
    discover: new Discover(db, library, downloader, { count: 20 }),
    releases: new Releases(db, downloader),
  };
  deps.features = new FeatureIndex(db, deps.analyzer);
  // Intervalo curto para os testes de WebSocket não esperarem.
  const events = JobEvents.fromDeps(deps, 20);
  const app = createApp({ ...deps, events });

  /** Sobe o app numa porta de verdade (para WebSocket); devolve a URL base e como parar. */
  const serve = () => {
    const server = Bun.serve<WsData>({
      port: 0,
      fetch: (req, srv) => app.fetch(req, { server: srv }),
      websocket: websocketHandlers,
    });
    return { url: server.url.href.replace(/\/$/, ""), stop: () => server.stop(true) };
  };

  const writeFile = async (rel: string, data: Uint8Array) => {
    const abs = join(libraryDir, rel);
    mkdirSync(dirname(abs), { recursive: true });
    await Bun.write(abs, data);
  };

  const addUser = (username: string, role: Role = "user") => createUser(db, username, "senha-segura", role);

  const login = async (username: string) => {
    const res = await app.request("/api/v1/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username, password: "senha-segura" }),
    });
    const body = (await res.json()) as { token: string };
    return body.token;
  };

  const api = (token: string, path: string, init: RequestInit = {}) =>
    app.request(`/api/v1${path}`, {
      ...init,
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", ...init.headers },
    });

  return {
    app,
    db,
    library,
    libraryDir,
    dataDir,
    transcoder,
    lyrics,
    organizer,
    regrouper,
    covers,
    upgrader,
    translator,
    events,
    stats: deps.stats,
    lastfm: deps.lastfm,
    analyzer: deps.analyzer,
    features: deps.features,
    discover: deps.discover,
    releases: deps.releases,
    serve,
    writeFile,
    addUser,
    login,
    api,
    cleanup: () => rmSync(root, { recursive: true, force: true }),
  };
}

export type TestEnv = Awaited<ReturnType<typeof setup>>;
