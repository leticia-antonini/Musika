import { createHash } from "node:crypto";
import { mkdir, readdir } from "node:fs/promises";
import { join } from "node:path";
import pkg from "../../package.json" with { type: "json" };
import type { DB } from "../db/index.ts";
import type { Library } from "./library.ts";
import { type LyricLine, type Lyrics, readLyrics } from "./lyrics.ts";
import { normalizeRel, toAbsolute } from "./paths.ts";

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

/** Nome do arquivo da tradução guardada: muda quando o texto da letra muda. */
export function translationKey(lyrics: Lyrics): string {
  return createHash("sha1")
    .update(JSON.stringify(lyrics.lines.map((l) => l.text)))
    .digest("hex");
}

interface CachedTranslation {
  sourceLanguage: string;
  sameLanguage: boolean;
  texts: string[];
}

interface Worker {
  api: TranslateApi;
  busy: boolean;
  /** Não respondeu: fica de lado até esse horário (ms), enquanto houver outro computador. */
  offlineUntil: number;
}

export class TranslationUnavailableError extends Error {
  constructor() {
    super("Tradução de letras desligada: configure MUSIKA_OLLAMA_URL no servidor.");
  }
}

/** Falha ao traduzir (computador desligado, modelo ausente, resposta ruim). A mensagem vai para o app. */
export class TranslationError extends Error {}

/** O computador de tradução não respondeu: a tarefa em lote para em vez de falhar música por música. */
export class TranslationOfflineError extends TranslationError {}

export type TranslationJobStatus = "queued" | "running" | "completed" | "completed_with_errors" | "failed";

/** "Traduzir todas as letras" de uma pasta ("" = biblioteca toda). */
export interface TranslationJob {
  id: string;
  path: string;
  status: TranslationJobStatus;
  createdAt: number;
  startedAt?: number;
  finishedAt?: number;
  /** Músicas da pasta (com ou sem letra). */
  total: number;
  done: number;
  /** Letras traduzidas agora. */
  translated: number;
  /** Sem letra, já traduzidas antes ou já em português. */
  skipped: number;
  failed: number;
  current?: string;
  error?: string;
}

const PROMPT = `Você traduz letras de música para português brasileiro.
Recebe um JSON com "lines": as linhas distintas de uma letra, numeradas em ordem. Responda com:
- "sourceLanguage": o código ISO 639-1 do idioma da letra (ex.: "en", "es", "pt");
- "translations": para cada número recebido, a tradução daquela linha, com o mesmo número.
Traduza o sentido, não palavra por palavra: adapte gírias e expressões para o português do Brasil e use a letra inteira como contexto. Mantenha nomes próprios. Cada número recebe só a tradução da sua própria linha: não junte, divida nem pule linhas. Uma linha que não dá para traduzir (interjeição, nome) fica como está.`;

/**
 * Tradução por um modelo no Ollama (ex.: num computador com placa de vídeo, pela rede local ou
 * Tailscale). A resposta é forçada num JSON com uma tradução por linha, para a letra continuar
 * sincronizada.
 */
