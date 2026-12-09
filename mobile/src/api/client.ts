/** Erro de uma chamada à API, com a mensagem em português que o servidor manda em `{ error }`. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
    this.name = "ApiError";
  }
}

/** Falha de rede (servidor fora do ar, endereço errado, sem internet). */
export class NetworkError extends Error {
  constructor(cause: unknown) {
    super("Não foi possível falar com o servidor. Confira o endereço e a conexão.");
    this.name = "NetworkError";
    this.cause = cause;
  }
}

/**
 * Normaliza o endereço digitado no login: sem espaços, com esquema (http por padrão, comum em
 * servidores na rede local) e terminado em uma única barra.
 */
export function normalizeServerUrl(input: string): string {
  let url = input.trim();
  if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(url)) url = `http://${url}`;
  return `${url.replace(/\/+$/, "")}/`;
}

type Query = Record<string, string | number | boolean | null | undefined>;

export type RequestOptions = { query?: Query; body?: unknown; signal?: AbortSignal };

/** Cliente HTTP da API `/api/v1`, com o token de sessão. */
export class ApiClient {
  constructor(
    /** Endereço normalizado do servidor, terminado em `/`. */
    readonly serverUrl: string,
    readonly token: string | null,
    private readonly onUnauthorized?: () => void,
  ) {}

  get apiBase(): string {
    return `${this.serverUrl}api/v1/`;
  }

  /** Cabeçalhos para o que não passa por `request` (áudio, capas, downloads). */
  get authHeaders(): Record<string, string> {
    return this.token ? { Authorization: `Bearer ${this.token}` } : {};
  }

  url(path: string, query?: Query): string {
    const params = Object.entries(query ?? {})
      .filter(([, v]) => v !== undefined && v !== null)
      .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(String(v))}`);
    return `${this.apiBase}${path}${params.length ? `?${params.join("&")}` : ""}`;
  }

  async request<T>(method: string, path: string, options: RequestOptions = {}): Promise<T> {
    const headers: Record<string, string> = { Accept: "application/json", ...this.authHeaders };
    if (options.body !== undefined) headers["Content-Type"] = "application/json";
    let res: Response;
    try {
      res = await fetch(this.url(path, options.query), {
        method,
        headers,
        body: options.body === undefined ? undefined : JSON.stringify(options.body),
        signal: options.signal,
      });
    } catch (e) {
      if (options.signal?.aborted) throw e;
      throw new NetworkError(e);
    }
    if (res.status === 401 && this.token) this.onUnauthorized?.();
    if (!res.ok) throw new ApiError(res.status, await errorMessage(res));
    if (res.status === 204) return undefined as T;
    const text = await res.text();
    return (text ? JSON.parse(text) : undefined) as T;
  }

  get<T>(path: string, query?: Query, signal?: AbortSignal) {
    return this.request<T>("GET", path, { query, signal });
  }
}

async function errorMessage(res: Response): Promise<string> {
  try {
    const body = (await res.json()) as { error?: unknown };
    if (typeof body?.error === "string" && body.error) return body.error;
  } catch {
    // corpo sem JSON
  }
  if (res.status === 401) return "Sessão expirada. Entre de novo.";
  if (res.status === 404) return "Não encontrado.";
  return `Erro ${res.status} do servidor.`;
}

/** Mensagem para mostrar ao usuário a partir de qualquer erro. */
export function errorText(e: unknown): string {
  if (e instanceof ApiError || e instanceof NetworkError) return e.message;
  return "Algo deu errado. Tente de novo.";
}
