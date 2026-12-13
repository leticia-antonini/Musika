import { resolve } from "node:path";

export interface Config {
  port: number;
  libraryDir: string;
  dataDir: string;
  adminUsername: string;
  adminPassword: string | undefined;
  scanIntervalMinutes: number;
  maxUploadBytes: number;
  deemixArl: string | undefined;
  deemixEmail: string | undefined;
  deemixPassword: string | undefined;
  deemixRecaptchaToken: string | undefined;
  downloaderBitrate: string;
  downloaderMaxConcurrent: number;
  ffmpegPath: string;
  opusBitrate: number;
  /** Servidor do LRCLIB para buscar letras; vazio desliga a busca. */
  lrclibUrl: string;
  /** Ollama que traduz as letras (ex.: http://pc:11434); sem ele, a tradução fica desligada. */
  /** Um ou mais computadores com Ollama (separados por vírgula): cada um traduz uma letra por vez. */
  ollamaUrls: string[];
  ollamaModel: string;
  trustProxy: boolean;
}

function int(value: string | undefined, fallback: number): number {
  const n = Number.parseInt(value ?? "", 10);
  return Number.isFinite(n) ? n : fallback;
}

export function loadConfig(env: Record<string, string | undefined> = Bun.env): Config {
  return {
    port: int(env.MUSIKA_PORT, 4533),
    libraryDir: resolve(env.MUSIKA_LIBRARY_DIR ?? "./music"),
    dataDir: resolve(env.MUSIKA_DATA_DIR ?? "./data"),
    adminUsername: env.MUSIKA_ADMIN_USERNAME ?? "admin",
    adminPassword: env.MUSIKA_ADMIN_PASSWORD,
    scanIntervalMinutes: int(env.MUSIKA_SCAN_INTERVAL_MINUTES, 60),
    maxUploadBytes: int(env.MUSIKA_MAX_UPLOAD_MB, 500) * 1024 * 1024,
    deemixArl: env.MUSIKA_DEEMIX_ARL,
    deemixEmail: env.MUSIKA_DEEMIX_EMAIL,
    deemixPassword: env.MUSIKA_DEEMIX_PASSWORD,
    deemixRecaptchaToken: env.MUSIKA_DEEMIX_RECAPTCHA_TOKEN,
    downloaderBitrate: env.MUSIKA_DOWNLOADER_BITRATE ?? "320",
    downloaderMaxConcurrent: Math.max(int(env.MUSIKA_DOWNLOADER_MAX_CONCURRENT, 1), 1),
    ffmpegPath: env.MUSIKA_FFMPEG_PATH?.trim() || "ffmpeg",
    opusBitrate: Math.min(Math.max(int(env.MUSIKA_OPUS_BITRATE, 128), 32), 256),
    lrclibUrl: (env.MUSIKA_LRCLIB_URL ?? "https://lrclib.net").trim(),
    ollamaUrls: (env.MUSIKA_OLLAMA_URL ?? "")
      .split(",")
      .map((u) => u.trim())
      .filter(Boolean),
    ollamaModel: env.MUSIKA_OLLAMA_MODEL?.trim() || "qwen3:8b",
    trustProxy: ["1", "true", "yes"].includes((env.MUSIKA_TRUST_PROXY ?? "").toLowerCase()),
  };
}
