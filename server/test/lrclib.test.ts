import { afterEach, describe, expect, test } from "bun:test";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import type { LrclibApi, LyricsJob } from "../src/library/lrclib.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
afterEach(() => env.cleanup());

const SYNCED = "[00:01.00]Primeira linha\n[00:02.50]Segunda linha";

/** LRCLIB falso: responde pelo título da faixa e guarda as chamadas. */
function fakeLrclib(calls: string[]): LrclibApi {
  return async (endpoint, params) => {
    calls.push(`${endpoint}:${params.track_name}:${params.artist_name}`);
    const title = params.track_name;
    if (endpoint === "get") {
      if (title === "Com letra") return { syncedLyrics: SYNCED, plainLyrics: "Primeira linha" };
      if (title === "Instrumental") return { instrumental: true, plainLyrics: null, syncedLyrics: null };
      return null;
    }
    if (title === "Só na busca") {
      return [
        { duration: 300, syncedLyrics: "[00:01.00]Outra versão" },
        { duration: 1, plainLyrics: "Letra simples" },
      ];
    }
    if (title === "Quebrada") throw new Error("O LRCLIB respondeu 500.");
    return [];
  };
}

async function start(api: LrclibApi | null) {
  env = await setup({ lrclibApi: api });
  const titles = ["Com letra", "Só na busca", "Instrumental", "Nada", "Já tem"];
  for (const [i, title] of titles.entries()) {
    await env.writeFile(`Ana/Disco/0${i + 1}.wav`, await makeTaggedWav({ title, artist: "Ana/Bia", album: "Disco" }));
  }
  await env.writeFile("Ana/Disco/05.lrc", new TextEncoder().encode("[00:00.00]Minha letra\n"));
  await env.writeFile("Outra/01.wav", await makeTaggedWav({ title: "Quebrada", artist: "Cris", album: "Outra" }));
  await env.library.scan();
  await env.addUser("admin", "admin");
  await env.addUser("ana");
}

const lrc = (rel: string) => join(env.libraryDir, rel);

describe("letras do LRCLIB", () => {
  test("busca as letras que faltam numa pasta e grava .lrc ao lado da música", async () => {
    const calls: string[] = [];
    await start(fakeLrclib(calls));
    const job = env.lyrics.fetchMissing("Ana");
    await env.lyrics.idle();

    expect(job).toMatchObject({ status: "completed", total: 4, done: 4, found: 2, notFound: 2, failed: 0 });
    expect(readFileSync(lrc("Ana/Disco/01.lrc"), "utf8")).toBe(`${SYNCED}\n`);
    // Na busca, só vale o resultado com duração próxima da faixa (1 s).
    expect(readFileSync(lrc("Ana/Disco/02.lrc"), "utf8")).toBe("Letra simples\n");
    expect(existsSync(lrc("Ana/Disco/03.lrc"))).toBe(false);
    expect(existsSync(lrc("Ana/Disco/04.lrc"))).toBe(false);
    expect(readFileSync(lrc("Ana/Disco/05.lrc"), "utf8")).toBe("[00:00.00]Minha letra\n");
    // Usa o primeiro artista; instrumental não cai na busca; a outra pasta fica de fora.
    expect(calls).toContain("get:Com letra:Ana");
    expect(calls).not.toContain("search:Instrumental:Ana");
    expect(calls.some((c) => c.includes("Quebrada"))).toBe(false);
  });

  test("erro numa faixa não para a busca da biblioteca", async () => {
    await start(fakeLrclib([]));
    const job = env.lyrics.fetchMissing("");
    await env.lyrics.idle();
    expect(job.status).toBe("completed_with_errors");
    expect(job.failed).toBe(1);
    expect(job.found).toBe(2);
    expect(job.error).toContain("Quebrada");
  });

  test("API: só admin, e a letra encontrada sai em /tracks/:id/lyrics", async () => {
    await start(fakeLrclib([]));
    const user = await env.login("ana");
    expect((await env.api(user, "/lyrics/jobs", { method: "POST", body: "{}" })).status).toBe(403);
    expect((await env.api(user, "/lyrics/jobs")).status).toBe(403);

    const admin = await env.login("admin");
    const res = await env.api(admin, "/lyrics/jobs", { method: "POST", body: JSON.stringify({ path: "Ana/Disco" }) });
    expect(res.status).toBe(202);
    const job = (await res.json()) as LyricsJob;
    await env.lyrics.idle();
    const after = (await (await env.api(admin, `/lyrics/jobs/${job.id}`)).json()) as LyricsJob;
    expect(after.found).toBe(2);

    const tracks = (await (await env.api(admin, "/tracks")).json()) as { id: number; title: string }[];
    const id = tracks.find((t) => t.title === "Com letra")?.id;
    const lyrics = (await (await env.api(admin, `/tracks/${id}/lyrics`)).json()) as { synced: boolean };
    expect(lyrics.synced).toBe(true);
  });

  test("sem LRCLIB configurado a API responde 503", async () => {
    await start(null);
    const admin = await env.login("admin");
    expect((await env.api(admin, "/lyrics/jobs", { method: "POST", body: "{}" })).status).toBe(503);
  });
});