export function ollamaTranslate(baseUrl: string, model: string): TranslateApi {
  const base = baseUrl.replace(/\/+$/, "");
  /**
   * Um computador desligado no Tailscale não recusa a conexão, só não responde: sem esta checagem
   * rápida, cada pedido ficaria preso até o tempo limite da tradução.
   */
  const reachable = async () => {
    try {
      await fetch(`${base}/api/version`, { signal: AbortSignal.timeout(5_000) });
    } catch {
      throw new TranslationOfflineError(
        "O computador de tradução não respondeu. Ele está ligado e com o Ollama aberto?",
      );
    }
  };

  const ask = async (lines: string[]): Promise<TranslateResult> => {
    // As linhas vão numeradas e a resposta é forçada a ter uma tradução para cada número: com uma
    // lista simples, o modelo às vezes juntava ou pulava linhas e a letra inteira era descartada.
    const keys = lines.map((_, i) => String(i + 1));
    const format = {
      type: "object",
      properties: {
        sourceLanguage: { type: "string" },
        translations: {
          type: "object",
          properties: Object.fromEntries(keys.map((k) => [k, { type: "string" }])),
          required: keys,
          additionalProperties: false,
        },
      },
      required: ["sourceLanguage", "translations"],
    };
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
            { role: "user", content: JSON.stringify({ lines: Object.fromEntries(keys.map((k, i) => [k, lines[i]])) }) },
          ],
        }),
        // A primeira tradução carrega o modelo na placa de vídeo, o que pode demorar.
        signal: AbortSignal.timeout(180_000),
      });
    } catch {
      throw new TranslationOfflineError(
        "O computador de tradução não respondeu. Ele está ligado e com o Ollama aberto?",
      );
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
    const byKey = (parsed.translations ?? {}) as Record<string, unknown>;
    if (typeof byKey !== "object" || keys.some((k) => typeof byKey[k] !== "string")) {
      return { sourceLanguage: "", texts: [] };
    }
    const texts = keys.map((k) => String(byKey[k]));
    return { sourceLanguage: String(parsed.sourceLanguage ?? "").toUpperCase(), texts };
  };

  return async (lines) => {
    // Modelos às vezes pulam ou juntam linhas: tenta de novo antes de desistir.
    await reachable();
    for (let attempt = 0; attempt < 2; attempt++) {
      const result = await ask(lines);
      if (result.texts.length === lines.length) return result;
    }
    throw new TranslationError("O modelo não devolveu uma tradução por linha; tente de novo.");
  };
}

/**
 * Traduz letras para pt-BR quando o app pede ou quando uma música é tocada, e guarda o resultado em
 * `MUSIKA_DATA_DIR/translations/<sha1 da letra>.json`: cada letra é traduzida uma vez, vale para
 * todas as contas (mesmo com o computador de tradução desligado depois) e, se o .lrc mudar, a chave
 * muda e a tradução é refeita.
 */
export class LyricsTranslator {
  private readonly dir: string;
  private readonly running = new Map<string, Promise<LyricsTranslation>>();
  /** Um por computador de tradução: cada um traduz uma letra por vez (uma placa de vídeo cada). */
  private readonly workers: Worker[];
  /** Pedidos esperando um computador livre. */
  private waiting: (() => void)[] = [];
  private readonly jobs = new Map<string, TranslationJob>();
  private jobsTail: Promise<void> = Promise.resolve();
  private sequence = 0;
  /** Idioma das traduções já guardadas (os arquivos não mudam depois de escritos), para as estatísticas. */
  private readonly sameLanguage = new Map<string, boolean>();
  /** Músicas tocadas esperando a tradução automática (ids das faixas). */
  private readonly autoQueue = new Set<number>();
  /** Letras que a tradução automática não conseguiu traduzir (erro do modelo): não tenta de novo. */
  private readonly autoFailed = new Set<string>();
  private autoRun: Promise<void> | null = null;

  constructor(
    private readonly db: DB,
    private readonly library: Library,
    dataDir: string,
    api: TranslateApi | TranslateApi[] | null,
  ) {
    this.dir = join(dataDir, "translations");
    this.workers = (api === null ? [] : Array.isArray(api) ? api : [api]).map((a) => ({
      api: a,
      busy: false,
      offlineUntil: 0,
    }));
  }

  /**
   * Como está a tradução de cada letra pedida (pela chave de `translationKey`): "translated",
   * "portuguese" (já está em português) ou ausente quando ainda não foi traduzida.
   */
  async cachedStatus(keys: string[]): Promise<Map<string, "translated" | "portuguese">> {
    let stored: Set<string>;
    try {
      stored = new Set((await readdir(this.dir)).filter((n) => n.endsWith(".json")).map((n) => n.slice(0, -5)));
    } catch {
      stored = new Set();
    }
    const out = new Map<string, "translated" | "portuguese">();
    for (const key of keys) {
      if (!stored.has(key)) continue;
      let same = this.sameLanguage.get(key);
      if (same === undefined) {
        try {
          same = ((await Bun.file(join(this.dir, `${key}.json`)).json()) as CachedTranslation).sameLanguage === true;
        } catch {
          continue;
        }
        this.sameLanguage.set(key, same);
      }
      out.set(key, same ? "portuguese" : "translated");
    }
    return out;
  }

