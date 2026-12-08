import { mkdir, readdir, rename, rm, stat } from "node:fs/promises";
import { basename, extname, join } from "node:path";
import { pruneOrphans } from "./catalog.ts";
import type { Library } from "./library.ts";
import { audioMime, normalizeRel, PathError, parentOf, toAbsolute, validateName } from "./paths.ts";

export interface FolderEntry {
  name: string;
  path: string;
  type: "folder" | "file";
  size?: number;
  trackId?: number;
}

/** Lista o conteúdo de uma pasta da biblioteca (pastas primeiro, depois arquivos de áudio). */
export async function listFolder(lib: Library, rel: string): Promise<FolderEntry[]> {
  const folder = normalizeRel(rel);
  const abs = toAbsolute(lib.root, folder);
  const entries = await readdir(abs, { withFileTypes: true });
  const trackIds = new Map(
    lib.db
      .query<{ id: number; path: string }, { folder: string }>("SELECT id, path FROM tracks WHERE folder = $folder")
      .all({ folder })
      .map((r) => [r.path, r.id]),
  );
  const out: FolderEntry[] = [];
  for (const e of entries) {
    if (e.name.startsWith(".")) continue;
    const path = folder ? `${folder}/${e.name}` : e.name;
    if (e.isDirectory()) out.push({ name: e.name, path, type: "folder" });
    else if (e.isFile() && audioMime(e.name)) {
      const st = await stat(join(abs, e.name));
      out.push({ name: e.name, path, type: "file", size: st.size, trackId: trackIds.get(path) });
    }
  }
  return out.sort((a, b) => (a.type === b.type ? a.name.localeCompare(b.name) : a.type === "folder" ? -1 : 1));
}

export async function createFolder(lib: Library, parent: string, name: string): Promise<string> {
  const rel = joinRel(normalizeRel(parent), validateName(name));
  await mkdir(toAbsolute(lib.root, rel), { recursive: true });
  return rel;
}

/** Salva arquivos enviados numa pasta e já indexa cada um. Nunca sobrescreve: adiciona sufixo numérico. */
export async function saveUploads(lib: Library, folder: string, files: File[]) {
  const target = normalizeRel(folder);
  const dirAbs = toAbsolute(lib.root, target);
  await mkdir(dirAbs, { recursive: true });
  const saved: string[] = [];
  const rejected: string[] = [];
  for (const file of files) {
    const name = validateName(basename(file.name.replaceAll("\\", "/")));
    if (!audioMime(name)) {
      rejected.push(file.name);
      continue;
    }
    const finalName = await uniqueName(dirAbs, name);
    await Bun.write(join(dirAbs, finalName), file);
    saved.push(joinRel(target, finalName));
  }
  const scan = await lib.scanPaths(saved);
  return { saved, rejected, scan };
}

/**
 * Move ou renomeia um arquivo ou pasta. Os caminhos no banco são reescritos no lugar,
 * preservando ids de faixas (e portanto playlists, favoritos e histórico).
 */
export async function movePath(lib: Library, from: string, to: string): Promise<string> {
  const src = normalizeRel(from);
  const dst = normalizeRel(to);
  if (!src || !dst) throw new PathError("Não é possível mover a raiz da biblioteca.");
  if (dst === src || dst.startsWith(`${src}/`)) throw new PathError("Destino inválido.");
  validateName(basename(dst));
  const srcAbs = toAbsolute(lib.root, src);
  const dstAbs = toAbsolute(lib.root, dst);
  if (await exists(dstAbs)) throw new PathError("Já existe um item com esse nome no destino.");
  const isDir = (await stat(srcAbs)).isDirectory();
  if (!isDir && !audioMime(dst)) throw new PathError("Mantenha a extensão de áudio do arquivo.");
  await mkdir(toAbsolute(lib.root, parentOf(dst)), { recursive: true });
  await rename(srcAbs, dstAbs);

  const rows = lib.db
    .query<{ id: number; path: string }, { src: string }>(
      "SELECT id, path FROM tracks WHERE path = $src OR substr(path, 1, length($src) + 1) = $src || '/'",
    )
    .all({ src });
  const upd = lib.db.query("UPDATE tracks SET path = $path, folder = $folder WHERE id = $id");
  lib.db.transaction(() => {
    for (const row of rows) {
      const path = dst + row.path.slice(src.length);
      upd.run({ id: row.id, path, folder: parentOf(path) });
    }
  })();
  return dst;
}

/** Apaga um arquivo ou pasta (recursivamente) do disco e as faixas correspondentes do banco. */
export async function deletePath(lib: Library, rel: string) {
  const target = normalizeRel(rel);
  if (!target) throw new PathError("Não é possível apagar a raiz da biblioteca.");
  await rm(toAbsolute(lib.root, target), { recursive: true });
  lib.db
    .query("DELETE FROM tracks WHERE path = $target OR substr(path, 1, length($target) + 1) = $target || '/'")
    .run({ target });
  pruneOrphans(lib.db);
}

function joinRel(parent: string, name: string) {
  return parent ? `${parent}/${name}` : name;
}

async function exists(abs: string) {
  try {
    await stat(abs);
    return true;
  } catch {
    return false;
  }
}

async function uniqueName(dirAbs: string, name: string): Promise<string> {
  const ext = extname(name);
  const stem = name.slice(0, name.length - ext.length);
  let candidate = name;
  for (let i = 1; await exists(join(dirAbs, candidate)); i++) candidate = `${stem} (${i})${ext}`;
  return candidate;
}
