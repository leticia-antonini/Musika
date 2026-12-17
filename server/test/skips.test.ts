import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { insertPlay } from "../src/listening/history.ts";
import { artistSkipRates, skipPenalties } from "../src/smart/skips.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

describe("pulos", () => {
  let env: TestEnv;
  let ana: string;
  let anaId: number;
  let ids: Map<string, number>;

  beforeEach(async () => {
    env = await setup();
    for (const [i, title] of ["Um", "Dois", "Três"].entries()) {
      await env.writeFile(`A/X/0${i}.wav`, await makeTaggedWav({ title, artist: "A", album: "X" }));
    }
    await env.library.scan();
    anaId = (await env.addUser("ana")).id;
    await env.addUser("bia");
    ana = await env.login("ana");
    ids = new Map(
      (env.db.query("SELECT id, title FROM tracks").all() as { id: number; title: string }[]).map((t) => [
        t.title,
        t.id,
      ]),
    );
  });
  afterEach(() => env.cleanup());

  const id = (title: string) => ids.get(title) as number;

  test("grava os pulos da conta e calcula a penalidade", async () => {
    const now = Date.now();
    const res = await env.api(ana, "/skips/batch", {
      method: "POST",
      body: JSON.stringify({
        skips: [
          { trackId: id("Um"), skippedAt: now - 3000, positionMs: 4000 },
          { trackId: id("Um"), skippedAt: now - 2000 },
          { trackId: id("Um"), skippedAt: now - 2000 },
          { trackId: id("Dois"), skippedAt: now - 1000 },
          { trackId: 9999, skippedAt: now },
        ],
      }),
    });
    expect(await res.json()).toEqual({ saved: 3 });
    insertPlay(env.db, anaId, {
      trackId: id("Dois"),
      playedAt: now - 500,
      title: "Dois",
      artist: "A",
      album: "X",
      duration: 1,
      source: "musika",
    });
    const penalties = skipPenalties(env.db, anaId);
    expect(penalties.get(id("Um"))).toBeCloseTo(2 / 3);
    expect(penalties.get(id("Dois"))).toBeCloseTo(1 / 3);
    expect(penalties.has(id("Três"))).toBe(false);
    // Três pulos (e uma escuta) do artista A.
    expect([...artistSkipRates(env.db, anaId).values()][0]).toBeCloseTo(3 / 5);
    const biaId = (env.db.query("SELECT id FROM users WHERE username = 'bia'").get() as { id: number }).id;
    expect(skipPenalties(env.db, biaId).size).toBe(0);
  });

  test("pulos antigos não contam", async () => {
    const old = Date.now() - 100 * 24 * 3600_000;
    env.db.run(`INSERT INTO skips (user_id, track_id, skipped_at) VALUES (${anaId}, ${id("Um")}, ${old})`);
    expect(skipPenalties(env.db, anaId).size).toBe(0);
  });
});
