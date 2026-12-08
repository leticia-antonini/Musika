import type { Context } from "hono";
import type { AppEnv } from "../http.ts";

interface Bucket {
  count: number;
  resetAt: number;
}

export interface LoginLimiterOptions {
  windowMs: number;
  /** Falhas permitidas para o mesmo usuário vindo do mesmo IP. */
  perUser: number;
  /** Falhas permitidas para um IP, somando todos os usuários. */
  perIp: number;
}

const DEFAULTS: LoginLimiterOptions = { windowMs: 15 * 60_000, perUser: 10, perIp: 50 };

/**
 * Limita tentativas de login erradas, em memória. Quem passa do limite é recusado sem nem
 * conferir a senha, o que também evita gastar CPU com o hash a cada tentativa.
 */
export class LoginLimiter {
  private readonly buckets = new Map<string, Bucket>();
  private readonly opts: LoginLimiterOptions;

  constructor(
    opts: Partial<LoginLimiterOptions> = {},
    private readonly now: () => number = Date.now,
  ) {
    this.opts = { ...DEFAULTS, ...opts };
  }

  /** Segundos até poder tentar de novo, ou 0 se a tentativa está liberada. */
  retryAfter(ip: string, username: string): number {
    const now = this.now();
    let wait = 0;
    for (const [key, limit] of this.keys(ip, username)) {
      const b = this.buckets.get(key);
      if (b && b.resetAt > now && b.count >= limit) wait = Math.max(wait, Math.ceil((b.resetAt - now) / 1000));
    }
    return wait;
  }

  fail(ip: string, username: string) {
    const now = this.now();
    if (this.buckets.size > 10_000) this.prune(now);
    for (const [key] of this.keys(ip, username)) {
      const b = this.buckets.get(key);
      if (!b || b.resetAt <= now) this.buckets.set(key, { count: 1, resetAt: now + this.opts.windowMs });
      else b.count++;
    }
  }

  succeed(ip: string, username: string) {
    this.buckets.delete(this.userKey(ip, username));
  }

  private userKey(ip: string, username: string) {
    return `u:${ip}:${username.toLowerCase()}`;
  }

  private keys(ip: string, username: string): [string, number][] {
    return [
      [this.userKey(ip, username), this.opts.perUser],
      [`ip:${ip}`, this.opts.perIp],
    ];
  }

  private prune(now: number) {
    for (const [key, b] of this.buckets) if (b.resetAt <= now) this.buckets.delete(key);
  }
}

/**
 * IP do cliente. Com MUSIKA_TRUST_PROXY, usa o último endereço de X-Forwarded-For
 * (o que o proxy reverso acrescentou); sem isso, o IP da conexão.
 */
export function clientIp(c: Context<AppEnv>, trustProxy: boolean): string {
  if (trustProxy) {
    const last = c.req.header("x-forwarded-for")?.split(",").at(-1)?.trim();
    if (last) return last;
  }
  return c.env?.ip ?? "desconhecido";
}

export function tooManyAttempts(seconds: number): string {
  const minutes = Math.ceil(seconds / 60);
  return `Muitas tentativas de login. Tente de novo em ${minutes} minuto${minutes === 1 ? "" : "s"}.`;
}
