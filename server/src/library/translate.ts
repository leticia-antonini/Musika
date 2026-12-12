import { createHash } from "node:crypto";
import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import pkg from "../../package.json" with { type: "json" };
import type { LyricLine, Lyrics } from "./lyrics.ts";

/** Idioma de destino de todas as traduções. */
export const TARGET_LANGUAGE = "PT-BR";

export interface DeeplResult {
  text: string;
  /** Idioma detectado do original, ex.: "EN", "PT". */
  detectedSourceLanguage: string;
}

/** Traduz um lote de textos para pt-BR. `context` ajuda a traduzir cada linha (não é cobrado). Injetável nos testes. */
export type DeeplApi = (texts: string[], context: string) => Promise<DeeplResult[]>;

export interface LyricsTranslation {
  /** Idioma detectado da letra original. */
  sourceLanguage: string;
  /** A letra já está em português: `lines` vem vazio. */
  sameLanguage: boolean;
  /** Mesmas linhas (e tempos) da letra original, com o texto traduzido. */
  lines: LyricLine[];
}

export class TranslationUnavailableError extends Error {
  constructor() {
    super("Tradução de letras desligada: configure MUSIKA_DEEPL_API_KEY no servidor.");
  }
}

/** Falha do DeepL (cota, chave inválida, fora do ar). A mensagem vai para o app. */
export class TranslationError extends Error {}

/** O DeepL aceita até 50 textos por requisição. */
const BATCH = 50;
/** O contexto não é cobrado, mas tem limite de tamanho da requisição. */
const MAX_CONTEXT = 8_000;

export function deeplHttp(apiKey: string): DeeplApi {
  // Chaves do plano Free terminam em ":fx" e usam outro endereço.
  const base = apiKey.endsWith(":fx") ? "https://api-free.deepl.com" : "https://api.deepl.com";
  return async (texts, context) => {
    const res = await fetch(`${base}/v2/translate`, {
      method: "POST",
      headers: {
        Authorization: `DeepL-Auth-Key ${apiKey}`,
        "Content-Type": "application/json",
        "User-Agent": `Musika/${pkg.version}`,
      },
      body: JSON.stringify({ text: texts, target_lang: TARGET_LANGUAGE, context, preserve_formatting: true }),
      signal: AbortSignal.timeout(30_000),
    });
    if (!res.ok) {
      const reason =
        res.status === 403
          ? "A chave do DeepL foi recusada."
          : res.status === 456
            ? "A cota mensal do DeepL acabou."
            : res.status === 429
              ? "Muitas traduções seguidas; tente de novo em instantes."
              : `O DeepL respondeu ${res.status}.`;
      throw new TranslationError(reason);
    }
    const body = (await res.json()) as { translations: { text: string; detected_source_language: string }[] };
    return body.translations.map((t) => ({ text: t.text, detectedSourceLanguage: t.detected_source_language }));
  };
}

/**
 * Traduz letras para pt-BR sob demanda (só quando o app pede) e guarda o resultado em
 * `MUSIKA_DATA_DIR/translations/<sha1 da letra>.json`: cada letra é traduzida uma vez, vale para
 * todas as contas e, se o .lrc mudar, a chave muda e a tradução é refeita.
 */
export class LyricsTranslator {
  private readonly dir: string;
  private readonly running = new Map<string, Promise<LyricsTranslation>>();

  constructor(
    dataDir: string,
    private readonly api: DeeplApi | null,
  ) {
    this.dir = join(dataDir, "translations");
  }

  get available() {
    return this.api !== null;
  }

  async translate(lyrics: Lyrics): Promise<LyricsTranslation> {
    const key = createHash("sha1")
      .update(JSON.stringify(lyrics.lines.map((l) => l.text)))
      .digest("hex");
    const file = Bun.file(join(this.dir, `${key}.json`));
    if (await file.exists()) {
      const cached = (await file.json()) as { sourceLanguage: string; sameLanguage: boolean; texts: string[] };
      return this.apply(lyrics, cached.sourceLanguage, cached.sameLanguage, cached.texts);
    }
    if (!this.api) throw new TranslationUnavailableError();
    // Dois pedidos da mesma letra ao mesmo tempo usam uma tradução só.
    let pending = this.running.get(key);
    if (!pending) {
      pending = this.fetch(lyrics, key).finally(() => this.running.delete(key));
      this.running.set(key, pending);
    }
    return pending;
  }

  private async fetch(lyrics: Lyrics, key: string): Promise<LyricsTranslation> {
    const api = this.api as DeeplApi;
    // Refrões se repetem: cada texto distinto é traduzido uma vez só (economiza a cota).
    const unique = [...new Set(lyrics.lines.map((l) => l.text.trim()).filter(Boolean))];
    const context = unique.join("\n").slice(0, MAX_CONTEXT);
    const translated = new Map<string, string>();
    const languages = new Map<string, number>();
    for (let i = 0; i < unique.length; i += BATCH) {
      const batch = unique.slice(i, i + BATCH);
      const results = await api(batch, context);
      batch.forEach((text, j) => {
        const r = results[j];
        if (!r) return;
        translated.set(text, r.text);
        languages.set(r.detectedSourceLanguage, (languages.get(r.detectedSourceLanguage) ?? 0) + 1);
      });
    }
    const sourceLanguage = [...languages.entries()].sort((a, b) => b[1] - a[1])[0]?.[0] ?? "";
    const sameLanguage = sourceLanguage.toUpperCase().startsWith("PT");
    const texts = sameLanguage ? [] : lyrics.lines.map((l) => translated.get(l.text.trim()) ?? "");
    await mkdir(this.dir, { recursive: true });
    await Bun.write(join(this.dir, `${key}.json`), JSON.stringify({ sourceLanguage, sameLanguage, texts }));
    return this.apply(lyrics, sourceLanguage, sameLanguage, texts);
  }

  private apply(lyrics: Lyrics, sourceLanguage: string, sameLanguage: boolean, texts: string[]): LyricsTranslation {
    const lines = sameLanguage ? [] : lyrics.lines.map((l, i) => ({ timeMs: l.timeMs, text: texts[i] ?? "" }));
    return { sourceLanguage, sameLanguage, lines };
  }
}
