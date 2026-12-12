import { createHash } from "node:crypto";
import { mkdir } from "node:fs/promises";
import { join } from "node:path";
import pkg from "../../package.json" with { type: "json" };
import type { LyricLine, Lyrics } from "./lyrics.ts";

export interface TranslateResult {
  /** Idioma da letra original (código ISO 639-1, ex.: "EN"). */
  sourceLanguage: string;
  /** Uma tradução por texto pedido, na mesma ordem. */
  texts: string[];
}

/** Traduz as linhas de uma letra para português brasileiro. Injetável nos testes. */
export type TranslateApi = (lines: string[]) => Promise<TranslateResult>;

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
    super("Tradução de letras desligada: configure MUSIKA_OLLAMA_URL no servidor.");
  }
}

/** Falha ao traduzir (computador desligado, modelo ausente, resposta ruim). A mensagem vai para o app. */
export class TranslationError extends Error {}

const PROMPT = `Você traduz letras de música para português brasileiro.
Recebe um JSON com "lines": as linhas distintas de uma letra, em ordem. Responda com:
- "sourceLanguage": o código ISO 639-1 do idioma da letra (ex.: "en", "es", "pt");
- "translations": exatamente uma tradução para cada linha, na mesma ordem e com a mesma quantidade.
Traduza o sentido, não palavra por palavra: adapte gírias e expressões para o português do Brasil e use a letra inteira como contexto. Mantenha nomes próprios. Não junte, divida, pule nem comente linhas.`;

/**
 * Tradução por um modelo no Ollama (ex.: num computador com placa de vídeo, pela rede local ou
 * Tailscale). A resposta é forçada num JSON com uma tradução por linha, para a letra continuar
 * sincronizada.
 */
export function ollamaTranslate(baseUrl: string, model: string): TranslateApi {
  const base = baseUrl.replace(/\/+$/, "");
  const format = {
    type: "object",
    properties: {
      sourceLanguage: { type: "string" },
      translations: { type: "array", items: { type: "string" } },
    },
    required: ["sourceLanguage", "translations"],
  };

  const ask = async (lines: string[]): Promise<TranslateResult> => {
    let res: Response;
    try {
      res = await fetch(`${base}/api/chat`, {
        method: "POST",
        headers: { "Content-Type": "application/json", "User-Agent": `Musika/${pkg.version}` },
        body: JSON.stringify({
          model,
          stream: false,
          think: false,
          format,
          options: { temperature: 0.2, num_ctx: 8192 },
          messages: [
            { role: "system", content: PROMPT },
            { role: "user", content: JSON.stringify({ lines }) },
          ],
        }),
        // A primeira tradução carrega o modelo na placa de vídeo, o que pode demorar.
        signal: AbortSignal.timeout(180_000),
      });
    } catch {
      throw new TranslationError("O computador de tradução não respondeu. Ele está ligado e com o Ollama aberto?");
    }
    if (res.status === 404) {
      throw new TranslationError(`O modelo ${model} não está instalado no Ollama (rode "ollama pull ${model}").`);
    }
    if (!res.ok) throw new TranslationError(`O Ollama respondeu ${res.status}.`);
    const body = (await res.json()) as { message?: { content?: string } };
    let parsed: { sourceLanguage?: unknown; translations?: unknown };
    try {
      parsed = JSON.parse(body.message?.content ?? "");
    } catch {
      throw new TranslationError("O modelo devolveu uma resposta inválida; tente de novo.");
    }
    const texts = Array.isArray(parsed.translations) ? parsed.translations.map((t) => String(t ?? "")) : [];
    return { sourceLanguage: String(parsed.sourceLanguage ?? "").toUpperCase(), texts };
  };

  return async (lines) => {
    // Modelos às vezes pulam ou juntam linhas: tenta de novo antes de desistir.
    for (let attempt = 0; attempt < 2; attempt++) {
      const result = await ask(lines);
      if (result.texts.length === lines.length) return result;
    }
    throw new TranslationError("O modelo não devolveu uma tradução por linha; tente de novo.");
  };
}

/**
 * Traduz letras para pt-BR sob demanda (só quando o app pede) e guarda o resultado em
 * `MUSIKA_DATA_DIR/translations/<sha1 da letra>.json`: cada letra é traduzida uma vez, vale para
 * todas as contas (mesmo com o computador de tradução desligado depois) e, se o .lrc mudar, a chave
 * muda e a tradução é refeita.
 */
export class LyricsTranslator {
  private readonly dir: string;
  private readonly running = new Map<string, Promise<LyricsTranslation>>();
  /** Uma tradução por vez: o computador de tradução tem uma placa de vídeo só. */
  private tail: Promise<unknown> = Promise.resolve();

  constructor(
    dataDir: string,
    private readonly api: TranslateApi | null,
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
      const run = this.tail.then(() => this.fetch(lyrics, key));
      this.tail = run.catch(() => {});
      pending = run.finally(() => this.running.delete(key));
      this.running.set(key, pending);
    }
    return pending;
  }

  private async fetch(lyrics: Lyrics, key: string): Promise<LyricsTranslation> {
    const api = this.api as TranslateApi;
    // Refrões se repetem: cada texto distinto é traduzido uma vez só.
    const unique = [...new Set(lyrics.lines.map((l) => l.text.trim()).filter(Boolean))];
    const result = unique.length > 0 ? await api(unique) : { sourceLanguage: "", texts: [] };
    const translated = new Map(unique.map((text, i) => [text, result.texts[i] ?? ""]));
    const sourceLanguage = result.sourceLanguage;
    const sameLanguage = sourceLanguage.startsWith("PT");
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
