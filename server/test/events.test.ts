import { afterEach, expect, test } from "bun:test";
import type { TranslateApi } from "../src/library/translate.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

const ORIGIN = "http://localhost";
let env: TestEnv;
let stop = () => {};
afterEach(() => {
  stop();
  env.cleanup();
});

/** Tradutor que só responde quando o teste libera. */
function gatedTranslator() {
  let release = () => {};
  const gate = new Promise<void>((resolve) => {
    release = resolve;
  });
  const api: TranslateApi = async (lines) => {
    await gate;
    return { sourceLanguage: "EN", texts: lines.map((t) => `PT:${t}`) };
  };
  return { api, release };
}

/** Conecta e junta as mensagens; `next(pred)` espera a primeira que satisfaz [pred]. */
function connect(url: string, headers: Record<string, string>) {
  const ws = new WebSocket(url, { headers } as never);
  const messages: Record<string, unknown>[] = [];
  const waiters: { pred: (m: Record<string, unknown>) => boolean; resolve: (m: Record<string, unknown>) => void }[] =
    [];
  ws.onmessage = (e) => {
    const m = JSON.parse(String(e.data));
    messages.push(m);
    for (const w of [...waiters]) {
      if (w.pred(m)) {
        waiters.splice(waiters.indexOf(w), 1);
        w.resolve(m);
      }
    }
  };
  const next = (pred: (m: Record<string, unknown>) => boolean = () => true) =>
    new Promise<Record<string, unknown>>((resolve, reject) => {
      const found = messages.find(pred);
      if (found) {
        messages.splice(messages.indexOf(found), 1);
        return resolve(found);
      }
      waiters.push({ pred, resolve });
      setTimeout(() => reject(new Error("Nenhuma mensagem esperada chegou.")), 3000);
    });
  return { ws, next };
}

async function prepare() {
  const gated = gatedTranslator();
  env = await setup({ translateApi: gated.api });
  await env.writeFile("Banda/01.wav", await makeTaggedWav({ title: "Um", artist: "Banda", album: "Disco" }));
  await env.writeFile("Banda/01.lrc", new TextEncoder().encode("[00:01.00]Hello"));
  await env.library.scan();
  await env.addUser("root", "admin");
  await env.addUser("ana", "user");
  const server = env.serve();
  stop = server.stop;
  return { ...gated, url: server.url };
}

type Task = { kind: string; status: string; done: number; total: number };

test("app: tudo na 1ª mensagem, depois só o que muda, e o estado continua ao reconectar", async () => {
  const { url, release } = await prepare();
  const token = await env.login("root");
  const headers = { Authorization: `Bearer ${token}` };
  const wsUrl = `${url.replace("http", "ws")}/api/v1/events`;

  const first = connect(wsUrl, headers);
  expect(await first.next()).toEqual({
    downloads: [],
    transcodes: [],
    lyrics: [],
    tasks: [],
    regroups: [],
    analysis: [],
  });

  env.translator.start("");
  const running = await first.next((m) => (m.tasks as Task[] | undefined)?.[0]?.status === "running");
  expect(Object.keys(running)).toEqual(["tasks"]);
  expect((running.tasks as Task[])[0]).toMatchObject({ kind: "translate", total: 1, done: 0 });

  // Fechar e abrir de novo (app reaberto) não perde a tarefa nem o progresso.
  first.ws.close();
  const again = connect(wsUrl, headers);
  expect(((await again.next()).tasks as Task[])[0]).toMatchObject({ kind: "translate", status: "running" });

  release();
  const done = await again.next((m) => (m.tasks as Task[] | undefined)?.[0]?.status === "completed");
  expect((done.tasks as Task[])[0]).toMatchObject({ done: 1, total: 1 });
  again.ws.close();
});

test("app: só admin, e só com token", async () => {
  await prepare();
  const ana = await env.login("ana");
  expect((await env.api(ana, "/events")).status).toBe(403);
  expect((await env.app.request("/api/v1/events")).status).toBe(401);
});

test("painel: manda o HTML das tarefas da página e redesenha quando mudam", async () => {
  const { url, release } = await prepare();
  const login = await env.app.request(`${ORIGIN}/admin/login`, {
    method: "POST",
    headers: { Origin: ORIGIN },
    body: new URLSearchParams({ username: "root", password: "senha-segura" }),
  });
  const cookie = login.headers.get("set-cookie")?.split(";")[0] as string;
  const page = await env.app.request(`${ORIGIN}/admin/library`, { headers: { Cookie: cookie } });
  expect(await page.text()).toContain('data-live="view=library&amp;path="');

  // Outro site não abre o WebSocket com o cookie de quem está logado.
  const evil = await env.app.request(`${ORIGIN}/admin/events?view=library`, {
    headers: { Cookie: cookie, Origin: "https://outro.site", Upgrade: "websocket" },
  });
  expect(evil.status).toBe(403);

  const live = connect(`${url.replace("http", "ws")}/admin/events?view=library&path=`, {
    Cookie: cookie,
    Origin: url,
  });
  expect(await live.next()).toEqual({ html: "" });
  env.translator.start("");
  const running = (await live.next((m) => String(m.html).includes("Traduzindo"))).html as string;
  expect(running).toContain("Tradução das letras");
  expect(running).toContain('<progress max="1" value="0"');
  release();
  expect((await live.next((m) => String(m.html).includes("Concluída"))).html).toContain("1/1 música(s)");
  live.ws.close();
});
