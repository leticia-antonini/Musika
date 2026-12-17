import { Database } from "bun:sqlite";
import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { renameSync } from "node:fs";
import { join } from "node:path";
import { migrations } from "../src/db/migrations.ts";
import type { TrackDto } from "../src/library/catalog.ts";
import type { PlayDto } from "../src/listening/history.ts";
import { insertPlay } from "../src/listening/history.ts";
import { albumKey, artistKey, titleKey } from "../src/listening/keys.ts";
import { snapshotPlays } from "../src/listening/schema.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

describe("chaves normalizadas", () => {
  test("acentos, maiúsculas, feat. e versões", () => {
    expect(artistKey("Beyoncé")).toBe("beyonce");
    expect(artistKey("Simon & Garfunkel")).toBe(artistKey("Simon and Garfunkel"));
    expect(titleKey("Song (feat. Someone)")).toBe("song");
    expect(titleKey("Song - Remastered 2011")).toBe("song");
    expect(titleKey("Song (2011 Remaster)")).toBe("song");
    expect(titleKey("Help!")).toBe("help");
    expect(titleKey("(Untitled)")).toBe("untitled");
    expect(albumKey("Abbey Road (Super Deluxe Edition)")).toBe("abbey road");
    expect(titleKey("Live Forever")).toBe("live forever");
  });
});

describe("migração das escutas", () => {
  test("guarda o retrato das escutas que já existiam", () => {
    const db = new Database(":memory:", { strict: true });
    db.run("PRAGMA foreign_keys = ON");
    const before = migrations.indexOf(snapshotPlays);
    for (const m of migrations.slice(0, before)) {
      if (typeof m === "string") db.run(m);
      else m(db);
    }
    db.run("INSERT INTO users (id, username, password_hash, role, created_at) VALUES (1, 'ana', 'x', 'user', 0)");
    db.run("INSERT INTO artists (id, name) VALUES (1, 'Beyoncé')");
    db.run("INSERT INTO albums (id, title, artist_id) VALUES (1, 'Lemonade', 1)");
    db.run(
      `INSERT INTO tracks (id, path, folder, title, artist_id, album_id, duration, mime, size, mtime, added_at, updated_at)
       VALUES (7, 'a.mp3', '', 'Hold Up', 1, 1, 221, 'audio/mpeg', 1, 1, 1, 1)`,
    );
    db.run("INSERT INTO plays (user_id, track_id, played_at) VALUES (1, 7, 1000)");
    snapshotPlays(db);

    const row = db.query("SELECT * FROM plays").get() as Record<string, unknown>;
    expect(row).toMatchObject({
      user_id: 1,
      track_id: 7,
      played_at: 1000,
      title: "Hold Up",
      artist: "Beyoncé",
      album: "Lemonade",
      duration: 221,
      artist_key: "beyonce",
      source: "musika",
    });
    db.run("DELETE FROM tracks WHERE id = 7");
    expect(db.query("SELECT track_id FROM plays").get()).toEqual({ track_id: null });
  });
});

