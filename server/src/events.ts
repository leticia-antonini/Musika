import type { Deps } from "./http.ts";

/** As listas de tarefas que o app e o painel acompanham ao vivo. */
/** `regroups` e `analysis` só aparecem no painel; o app ignora as chaves. */
export const JOB_LISTS = ["downloads", "transcodes", "lyrics", "tasks", "regroups", "analysis"] as const;
export type JobList = (typeof JOB_LISTS)[number];
export type JobLists = Record<JobList, unknown[]>;

/** Mudanças desde a última mensagem: só as listas que mudaram, cada uma inteira. */
export type JobListener = (changed: Partial<JobLists>) => void;

/** Organizar pastas, corrigir capas, baixar de novo em 320 e traduzir letras, como em `GET /admin/jobs`. */
export function adminTasks({
  organizer,
  covers,
  upgrader,
  translator,
}: Pick<Deps, "organizer" | "covers" | "upgrader" | "translator">) {
  return [
    ...organizer.list().map((job) => ({ kind: "organize" as const, ...job })),
    ...covers.list().map((job) => ({ kind: "covers" as const, ...job })),
    ...upgrader.list().map((job) => ({ kind: "upgrade" as const, ...job })),
    ...translator.listJobs().map((job) => ({ kind: "translate" as const, ...job })),
  ].sort((a, b) => b.createdAt - a.createdAt);
}

/**
 * Avisa quem está conectado (WebSocket do app e do painel) quando alguma tarefa muda. As tarefas são
 * objetos alterados no lugar por cada fila, então em vez de instrumentar cada `job.done++` isto compara
 * as listas a cada [intervalMs], e só enquanto há alguém conectado. O estado fica no servidor: quem
 * conecta de novo (app reaberto, página recarregada) recebe tudo na primeira mensagem.
 */
export class JobEvents {
  private readonly listeners = new Set<JobListener>();
  private last: Partial<Record<JobList, string>> = {};
  private timer: ReturnType<typeof setInterval> | undefined;

  constructor(
    private readonly sources: Record<JobList, () => unknown[]>,
    private readonly intervalMs = 500,
  ) {}

  static fromDeps(deps: Omit<Deps, "events">, intervalMs?: number) {
    return new JobEvents(
      {
        downloads: () => deps.downloader.list(),
        transcodes: () => deps.transcoder.list(),
        lyrics: () => deps.lyrics.list(),
        tasks: () => adminTasks(deps),
        regroups: () => deps.regrouper.list(),
        analysis: () => deps.analyzer.list(),
      },
      intervalMs,
    );
  }

  snapshot(): JobLists {
    return Object.fromEntries(JOB_LISTS.map((list) => [list, this.sources[list]()])) as JobLists;
  }

  /** Chama [listener] já com todas as listas e depois a cada mudança. Devolve a função que cancela. */
  subscribe(listener: JobListener): () => void {
    listener(this.snapshot());
    this.listeners.add(listener);
    if (!this.timer) {
      this.last = Object.fromEntries(JOB_LISTS.map((list) => [list, JSON.stringify(this.sources[list]())]));
      this.timer = setInterval(() => this.tick(), this.intervalMs);
    }
    return () => {
      this.listeners.delete(listener);
      if (this.listeners.size === 0 && this.timer) {
        clearInterval(this.timer);
        this.timer = undefined;
      }
    };
  }

  /** Compara as listas agora (o timer faz isso sozinho; exposto para os testes). */
  tick() {
    const changed: Partial<JobLists> = {};
    for (const list of JOB_LISTS) {
      const value = this.sources[list]();
      const json = JSON.stringify(value);
      if (json !== this.last[list]) {
        this.last[list] = json;
        changed[list] = value;
      }
    }
    if (Object.keys(changed).length === 0) return;
    for (const listener of this.listeners) {
      try {
        listener(changed);
      } catch (error) {
        console.error("Falha ao avisar uma conexão:", error);
      }
    }
  }
}
