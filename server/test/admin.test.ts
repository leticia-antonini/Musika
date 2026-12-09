import { afterEach, beforeEach, expect, test } from "bun:test";
import { existsSync } from "node:fs";
import { join } from "node:path";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
const ORIGIN = "http://localhost";

beforeEach(async () => {
  env = await setup();
  await env.addUser("root", "admin");
  await env.addUser("ana", "user");
});
afterEach(() => env.cleanup());

const form = (fields: Record<string, string | Blob>, filename?: string) => {
  const fd = new FormData();
  for (const [k, v] of Object.entries(fields)) {
    if (v instanceof Blob) fd.append(k, v, filename);
    else fd.append(k, v);
  }
  return fd;
};

async function adminLogin(username: string) {
  const res = await env.app.request(`${ORIGIN}/admin/login`, {
    method: "POST",
    headers: { Origin: ORIGIN },
    body: form({ username, password: "senha-segura" }),
  });
  const cookie = res.headers.get("set-cookie")?.split(";")[0];
  return { res, cookie };
}

test("painel exige login", async () => {
  const res = await env.app.request(`${ORIGIN}/admin`);
  expect(res.status).toBe(303);
  expect(res.headers.get("location")).toBe("/admin/login");
});

test("conta sem papel admin não entra no painel", async () => {
  const { res, cookie } = await adminLogin("ana");
  expect(cookie).toBeUndefined();
  expect(res.headers.get("location")).toContain("/admin/login?err=");
});

test("admin entra, envia música e ela é indexada", async () => {
  const { cookie } = await adminLogin("root");
  expect(cookie).toStartWith("musika_admin=");
  const headers = { Origin: ORIGIN, Cookie: cookie as string };

  const dash = await env.app.request(`${ORIGIN}/admin`, { headers });
  expect(dash.status).toBe(200);
  expect(await dash.text()).toContain("músicas");

  const mk = await env.app.request(`${ORIGIN}/admin/library/folder`, {
    method: "POST",
    headers,
    body: form({ parent: "", name: "Novos" }),
  });
  expect(mk.status).toBe(303);

  const wav = new Blob([
    (await makeTaggedWav({ title: "Enviada", artist: "X", album: "Y" })) as Uint8Array<ArrayBuffer>,
  ]);
  const up = await env.app.request(`${ORIGIN}/admin/library/upload`, {
    method: "POST",
    headers,
    body: form({ folder: "Novos", files: wav }, "faixa.wav"),
  });
  expect(up.headers.get("location")).toContain("ok=");
  expect(existsSync(join(env.libraryDir, "Novos/faixa.wav"))).toBe(true);

  const list = await env.app.request(`${ORIGIN}/admin/tracks`, { headers });
  expect(await list.text()).toContain("Enviada");
});

test("formulário sem Origin do próprio host é recusado (CSRF)", async () => {
  const { cookie } = await adminLogin("root");
  const res = await env.app.request(`${ORIGIN}/admin/users`, {
    method: "POST",
    headers: { Origin: "https://evil.example", Cookie: cookie as string },
    body: form({ username: "intruso", password: "senha-segura", role: "admin" }),
  });
  expect(res.status).toBe(403);
});

test("não remove o último administrador", async () => {
  const { cookie } = await adminLogin("root");
  const res = await env.app.request(`${ORIGIN}/admin/users/1/delete`, {
    method: "POST",
    headers: { Origin: ORIGIN, Cookie: cookie as string },
  });
  expect(res.headers.get("location")).toContain("err=");
});

test("upload aceita .lrc e a página da música mostra a letra", async () => {
  const { cookie } = await adminLogin("root");
  const headers = { Origin: ORIGIN, Cookie: cookie as string };
  const wav = new Blob([(await makeTaggedWav({ title: "Com letra" })) as Uint8Array<ArrayBuffer>]);
  await env.app.request(`${ORIGIN}/admin/library/upload`, {
    method: "POST",
    headers,
    body: form({ folder: "A", files: wav }, "faixa.wav"),
  });
  const up = await env.app.request(`${ORIGIN}/admin/library/upload`, {
    method: "POST",
    headers,
    body: form({ folder: "A", files: new Blob(["[00:01.00]Linha cantada"]) }, "faixa.lrc"),
  });
  expect(up.headers.get("location")).toContain("ok=");
  expect(existsSync(join(env.libraryDir, "A/faixa.lrc"))).toBe(true);
  const page = await env.app.request(`${ORIGIN}/admin/tracks/1`, { headers });
  expect(await page.text()).toContain("Linha cantada");
});

test("downloads buscam no Deezer por nome e enfileiram o item escolhido", async () => {
  const searchEnv = await setup({
    deemixArl: "teste",
    searchApi: async (endpoint) =>
      endpoint === "album"
        ? { data: [{ id: 302127, title: "Discovery", artist: { name: "Daft Punk" }, nb_tracks: 14 }] }
        : { data: [] },
  });
  try {
    await searchEnv.addUser("root", "admin");
    const login = await searchEnv.app.request(`${ORIGIN}/admin/login`, {
      method: "POST",
      headers: { Origin: ORIGIN },
      body: form({ username: "root", password: "senha-segura" }),
    });
    const cookie = login.headers.get("set-cookie")?.split(";")[0] ?? "";

    const page = await searchEnv.app.request(`${ORIGIN}/admin/downloads?q=discovery&type=album`, {
      headers: { Cookie: cookie },
    });
    const html = await page.text();
    expect(html).toContain("Discovery");
    expect(html).toContain("Daft Punk · 14 faixas");
    expect(html).toContain('name="id" value="302127"');

    const post = await searchEnv.app.request(`${ORIGIN}/admin/downloads`, {
      method: "POST",
      headers: { Origin: ORIGIN, Cookie: cookie },
      body: form({ type: "album", id: "abc", title: "Discovery", bitrate: "320", q: "discovery", searchType: "album" }),
    });
    expect(post.status).toBe(303);
    const location = new URL(post.headers.get("location") ?? "", ORIGIN);
    expect(location.pathname).toBe("/admin/downloads");
    expect(location.searchParams.get("q")).toBe("discovery");
    expect(location.searchParams.get("type")).toBe("album");
    expect(location.searchParams.get("err")).toBe("Item do Deezer inválido.");
  } finally {
    searchEnv.cleanup();
  }
});
