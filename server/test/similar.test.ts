import { afterEach, describe, expect, test } from "bun:test";
import { saveFeatures } from "../src/library/analyze.ts";
import { insertPlay } from "../src/listening/history.ts";
import { similarTracks } from "../src/smart/similar.ts";
import { fakeFeatures, makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

/** Gerador determinístico para os sorteios. */
function seeded(seed = 1) {
  let s = seed;
  return () => {
    s = (s * 16807) % 2147483647;
    return s / 2147483647;
  };
}

describe("músicas parecidas (rádio local)", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  /** Faixas de rock (embedding num sentido) e de bossa (no outro), de vários artistas. */
  async function library() {
    env = await setup();
    const tracks: [string, string, "rock" | "bossa"][] = [
      ["R1", "Banda A", "rock"],
      ["R2", "Banda A", "rock"],
      ["R3", "Banda A", "rock"],
      ["R4", "Banda B", "rock"],
      ["R5", "Banda C", "rock"],
      ["B1", "Tom", "bossa"],
      ["B2", "João", "bossa"],
      ["B3", "Elis", "bossa"],
    ];
    for (const [i, [title, artist]] of tracks.entries()) {
      await env.writeFile(`${artist}/${i}.wav`, await makeTaggedWav({ title, artist, album: "X" }));
    }
    await env.library.scan();
    const ids = new Map(
      (env.db.query("SELECT id, title FROM tracks").all() as { id: number; title: string }[]).map((t) => [
        t.title,
        t.id,
      ]),
    );
    for (const [title, , style] of tracks) {
      const jitter = Number(title.slice(1)) / 100;
      const embedding = style === "rock" ? [1, jitter, 0, 0] : [0, 0, 1, jitter];
      saveFeatures(
        env.db,
        ids.get(title) as number,
        fakeFeatures(0, {
          embedding: Float32Array.from(embedding),
          aggressive: style === "rock" ? 0.9 : 0.05,
          relaxed: style === "rock" ? 0.1 : 0.9,
        }),
      );
    }
    env.analyzer.revision++;
    const userId = (await env.addUser("ana")).id;
    return { ids, userId, id: (t: string) => ids.get(t) as number };
  }

  test("o som das sementes manda, com no máximo 2 por artista", async () => {
    const { userId, id } = await library();
    const got = similarTracks(env.db, featuresOf(env), userId, {
      seeds: [id("R1")],
      limit: 4,
      random: seeded(),
    });
    const titles = got.map((g) => titleOf(env, g));
    expect(titles).toHaveLength(4);
    // As 4 primeiras são as de rock que sobram: R2/R3 (no máximo uma da Banda A seguida), R4, R5.
    expect(titles.filter((t) => t.startsWith("R")).length).toBeGreaterThanOrEqual(3);
    expect(titles).not.toContain("R1");
    const bandaA = titles.filter((t) => ["R2", "R3"].includes(t));
    expect(bandaA.length).toBeLessThanOrEqual(2);
  });

  test("pulos afastam a música", async () => {
    const { userId, id } = await library();
    const now = Date.now();
    for (let i = 0; i < 3; i++) {
      env.db.run(`INSERT INTO skips (user_id, track_id, skipped_at) VALUES (${userId}, ${id("R4")}, ${now - i})`);
    }
    const got = similarTracks(env.db, featuresOf(env), userId, {
      seeds: [id("R1"), id("R2"), id("R3")],
      limit: 1,
      random: () => 0,
    });
    expect(titleOf(env, got[0] as number)).toBe("R5");
  });

  test("sem análise, vale o que foi ouvido junto", async () => {
    const { userId, id } = await library();
    env.db.run("DELETE FROM track_features");
    env.analyzer.revision++;
    const now = Date.now() - 10 * 3600_000;
    const play = (title: string, at: number) =>
      insertPlay(env.db, userId, {
        trackId: id(title),
        playedAt: at,
        title,
        artist: "x",
        album: "X",
        duration: 1,
        source: "musika",
      });
    play("R1", now);
    play("B2", now + 60_000);
    play("B2", now - 24 * 3600_000 + 60_000);
    play("R1", now - 24 * 3600_000);
    const got = similarTracks(env.db, featuresOf(env), userId, { seeds: [id("R1")], limit: 1, random: () => 0 });
    expect(titleOf(env, got[0] as number)).toBe("B2");
  });

  test("respeita as excluídas e as escondidas", async () => {
    const { userId, id } = await library();
    const got = similarTracks(env.db, featuresOf(env), userId, {
      seeds: [id("R1")],
      exclude: [id("R2"), id("R3"), id("R4")],
      hidden: (path) => path.startsWith("Banda C/"),
      limit: 10,
      random: seeded(),
    });
    const titles = got.map((g) => titleOf(env, g));
    expect(titles.some((t) => ["R1", "R2", "R3", "R4", "R5"].includes(t))).toBe(false);
    expect(titles.sort()).toEqual(["B1", "B2", "B3"]);
  });

  test("a mesma música em outro arquivo não entra de novo", async () => {
    const { userId, id } = await library();
    await env.writeFile("Banda A/copia.wav", await makeTaggedWav({ title: "R2", artist: "Banda A", album: "Y" }));
    await env.library.scan();
    const copy = (env.db.query("SELECT id FROM tracks WHERE path = 'Banda A/copia.wav'").get() as { id: number }).id;
    const got = similarTracks(env.db, featuresOf(env), userId, { seeds: [id("R1")], exclude: [id("R2")], limit: 10 });
    expect(got).not.toContain(copy);
    // Sem a original na fila, só um dos dois arquivos pode sair.
    const free = similarTracks(env.db, featuresOf(env), userId, { seeds: [id("B1")], limit: 10, random: seeded() });
    expect(free.filter((g) => g === copy || g === id("R2")).length).toBeLessThanOrEqual(1);
  });

  test("POST /radio devolve faixas", async () => {
    const { id } = await library();
    const token = await env.login("ana");
    const res = await env.api(token, "/radio", {
      method: "POST",
      body: JSON.stringify({ seeds: [id("B1")], limit: 2 }),
    });
    expect(res.status).toBe(200);
    const tracks = (await res.json()) as { title: string }[];
    expect(tracks).toHaveLength(2);
    expect(tracks.every((t) => t.title !== "B1")).toBe(true);
  });
});

function featuresOf(env: TestEnv) {
  return env.features;
}

function titleOf(env: TestEnv, id: number) {
  return (env.db.query("SELECT title FROM tracks WHERE id = $id").get({ id }) as { title: string }).title;
}
