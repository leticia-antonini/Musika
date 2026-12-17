/**
 * Chaves normalizadas de artista, título e álbum. Servem para agrupar escutas que vieram com grafias
 * diferentes (Musika e Last.fm, "Remastered", acento, maiúsculas) e para casar uma escuta importada
 * com uma faixa da biblioteca.
 */

/** Partes entre parênteses/colchetes ou depois de " - " que só descrevem a versão. */
const VERSION_WORDS =
  "remaster(?:ed)?|remasterizad[ao]|deluxe|expanded|anniversary|edition|edição|version|versão|mono|stereo|single|radio edit|explicit|bonus track";
const VERSION_PAREN = new RegExp(`\\s*[([][^)\\]]*\\b(?:${VERSION_WORDS})\\b[^)\\]]*[)\\]]`, "gi");
const VERSION_DASH = new RegExp(`\\s+-\\s+[^-]*\\b(?:${VERSION_WORDS})\\b.*$`, "i");
/** "feat. X", "ft. X", "(feat. X)", "featuring X". */
const FEAT = /\s*[([]?\s*\b(?:feat\.?|ft\.?|featuring)\s+[^)\]]*[)\]]?/gi;

function base(value: string): string {
  return value
    .normalize("NFD")
    .replace(/\p{M}/gu, "")
    .toLowerCase()
    .replace(/&/g, " and ")
    .replace(/[^\p{L}\p{N}]+/gu, " ")
    .trim();
}

export function artistKey(name: string): string {
  return base(name.replace(FEAT, "")) || base(name);
}

export function titleKey(title: string): string {
  const stripped = title.replace(FEAT, "").replace(VERSION_PAREN, "").replace(VERSION_DASH, "");
  return base(stripped) || base(title);
}

export function albumKey(title: string): string {
  const stripped = title.replace(VERSION_PAREN, "").replace(VERSION_DASH, "");
  return base(stripped) || base(title);
}
