import { extname, isAbsolute, posix, relative, resolve, sep } from "node:path";

export const AUDIO_MIME: Record<string, string> = {
  ".mp3": "audio/mpeg",
  ".flac": "audio/flac",
  ".m4a": "audio/mp4",
  ".aac": "audio/aac",
  ".ogg": "audio/ogg",
  ".oga": "audio/ogg",
  ".opus": "audio/ogg",
  ".wav": "audio/wav",
  ".aif": "audio/aiff",
  ".aiff": "audio/aiff",
  ".wma": "audio/x-ms-wma",
};

export function audioMime(path: string): string | undefined {
  return AUDIO_MIME[extname(path).toLowerCase()];
}

export class PathError extends Error {}

/**
 * Normaliza um caminho relativo à biblioteca ("" é a raiz) e garante que ele não escapa dela.
 * Todos os caminhos guardados no banco e trafegados pela API usam esse formato (separador "/").
 */
export function normalizeRel(rel: string): string {
  const cleaned = rel.replaceAll("\\", "/").trim();
  if (cleaned.includes("\0")) throw new PathError("Caminho inválido.");
  const norm = posix.normalize(`/${cleaned}`).slice(1).replace(/\/+$/, "");
  if (norm.split("/").some((part) => part === "..")) throw new PathError("Caminho fora da biblioteca.");
  return norm === "." ? "" : norm;
}

/** Caminho absoluto no disco para um caminho relativo, com verificação de que fica dentro da raiz. */
export function toAbsolute(root: string, rel: string): string {
  const abs = resolve(root, normalizeRel(rel));
  const back = relative(root, abs);
  if (back.startsWith("..") || isAbsolute(back)) throw new PathError("Caminho fora da biblioteca.");
  return abs;
}

export function toRel(root: string, abs: string): string {
  return relative(root, abs).split(sep).join("/");
}

/** Nome de arquivo ou pasta: sem separadores, sem começar com ponto. */
export function validateName(name: string): string {
  const n = name.trim();
  if (!n || n.length > 200 || /[/\\\0]/.test(n) || n.startsWith(".")) {
    throw new PathError("Nome inválido.");
  }
  return n;
}

export function parentOf(rel: string): string {
  const i = rel.lastIndexOf("/");
  return i === -1 ? "" : rel.slice(0, i);
}
