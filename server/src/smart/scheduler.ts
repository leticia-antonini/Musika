import type { DB } from "../db/index.ts";

/**
 * Tarefas periódicas das funções inteligentes, conferidas de hora em hora. A última execução de cada
 * uma fica em `smart_state`, então um reinício não repete nem pula a semana. O horário é o do fuso do
 * servidor (`TZ` do container).
 */

export interface ScheduledTask {
  key: string;
  /** Instante (ms) da última vez em que a tarefa deveria ter rodado até `now`. */
  lastSlot: (now: Date) => number;
  run: () => Promise<unknown> | unknown;
}

/** A segunda-feira mais recente às `hour` horas (hora local) até `now`. */
export function weeklySlot(hour: number, weekday = 1) {
  return (now: Date) => {
    const slot = new Date(now);
    slot.setHours(hour, 0, 0, 0);
    slot.setDate(slot.getDate() - ((slot.getDay() - weekday + 7) % 7));
    if (slot.getTime() > now.getTime()) slot.setDate(slot.getDate() - 7);
    return slot.getTime();
  };
}

/** Todo dia às `hour` horas (hora local). */
export function dailySlot(hour: number) {
  return (now: Date) => {
    const slot = new Date(now);
    slot.setHours(hour, 0, 0, 0);
    if (slot.getTime() > now.getTime()) slot.setDate(slot.getDate() - 1);
    return slot.getTime();
  };
}

export class Scheduler {
  private timer: ReturnType<typeof setInterval> | null = null;
  private running = false;

  constructor(
    private readonly db: DB,
    private readonly tasks: ScheduledTask[],
    private readonly clock: () => number = Date.now,
  ) {}

  start(intervalMs = 3600_000) {
    void this.tick();
    this.timer = setInterval(() => void this.tick(), intervalMs);
  }

  stop() {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
  }

  /**
   * Roda as tarefas cujo horário passou desde a última execução. Na primeira vez que o servidor vê
   * uma tarefa, só marca o horário: ela roda no próximo, em vez de logo depois de instalar.
   */
  async tick() {
    if (this.running) return;
    this.running = true;
    try {
      const now = this.clock();
      for (const task of this.tasks) {
        const slot = task.lastSlot(new Date(now));
        const last = this.db
          .query<{ value: number }, { key: string }>("SELECT value FROM smart_state WHERE key = $key")
          .get({ key: task.key })?.value;
        if (last !== undefined && last >= slot) continue;
        this.db
          .query("INSERT INTO smart_state (key, value) VALUES ($key, $now) ON CONFLICT(key) DO UPDATE SET value = $now")
          .run({ key: task.key, now });
        if (last === undefined) continue;
        try {
          await task.run();
        } catch (error) {
          console.error(`Tarefa agendada ${task.key}:`, error);
        }
      }
    } finally {
      this.running = false;
    }
  }
}
