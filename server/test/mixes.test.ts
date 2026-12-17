import { afterEach, describe, expect, test } from "bun:test";
import { saveFeatures } from "../src/library/analyze.ts";
import { insertPlay } from "../src/listening/history.ts";
import { Mixes, topRange } from "../src/smart/mixes.ts";
import { fakeFeatures, makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

// Quinta-feira, 17/12/2026, 9h em Brasília (UTC-3).
const NOW = Date.UTC(2026, 11, 17, 12);
const BRT = -180;

test("períodos de ontem e da semana passada no fuso do aparelho", () => {
  expect(topRange("day", NOW, BRT)).toEqual({
    from: Date.UTC(2026, 11, 16, 3),
    to: Date.UTC(2026, 11, 17, 3),
    utcOffset: BRT,
  });
  expect(topRange("week", NOW, BRT)).toEqual({
    from: Date.UTC(2026, 11, 7, 3),
    to: Date.UTC(2026, 11, 14, 3),
    utcOffset: BRT,
  });
});

describe("mixes automáticos", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  /** 10 calmas (C0..C9) e 3 pesadas (P0..P2), de artistas variados. */
  async function library() {
    env = await setup();
    const titles = [...Array.from({ length: 10 }, (_, i) => `C${i}`), "P0", "P1", "P2"];
    for (const [i, title] of titles.entries()) {
      await env.writeFile(`A${i}/${title}.wav`, await makeTaggedWav({ title, artist: `Artista ${i}`, album: title }));
    }
    await env.library.scan();
    const ids = new Map(
      (env.db.query("SELECT id, title FROM tracks").all() as { id: number; title: string }[]).map((t) => [
        t.title,
        t.id,
      ]),
    );
    for (const title of titles) {
      const calm = title.startsWith("C");
      saveFeatures(
        env.db,
        ids.get(title) as number,
        fakeFeatures(0, {
          relaxed: calm ? 0.9 : 0.05,
          aggressive: calm ? 0.05 : 0.9,
          party: 0.1,
          happy: 0.2,
          sad: 0.2,
          embedding: Float32Array.from(calm ? [1, 0] : [0, 1]),
        }),
      );
    }
    env.analyzer.revision++;
    const userId = (await env.addUser("ana")).id;
    const play = (title: string, at: number) =>
      insertPlay(env.db, userId, {
        trackId: ids.get(title) as number,
        playedAt: at,
        title,
        artist: "x",
        album: "X",
        duration: 1,
        source: "musika",
      });
    return { userId, play, id: (t: string) => ids.get(t) as number };
  }

  test("humores seguem a análise e só aparecem com músicas suficientes", async () => {
    const { userId } = await library();
    const mixes = new Mixes(env.db, env.features);
    const list = mixes.list(userId, { utcOffset: BRT, now: NOW });
    expect(list.map((m) => m.key)).toEqual(["mood-calm"]);
    const calm = mixes.get(userId, "mood-calm", { utcOffset: BRT, now: NOW });
    expect(calm?.tracks.every((t) => t.title.startsWith("C"))).toBe(true);
    expect(calm?.trackCount).toBe(10);
    // Mesma ordem no mesmo dia; as escondidas não entram.
    const again = mixes.get(userId, "mood-calm", { utcOffset: BRT, now: NOW + 3600_000 });
    expect(again?.tracks.map((t) => t.id)).toEqual(calm?.tracks.map((t) => t.id) as number[]);
    const hidden = mixes.get(userId, "mood-calm", { utcOffset: BRT, now: NOW, hidden: (p) => p.startsWith("A0/") });
    expect(hidden?.trackCount).toBe(9);
    expect(mixes.get(userId, "mood-intense", { utcOffset: BRT, now: NOW })).toBeNull();
  });

  test("Seu dia traz as mais ouvidas de ontem e completa com parecidas", async () => {
    const { userId, play, id } = await library();
    const yesterday = Date.UTC(2026, 11, 16, 15);
    play("P0", yesterday);
    play("P0", yesterday + 60_000);
    play("C1", yesterday + 120_000);
    play("C2", NOW - 60_000); // hoje: fica de fora
    const mixes = new Mixes(env.db, env.features);
    const day = mixes.get(userId, "day", { utcOffset: BRT, now: NOW });
    expect(day?.tracks.slice(0, 2).map((t) => t.id)).toEqual([id("P0"), id("C1")]);
    expect(day?.trackCount).toBe(10);
    expect(mixes.get(userId, "week", { utcOffset: BRT, now: NOW })?.trackCount).toBe(0);
    expect(mixes.list(userId, { utcOffset: BRT, now: NOW }).map((m) => m.key)).toEqual(["day", "mood-calm"]);
  });

  test("rotas: lista, detalhe e salvar como playlist", async () => {
    const { play } = await library();
    const token = await env.login("ana");
    const yesterday = new Date(Date.now() - 86_400_000);
    play("C3", yesterday.getTime());
    const list = await env.api(token, "/smart/mixes?utcOffset=0");
    expect(list.status).toBe(200);
    expect(((await list.json()) as { key: string }[]).map((m) => m.key)).toContain("mood-calm");
    expect((await env.api(token, "/smart/mixes/nada")).status).toBe(404);
    const saved = await env.api(token, "/smart/mixes/day/save?utcOffset=0", { method: "POST" });
    expect(saved.status).toBe(201);
    const playlist = (await saved.json()) as { name: string; tracks: { title: string }[] };
    const d = yesterday.toISOString().slice(0, 10).split("-").reverse().join("/");
    expect(playlist.name).toBe(`Seu dia · ${d}`);
    expect(playlist.tracks[0]?.title).toBe("C3");
  });
});
