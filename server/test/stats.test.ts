import { afterEach, expect, test } from "bun:test";
import type { LibraryOverview } from "../src/library/stats.ts";
import type { TranslateApi } from "../src/library/translate.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
afterEach(() => env.cleanup());

test("conta letras, traduções, capas, qualidade e formatos", async () => {
  const api: TranslateApi = async (lines) => ({
    sourceLanguage: lines[0]?.startsWith("Olá") ? "PT" : "EN",
    texts: lines.map((t) => `PT:${t}`),
  });
  env = await setup({ translateApi: api });
  for (const n of ["01", "02", "03", "04"]) {
    await env.writeFile(`Banda/${n}.wav`, await makeTaggedWav({ title: n, artist: "Banda", album: "Disco" }));
  }
  await env.writeFile("Banda/01.lrc", new TextEncoder().encode("[00:01.00]Hello"));
  await env.writeFile("Banda/02.LRC", new TextEncoder().encode("Olá\nMundo"));
  await env.writeFile("Banda/03.lrc", new TextEncoder().encode("[00:01.00]Bye"));
  await env.writeFile("Banda/04.lrc", new TextEncoder().encode("[ar:Só metadados]"));
  await env.library.scan();
  await env.addUser("adm", "admin");
  const token = await env.login("adm");

  const overview = async () => (await (await env.api(token, "/admin/stats")).json()) as LibraryOverview;
  expect((await overview()).lyrics).toEqual({
    with: 3,
    synced: 2,
    without: 1,
    translated: 0,
    portuguese: 0,
    untranslated: 3,
  });

  env.translator.start();
  await env.translator.idle();
  const after = await overview();
  expect(after.lyrics).toMatchObject({ translated: 2, portuguese: 1, untranslated: 0 });
  expect(after).toMatchObject({ tracks: 4, withoutCover: 4, formats: [{ format: "WAV", count: 4 }] });
  expect(after.lowQuality).toBe(env.upgrader.candidates("").length);

  // Letra alterada: a tradução antiga não vale mais.
  await Bun.sleep(5);
  await env.writeFile("Banda/01.lrc", new TextEncoder().encode("[00:01.00]Hello again"));
  expect((await overview()).lyrics).toMatchObject({ translated: 1, untranslated: 1 });

  // Só admin.
  await env.addUser("ana");
  expect((await env.api(await env.login("ana"), "/admin/stats")).status).toBe(403);
});
