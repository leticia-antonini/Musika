import { readdir, rename, rm, rmdir } from "node:fs/promises";
import { basename, extname, join } from "node:path";
import { movePath } from "./files.ts";
import { FOLDER_COVER_NAMES, type Library } from "./library.ts";
import { audioMime, toAbsolute } from "./paths.ts";

export interface CaseMergeResult {
  /** Pastas que foram juntadas a outra com o mesmo nome. */
  merged: number;
  /** Músicas que já existiam no destino e ficaram com " (1)" no nome. */
  duplicates: number;
  errors: string[];
}

const isCover = (name: string) => FOLDER_COVER_NAMES.includes(basename(name, extname(name)).toLowerCase());
const isLrc = (name: string) => extname(name).toLowerCase() === ".lrc";
const joinRel = (parent: string, name: string) => (parent ? `${parent}/${name}` : name);

/**
 * Junta pastas irmãs cujo nome só muda nas maiúsculas ("5 Seconds Of Summer" e "5 Seconds of Summer"):
 * o deemix cria a pasta com o nome que o Deezer manda, e o Deezer não é constante nas maiúsculas. Fica a
 * pasta com mais músicas (no empate, a de mais minúsculas: "of", "da", "the"), e o resto vai para ela por
 * `movePath` (ids e letras acompanham). Desce nas subpastas, que também podem ter ficado repetidas.
 * [only] limita, na raiz, aos nomes dados (em minúsculas). Quem chama segura `Library.withScanLock`.
 */
export async function mergeCaseFolders(lib: Library, only?: Set<string>): Promise<CaseMergeResult> {
  const result: CaseMergeResult = { merged: 0, duplicates: 0, errors: [] };
  await mergeChildren(lib, "", result, only);
  return result;
}

async function subdirs(lib: Library, rel: string): Promise<string[]> {
  const entries = await readdir(toAbsolute(lib.root, rel), { withFileTypes: true }).catch(() => []);
  return entries.filter((e) => e.isDirectory() && !e.name.startsWith(".")).map((e) => e.name);
}

async function audioCount(lib: Library, rel: string): Promise<number> {
  let count = 0;
  const entries = await readdir(toAbsolute(lib.root, rel), { withFileTypes: true }).catch(() => []);
  for (const e of entries) {
    if (e.name.startsWith(".")) continue;
    if (e.isDirectory()) count += await audioCount(lib, joinRel(rel, e.name));
    else if (audioMime(e.name)) count++;
  }
  return count;
}

const lowercaseLetters = (name: string) => (name.match(/\p{Ll}/gu) ?? []).length;

async function mergeChildren(lib: Library, rel: string, result: CaseMergeResult, only?: Set<string>) {
  const groups = new Map<string, string[]>();
  for (const name of await subdirs(lib, rel)) {
    const key = name.toLowerCase();
    groups.set(key, [...(groups.get(key) ?? []), name]);
  }
  for (const [key, names] of groups) {
    if (only && !only.has(key)) continue;
    let keep = names[0] as string;
    if (names.length > 1) {
      const counts = new Map<string, number>();
      for (const name of names) counts.set(name, await audioCount(lib, joinRel(rel, name)));
      keep = [...names].sort(
        (a, b) =>
          (counts.get(b) ?? 0) - (counts.get(a) ?? 0) ||
          lowercaseLetters(b) - lowercaseLetters(a) ||
          a.localeCompare(b),
      )[0] as string;
      for (const name of names) {
        if (name === keep) continue;
        try {
          await mergeInto(lib, joinRel(rel, name), joinRel(rel, keep), result);
          result.merged++;
        } catch (error) {
          result.errors.push(`${joinRel(rel, name)}: ${error instanceof Error ? error.message : String(error)}`);
        }
      }
    }
    await mergeChildren(lib, joinRel(rel, keep), result);
  }
}

/** Move o conteúdo de [from] para [to] (que já existe) e apaga [from] se ficar vazia. */
async function mergeInto(lib: Library, from: string, to: string, result: CaseMergeResult) {
  const fromAbs = toAbsolute(lib.root, from);
  const toAbs = toAbsolute(lib.root, to);
  const entries = await readdir(fromAbs, { withFileTypes: true });
  // Áudio primeiro: movePath leva a letra .lrc junto.
  entries.sort((a, b) => Number(Boolean(audioMime(b.name))) - Number(Boolean(audioMime(a.name))));
  for (const entry of entries) {
    const src = joinRel(from, entry.name);
    // Só o nome exato conta: subpastas com outra grafia ficam lado a lado e `mergeChildren` junta depois,
    // escolhendo pela contagem (e não pela ordem em que o disco lista as pastas).
    const existing = new Set(await readdir(toAbs));
    const clash = existing.has(entry.name);
    if (entry.isDirectory()) {
      if (clash) await mergeInto(lib, src, joinRel(to, entry.name), result);
      else await movePath(lib, src, joinRel(to, entry.name));
    } else if (audioMime(entry.name)) {
      let name = entry.name;
      if (clash) {
        result.duplicates++;
        const ext = extname(name);
        const stem = name.slice(0, name.length - ext.length);
        for (let i = 1; existing.has(name); i++) name = `${stem} (${i})${ext}`;
      }
      await movePath(lib, src, joinRel(to, name));
    } else if (clash && (isCover(entry.name) || isLrc(entry.name))) {
      // A capa (ou a letra de uma música repetida) que o destino já tem.
      await rm(join(fromAbs, entry.name), { force: true });
    } else if (!clash) {
      await rename(join(fromAbs, entry.name), join(toAbs, entry.name));
    }
  }
  await rmdir(fromAbs).catch(() => {});
}