  get available() {
    return this.workers.length > 0;
  }

  async translate(lyrics: Lyrics): Promise<LyricsTranslation> {
    return (await this.translateWithSource(lyrics)).translation;
  }

  /** Traduz todas as letras de uma pasta ("" = biblioteca toda) que ainda não foram traduzidas. */
  start(path = ""): TranslationJob {
    if (!this.available) throw new TranslationUnavailableError();
    const rel = normalizeRel(path);
    const pending = this.listJobs().find((j) => j.path === rel && (j.status === "queued" || j.status === "running"));
    if (pending) return pending;
    const job: TranslationJob = {
      id: `${Date.now().toString(36)}-${(++this.sequence).toString(36)}`,
      path: rel,
      status: "queued",
      createdAt: Date.now(),
      total: 0,
      done: 0,
      translated: 0,
      skipped: 0,
      failed: 0,
    };
    this.jobs.set(job.id, job);
    this.jobsTail = this.jobsTail.then(() => this.run(job));
    return job;
  }

  /**
   * Tradução automática de uma música que acabou de ser tocada, em segundo plano e uma letra por
   * vez (sobra computador para os pedidos do app). Sem letra ou já traduzida, não faz nada.
   */
  queueTrack(trackId: number) {
    if (!this.available) return;
    this.autoQueue.add(trackId);
    this.drainAuto();
  }

  /**
   * Enfileira a tradução automática de todas as músicas já tocadas por alguma conta. Roda no boot e
   * de tempos em tempos, para pegar as que ficaram para trás com os computadores desligados.
   */
  queuePlayed() {
    if (!this.available) return;
    const played = this.db
      .query<{ id: number }, []>(`SELECT track_id AS id FROM plays WHERE track_id IS NOT NULL AND source = 'musika'
         GROUP BY track_id ORDER BY MAX(played_at) DESC`)
      .all();
    for (const { id } of played) this.autoQueue.add(id);
    this.drainAuto();
  }

  /** Termina quando a fila da tradução automática esvazia. */
  autoIdle(): Promise<void> {
    return this.autoRun ?? Promise.resolve();
  }

  private drainAuto() {
    if (this.autoRun) return;
    this.autoRun = (async () => {
      while (this.autoQueue.size > 0) {
        const id = this.autoQueue.values().next().value as number;
        this.autoQueue.delete(id);
        const track = this.db
          .query<{ path: string }, { id: number }>("SELECT path FROM tracks WHERE id = $id")
          .get({ id });
        if (!track) continue;
        let key: string | undefined;
        try {
          const lyrics = await readLyrics(toAbsolute(this.library.root, track.path));
          if (!lyrics) continue;
          key = translationKey(lyrics);
          if (this.autoFailed.has(key)) continue;
          await this.translateWithSource(lyrics);
        } catch (error) {
          // Computadores desligados: desiste da fila; a próxima música tocada ou a próxima
          // passada de queuePlayed tenta de novo.
          if (error instanceof TranslationOfflineError || error instanceof TranslationUnavailableError) {
            this.autoQueue.clear();
            break;
          }
          if (key) this.autoFailed.add(key);
        }
      }
    })().finally(() => {
      this.autoRun = null;
      // Uma música tocada depois do último item, mas antes do finally, ainda precisa ser traduzida.
      if (this.autoQueue.size > 0) this.drainAuto();
    });
  }

  listJobs(): TranslationJob[] {
    return [...this.jobs.values()].sort((a, b) => b.createdAt - a.createdAt);
  }

  getJob(id: string) {
    return this.jobs.get(id);
  }

  idle() {
    return this.jobsTail;
  }

