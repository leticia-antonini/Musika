/** Um computador remoto (Ollama, analisador) que não respondeu. */
export class WorkerOfflineError extends Error {}

interface Worker<A> {
  api: A;
  busy: boolean;
  /** Não respondeu: fica de lado até esse horário (ms), enquanto houver outro computador. */
  offlineUntil: number;
}

/**
 * Vários computadores que fazem o mesmo trabalho, um pedido por vez cada. `run` usa o primeiro livre;
 * um que não responde ([WorkerOfflineError]) fica de lado por um minuto e o pedido vai para outro.
 * Só falha quando nenhum respondeu.
 */
export class WorkerPool<A> {
  private readonly workers: Worker<A>[];
  private waiting: (() => void)[] = [];

  constructor(
    apis: A[],
    private readonly offlineMessage: string,
  ) {
    this.workers = apis.map((api) => ({ api, busy: false, offlineUntil: 0 }));
  }

  get size() {
    return this.workers.length;
  }

  async run<T>(fn: (api: A) => Promise<T>): Promise<T> {
    const tried = new Set<Worker<A>>();
    let lastError: WorkerOfflineError | undefined;
    for (;;) {
      const now = Date.now();
      const untried = this.workers.filter((w) => !tried.has(w));
      if (untried.length === 0) throw lastError ?? new WorkerOfflineError(this.offlineMessage);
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
        if (!(error instanceof WorkerOfflineError)) throw error;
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
}
