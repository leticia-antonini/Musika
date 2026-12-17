import { join } from "node:path";
import { createApp } from "./app.ts";
import { LoginLimiter } from "./auth/ratelimit.ts";
import { purgeExpiredSessions } from "./auth/sessions.ts";
import { createUser, userCount } from "./auth/users.ts";
import { loadConfig } from "./config.ts";
import { openDatabase } from "./db/index.ts";
import { Downloader, deezerTrackByIsrc, defaultDeezerApi } from "./downloader.ts";
import { JobEvents } from "./events.ts";
import type { Deps } from "./http.ts";
import { AudioAnalyzer, analyzerHttp } from "./library/analyze.ts";
import { CoverFetcher, httpCoverDownload } from "./library/covers.ts";
import { Library } from "./library/library.ts";
import { LyricsFetcher, lrclibHttp } from "./library/lrclib.ts";
import { Organizer } from "./library/organize.ts";
import { AlbumRegrouper } from "./library/regroup.ts";
import { LibraryStats } from "./library/stats.ts";
import { Transcoder } from "./library/transcode.ts";
import { LyricsTranslator, ollamaTranslate } from "./library/translate.ts";
import { Upgrader } from "./library/upgrade.ts";
import { LastfmImporter, lastfmHttp } from "./listening/lastfm.ts";
import { Discover } from "./smart/discover.ts";
import { FeatureIndex } from "./smart/features.ts";
import { Releases } from "./smart/releases.ts";
import { dailySlot, Scheduler, weeklySlot } from "./smart/scheduler.ts";
import { type WsData, websocketHandlers } from "./ws.ts";

const config = loadConfig();
const db = openDatabase(join(config.dataDir, "musika.db"));
const library = new Library(db, config.libraryDir, config.dataDir);
const transcoder = new Transcoder(library, { ffmpegPath: config.ffmpegPath });
if (!transcoder.available) console.warn(`ffmpeg não encontrado (${config.ffmpegPath}): conversão para Opus desligada.`);
const lyrics = new LyricsFetcher(db, library, config.lrclibUrl ? lrclibHttp(config.lrclibUrl) : null);
const translator = new LyricsTranslator(
  db,
  library,
  config.dataDir,
  config.ollamaUrls.length ? config.ollamaUrls.map((url) => ollamaTranslate(url, config.ollamaModel)) : null,
);
const analyzer = new AudioAnalyzer(
  db,
  library,
  config.analyzerUrls.length ? config.analyzerUrls.map((url) => analyzerHttp(url)) : null,
);
const downloader = new Downloader(
  library,
  {
    arl: config.deemixArl,
    email: config.deemixEmail,
    password: config.deemixPassword,
    recaptchaToken: config.deemixRecaptchaToken,
    maxConcurrent: config.downloaderMaxConcurrent,
  },
  transcoder,
  {},
  lyrics,
);

if (userCount(db) === 0) {
  if (!config.adminPassword) {
    console.error("Nenhuma conta existe ainda. Defina MUSIKA_ADMIN_PASSWORD para criar o administrador inicial.");
    process.exit(1);
  }
  await createUser(db, config.adminUsername, config.adminPassword, "admin");
  console.log(`Conta de administrador "${config.adminUsername}" criada.`);
}

const upgrader = new Upgrader(db, library, transcoder, {
  trackByIsrc: deezerTrackByIsrc,
  searchTracks: (query) => defaultDeezerApi.search("track", query),
  openSession: () => downloader.openSession(),
});

const deps: Omit<Deps, "events"> = {
  config,
  db,
  library,
  downloader,
  transcoder,
  lyrics,
  translator,
  organizer: new Organizer(db, library),
  regrouper: new AlbumRegrouper(db, library),
  upgrader,
  covers: new CoverFetcher(db, library, {
    searchAlbums: (query) => defaultDeezerApi.search("album", query),
    download: httpCoverDownload,
  }),
  loginLimiter: new LoginLimiter(),
  stats: new LibraryStats(db, library, translator, upgrader),
  lastfm: new LastfmImporter(db, config.lastfmApiKey ? lastfmHttp(config.lastfmApiKey) : null),
  analyzer,
  features: new FeatureIndex(db, analyzer),
  discover: new Discover(db, library, downloader, { count: config.discoverCount, delayMs: 150 }),
  releases: new Releases(db, downloader, { delayMs: 150 }),
};
const app = createApp({ ...deps, events: JobEvents.fromDeps(deps) });

const server = Bun.serve<WsData>({
  port: config.port,
  fetch: (req, srv) => app.fetch(req, { ip: srv.requestIP(req)?.address, server: srv }),
  websocket: websocketHandlers,
  maxRequestBodySize: config.maxUploadBytes,
  // Streams longos de áudio não devem ser cortados pelo timeout ocioso padrão.
  idleTimeout: 0,
});
console.log(`Musika ouvindo em ${server.url} (biblioteca: ${config.libraryDir})`);

const runScan = () =>
  library.scan().then(
    (r) => console.log(`Varredura: +${r.added} ~${r.updated} -${r.removed} (${r.errors.length} erros)`),
    (e) => console.error("Falha na varredura:", e),
  );

runScan();
if (config.scanIntervalMinutes > 0) setInterval(runScan, config.scanIntervalMinutes * 60_000);
setInterval(() => purgeExpiredSessions(db), 6 * 3600_000);
// Tradução automática das letras das músicas já tocadas: as que faltam (ou que ficaram para trás com
// os computadores de tradução desligados) entram na fila no boot e a cada hora.
translator.queuePlayed();
setInterval(() => translator.queuePlayed(), 3600_000);

// Descobrir: uma leva nova toda segunda às 5h para cada admin que ouve música; as que passaram de
// 30 dias sem "Gostei" saem todo dia às 4h.
const scheduler = new Scheduler(db, [
  {
    key: "discover",
    lastSlot: weeklySlot(5),
    run: () => {
      if (!downloader.enabled) return;
      const admins = db
        .query<{ id: number }, []>(
          "SELECT id FROM users u WHERE role = 'admin' AND EXISTS (SELECT 1 FROM plays p WHERE p.user_id = u.id)",
        )
        .all();
      for (const { id } of admins) deps.discover.start(id);
    },
  },
  { key: "discover-expire", lastSlot: dailySlot(4), run: () => deps.discover.expire() },
]);
scheduler.start();