  private async run(job: TranslationJob) {
    job.status = "running";
    job.startedAt = Date.now();
    const errors: string[] = [];
    try {
      const tracks = this.db
        .query<{ path: string; title: string }, { prefix: string; all: number }>(
          `SELECT path, title FROM tracks
           WHERE $all = 1 OR path LIKE $prefix ESCAPE '\\'
           ORDER BY path`,
        )
        .all({ all: job.path ? 0 : 1, prefix: `${job.path.replace(/[\\%_]/g, "\\$&")}/%` });
      job.total = tracks.length;
      // Uma música por computador de tradução ao mesmo tempo.
      let next = 0;
      let offline: TranslationOfflineError | undefined;
      const lane = async () => {
        while (!offline && next < tracks.length) {
          const track = tracks[next++] as (typeof tracks)[number];
          const name = track.title || track.path;
          job.current = name;
          try {
            const lyrics = await readLyrics(toAbsolute(this.library.root, track.path));
            if (!lyrics) job.skipped++;
            else if ((await this.translateWithSource(lyrics)).fromCache) job.skipped++;
            else job.translated++;
          } catch (error) {
            // Todos os computadores desligados: não adianta tentar as outras músicas.
            if (error instanceof TranslationOfflineError) {
              offline = error;
              return;
            }
            job.failed++;
            if (errors.length < 5) errors.push(`${name}: ${error instanceof Error ? error.message : String(error)}`);
          }
          job.done++;
        }
      };
      await Promise.all(Array.from({ length: Math.min(this.workers.length, tracks.length) }, lane));
      if (offline) throw offline;
      job.status = job.failed === 0 ? "completed" : job.done > job.failed ? "completed_with_errors" : "failed";
      if (errors.length) job.error = errors.join(" · ");
    } catch (error) {
      job.status = "failed";
      job.error = error instanceof Error ? error.message : String(error);
    } finally {
      job.current = undefined;
      job.finishedAt = Date.now();
      const finished = this.listJobs().filter((j) => j.status !== "queued" && j.status !== "running");
      for (const old of finished.slice(20)) this.jobs.delete(old.id);
    }
  }

  private async translateWithSource(lyrics: Lyrics): Promise<{ translation: LyricsTranslation; fromCache: boolean }> {
    const key = translationKey(lyrics);
    const file = Bun.file(join(this.dir, `${key}.json`));
    if (await file.exists()) {
      const cached = (await file.json()) as CachedTranslation;
      return {
        translation: this.apply(lyrics, cached.sourceLanguage, cached.sameLanguage, cached.texts),
        fromCache: true,
      };
    }
    if (!this.available) throw new TranslationUnavailableError();
    // Dois pedidos da mesma letra ao mesmo tempo usam uma tradução só.
    let pending = this.running.get(key);
    if (!pending) {
      pending = this.withWorker((api) => this.fetch(api, lyrics, key)).finally(() => this.running.delete(key));
      this.running.set(key, pending);
    }
    return { translation: await pending, fromCache: false };
  }

  /**
   * Roda `fn` no primeiro computador livre. Um computador que não responde fica de lado por um
   * minuto e o pedido vai para outro; só falha quando nenhum respondeu.
   */
  private async withWorker<T>(fn: (api: TranslateApi) => Promise<T>): Promise<T> {
    const tried = new Set<Worker>();
    let lastError: TranslationOfflineError | undefined;
    for (;;) {
      const now = Date.now();
      const untried = this.workers.filter((w) => !tried.has(w));
      if (untried.length === 0)
        throw lastError ?? new TranslationOfflineError("Nenhum computador de tradução respondeu.");
      // Prefere um que está respondendo; se todos falharam há pouco, espera um deles ficar livre
      // ou tenta de novo um que falhou (pode ter sido ligado).
      const worker =
        untried.find((w) => !w.busy && w.offlineUntil <= now) ??
        (untried.some((w) => w.offlineUntil <= now) ? undefined : untried.find((w) => !w.busy));
      if (!worker) {
        await new Promise<void>((resolve) => this.waiting.push(resolve));
        continue;
      }
      worker.busy = true;
      try {
        const result = await fn(worker.api);
        worker.offlineUntil = 0;
        return result;
      } catch (error) {
        if (!(error instanceof TranslationOfflineError)) throw error;
        worker.offlineUntil = Date.now() + 60_000;
        tried.add(worker);
        lastError = error;
      } finally {
        worker.busy = false;
        const waiting = this.waiting;
        this.waiting = [];
        for (const wake of waiting) wake();
      }
    }
  }

  private async fetch(api: TranslateApi, lyrics: Lyrics, key: string): Promise<LyricsTranslation> {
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
