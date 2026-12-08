import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { renameSync } from "node:fs";
import { join } from "node:path";
import { LoginLimiter } from "../src/auth/ratelimit.ts";
import { createSession, resolveSession } from "../src/auth/sessions.ts";
import type { TrackDto } from "../src/library/catalog.ts";
import { ScanAbortedError } from "../src/library/library.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
let token: string;

beforeEach(async () => {
  env = await setup();
  await env.writeFile("Banda/Disco/01.wav", await makeTaggedWav({ title: "Um", artist: "Banda", album: "Disco" }));
  await env.writeFile("Banda/Disco/02.wav", await makeTaggedWav({ title: "Dois", artist: "Banda", album: "Disco" }));
  await env.library.scan();
  await env.addUser("ana");
  token = await env.login("ana");
});
afterEach(() => env.cleanup());

const trackCount = () => (env.db.query("SELECT COUNT(*) AS n FROM tracks").get() as { n: number }).n;

describe("varredura com a biblioteca indisponível", () => {
  test("pasta de músicas sumida não apaga faixas nem favoritos", async () => {
    const [track] = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    expect((await env.api(token, `/favorites/${track?.id}`, { method: "PUT" })).status).toBe(204);

    renameSync(env.libraryDir, `${env.libraryDir}-desmontada`);
    await expect(env.library.scan()).rejects.toBeInstanceOf(ScanAbortedError);
    expect(trackCount()).toBe(2);
    expect(env.library.lastScanError?.message).toContain("cancelada");

    renameSync(`${env.libraryDir}-desmontada`, env.libraryDir);
    await env.library.scan();
    expect(env.library.lastScanError).toBeNull();
    expect(await (await env.api(token, "/favorites/ids")).json()).toEqual([track?.id]);
  });

  test("pasta de músicas vazia (volume não montado) não apaga faixas", async () => {
    renameSync(join(env.libraryDir, "Banda"), join(env.libraryDir, "..", "Banda-fora"));
    await expect(env.library.scan()).rejects.toBeInstanceOf(ScanAbortedError);
    expect(trackCount()).toBe(2);
  });

  test("subpasta ilegível cancela a varredura", async () => {
    if (process.getuid?.() === 0) return; // root lê tudo, chmod não impede
    const { chmodSync } = await import("node:fs");
    const dir = join(env.libraryDir, "Banda");
    chmodSync(dir, 0o000);
    try {
      await expect(env.library.scan()).rejects.toBeInstanceOf(ScanAbortedError);
      expect(trackCount()).toBe(2);
    } finally {
      chmodSync(dir, 0o755);
    }
  });
});

describe("arquivos que sumiram do disco", () => {
  test("stream responde 404, com e sem Range", async () => {
    const [track] = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    await Bun.file(join(env.libraryDir, track?.path as string)).delete();
    expect((await env.api(token, `/tracks/${track?.id}/stream`)).status).toBe(404);
    const ranged = await env.api(token, `/tracks/${track?.id}/stream`, { headers: { Range: "bytes=0-" } });
    expect(ranged.status).toBe(404);
  });

  test("capa inexistente responde 404", async () => {
    expect((await env.api(token, `/covers/${"a".repeat(40)}.jpg`)).status).toBe(404);
  });
});

describe("limite de tentativas de login", () => {
  const login = (password: string, ip = "10.0.0.1") =>
    env.app.request(
      "/api/v1/auth/login",
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ username: "ana", password }),
      },
      { ip },
    );

  test("bloqueia depois de 10 senhas erradas, mesmo com a senha certa", async () => {
    for (let i = 0; i < 10; i++) expect((await login("errada-123")).status).toBe(401);
    const blocked = await login("senha-segura");
    expect(blocked.status).toBe(429);
    expect(Number(blocked.headers.get("retry-after"))).toBeGreaterThan(0);
    // Outro IP continua podendo entrar.
    expect((await login("senha-segura", "10.0.0.2")).status).toBe(200);
  });

  test("login certo zera as falhas daquele usuário", async () => {
    for (let i = 0; i < 9; i++) await login("errada-123");
    expect((await login("senha-segura")).status).toBe(200);
    for (let i = 0; i < 9; i++) expect((await login("errada-123")).status).toBe(401);
  });

  test("libera de novo quando a janela expira; limite por IP soma usuários", () => {
    let now = 0;
    const limiter = new LoginLimiter({ windowMs: 1000, perUser: 2, perIp: 3 }, () => now);
    limiter.fail("ip", "a");
    limiter.fail("ip", "a");
    expect(limiter.retryAfter("ip", "a")).toBe(1);
    expect(limiter.retryAfter("ip", "b")).toBe(0);
    limiter.fail("ip", "b");
    expect(limiter.retryAfter("ip", "c")).toBe(1);
    now = 1000;
    expect(limiter.retryAfter("ip", "a")).toBe(0);
  });
});

describe("sessões", () => {
  test("uso seguido não grava no banco a cada requisição", () => {
    const user = env.db.query("SELECT id FROM users WHERE username = 'ana'").get() as { id: number };
    env.db.query("DELETE FROM sessions").run();
    const t = createSession(env.db, user.id, "api");
    const lastUsed = () => (env.db.query("SELECT last_used_at AS v FROM sessions").get() as { v: number }).v;
    env.db.query("UPDATE sessions SET last_used_at = 1000").run();
    expect(resolveSession(env.db, t, "api")?.id).toBe(user.id);
    const touched = lastUsed();
    expect(touched).toBeGreaterThan(1000);
    expect(resolveSession(env.db, t, "api")?.id).toBe(user.id);
    expect(lastUsed()).toBe(touched);
  });
});
