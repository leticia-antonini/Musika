import type { Server, ServerWebSocket, WebSocketHandler } from "bun";
import type { Context } from "hono";
import type { AppEnv } from "./http.ts";

/** Dados de cada conexão: [start] começa a mandar mensagens e devolve como parar. */
export interface WsData {
  start: (send: (message: string) => void) => () => void;
  stop?: () => void;
}

export type MusikaServer = Server<WsData>;

/** Handlers do `Bun.serve`: cada rota que aceita WebSocket diz em `start` o que mandar. */
export const websocketHandlers: WebSocketHandler<WsData> = {
  open(ws: ServerWebSocket<WsData>) {
    ws.data.stop = ws.data.start((message) => ws.send(message));
  },
  message() {},
  close(ws: ServerWebSocket<WsData>) {
    ws.data.stop?.();
  },
};

/** Troca a requisição (já autenticada pelas rotas) por um WebSocket. */
export function upgradeWebSocket(c: Context<AppEnv>, start: WsData["start"]): Response {
  if (c.req.header("upgrade")?.toLowerCase() !== "websocket") return c.json({ error: "Use um WebSocket." }, 426);
  const server = c.env?.server;
  if (!server?.upgrade(c.req.raw, { data: { start } })) return c.json({ error: "WebSocket indisponível." }, 400);
  // Depois do upgrade o Bun ignora a resposta; o Hono só precisa de uma.
  return new Response(null);
}