describe("histórico de escutas", () => {
  let env: TestEnv;
  let token: string;
  let tracks: TrackDto[];

  beforeEach(async () => {
    env = await setup();
    await env.writeFile("Adele/25/01.wav", await makeTaggedWav({ title: "Hello", artist: "Adele", album: "25" }));
    await env.writeFile(
      "Adele/25/02.wav",
      await makeTaggedWav({ title: "Send My Love", artist: "Adele", album: "25" }),
    );
    await env.library.scan();
    await env.addUser("ana");
    token = await env.login("ana");
    tracks = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
  });
  afterEach(() => env.cleanup());

  const post = (tok: string, path: string, body: unknown) =>
    env.api(tok, path, { method: "POST", body: JSON.stringify(body) });
  const plays = async (tok: string) => (await (await env.api(tok, "/plays")).json()) as PlayDto[];

  test("grava com o retrato e lista da mais recente para a mais antiga", async () => {
    const [hello, send] = tracks as [TrackDto, TrackDto];
    const now = Date.now();
    expect((await post(token, "/plays", { trackId: hello.id, playedAt: now - 60_000 })).status).toBe(204);
    expect((await post(token, "/plays", { trackId: send.id })).status).toBe(204);
    expect((await post(token, "/plays", { trackId: 9999 })).status).toBe(404);

    const list = await plays(token);
    expect(list.map((p) => p.title)).toEqual(["Send My Love", "Hello"]);
    expect(list[1]).toMatchObject({ playedAt: now - 60_000, artist: "Adele", album: "25", source: "musika" });
    expect(list[1]?.track?.id).toBe(hello.id);

    const page = (await (await env.api(token, `/plays?before=${list[0]?.playedAt}`)).json()) as PlayDto[];
    expect(page.map((p) => p.title)).toEqual(["Hello"]);
  });

  test("lote do aparelho: hora antiga demais vira agora e repetidas não duplicam", async () => {
    const [hello] = tracks as [TrackDto];
    const at = Date.now() - 3600_000;
    const res = await post(token, "/plays/batch", {
      plays: [
        { trackId: hello.id, playedAt: at },
        { trackId: hello.id, playedAt: at },
        { trackId: hello.id, playedAt: 1 },
        { trackId: 9999, playedAt: at },
      ],
    });
    expect(await res.json()).toEqual({ saved: 2 });
    const list = await plays(token);
    expect(list).toHaveLength(2);
    expect(list.some((p) => p.playedAt === at)).toBe(true);
    expect(list.every((p) => p.playedAt > 1)).toBe(true);
  });

  test("cada conta vê e apaga só as próprias escutas", async () => {
    const [hello] = tracks as [TrackDto];
    await post(token, "/plays", { trackId: hello.id });
    await env.addUser("bia");
    const bia = await env.login("bia");
    expect(await plays(bia)).toEqual([]);
    expect(await (await env.api(bia, "/plays/recent")).json()).toEqual([]);

    const [mine] = await plays(token);
    expect((await env.api(bia, `/plays/${mine?.id}`, { method: "DELETE" })).status).toBe(404);
    expect(await plays(token)).toHaveLength(1);
    expect((await env.api(token, `/plays/${mine?.id}`, { method: "DELETE" })).status).toBe(204);
    expect(await plays(token)).toEqual([]);
  });

  test("a escuta fica quando a faixa sai da biblioteca e religa quando ela volta", async () => {
    const [hello] = tracks as [TrackDto];
    await post(token, "/plays", { trackId: hello.id });
    renameSync(join(env.libraryDir, hello.path), join(env.dataDir, "fora.wav"));
    await env.library.scan();

    let [play] = await plays(token);
    expect(play).toMatchObject({ title: "Hello", track: null });
    expect(await (await env.api(token, "/plays/recent")).json()).toEqual([]);

    renameSync(join(env.dataDir, "fora.wav"), join(env.libraryDir, "Adele/25/01 - Hello.wav"));
    await env.library.scan();
    [play] = await plays(token);
    expect(play?.track?.title).toBe("Hello");
  });

  test("escutas importadas casam com a biblioteca na varredura e saem com DELETE /plays/imported", async () => {
    const userId = (env.db.query("SELECT id FROM users WHERE username = 'ana'").get() as { id: number }).id;
    const row = { trackId: null, title: "Hello (Remastered)", artist: "ADELE", album: "25", duration: null };
    insertPlay(env.db, userId, { ...row, playedAt: 1000, source: "lastfm" });
    insertPlay(env.db, userId, { ...row, title: "Rolling in the Deep", playedAt: 2000, source: "lastfm" });
    expect(insertPlay(env.db, userId, { ...row, playedAt: 1000, source: "lastfm" })).toBe(false);
    await env.library.scan();

    const list = await plays(token);
    expect(list.find((p) => p.playedAt === 1000)?.track?.title).toBe("Hello");
    expect(list.find((p) => p.playedAt === 2000)?.track).toBeNull();

    expect(await (await env.api(token, "/plays/imported", { method: "DELETE" })).json()).toEqual({ removed: 2 });
    expect(await plays(token)).toEqual([]);
  });
});
