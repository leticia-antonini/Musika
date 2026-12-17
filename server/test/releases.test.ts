import { afterEach, describe, expect, test } from "bun:test";
import type { DeezerApi, DownloadJob, DownloadTarget, EnqueueOptions } from "../src/downloader.ts";
import { insertPlay } from "../src/listening/history.ts";
import { Releases } from "../src/smart/releases.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

const NOW = Date.UTC(2026, 11, 17, 12);
const album = (id: number, title: string, date: string) => ({
  id,
  title,
  release_date: date,
  record_type: "album",
  cover_medium: `https://cdn/${id}.jpg`,
});

const deezer: Partial<DeezerApi> = {
  search: async (_kind, q) => (q === "Banda A" ? { data: [{ id: 7, name: "Banda A" }] } : { data: [] }),
  artistAlbums: async () => ({
    data: [
      album(1, "Novo Disco", "2026-12-10"),
      album(2, "X (Deluxe)", "2026-12-01"), // já está na biblioteca como "X"
      album(3, "Antigo", "2025-01-01"),
      album(4, "Futuro", "2027-02-01"),
    ],
  }),
};

describe("lançamentos", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  async function prepare() {
    env = await setup();
    await env.writeFile("Banda A/X/01.wav", await makeTaggedWav({ title: "Hit", artist: "Banda A", album: "X" }));
    await env.library.scan();
    const user = await env.addUser("ana", "admin");
    insertPlay(env.db, user.id, {
      trackId: null,
      playedAt: NOW - 86_400_000,
      title: "Hit",
      artist: "Banda A",
      album: "X",
      duration: 1,
      source: "musika",
    });
    const queued: { target: DownloadTarget; options: EnqueueOptions }[] = [];
    const releases = new Releases(
      env.db,
      {
        enabled: true,
        deezer: deezer as DeezerApi,
        enqueue: (target, options = {}) => {
          queued.push({ target, options });
          return {} as DownloadJob;
        },
      },
      { now: () => NOW },
    );
    return { user, releases, queued };
  }

  test("acha os lançamentos dos últimos 30 dias que faltam na biblioteca", async () => {
    const { user, releases } = await prepare();
    expect(await releases.scan(user.id)).toBe(1);
    expect(await releases.scan(user.id)).toBe(0);
    expect(releases.list(user.id).map((r) => r.title)).toEqual(["Novo Disco"]);
  });

  test("baixar põe o álbum na fila; dispensar tira da lista", async () => {
    const { user, releases, queued } = await prepare();
    await releases.scan(user.id);
    const [release] = releases.list(user.id);
    expect(releases.download(user.id, release?.id as number).status).toBe("downloading");
    expect(queued[0]?.target).toMatchObject({ type: "album", id: "1" });
    await queued[0]?.options.onDone?.({} as DownloadJob, ["Banda A/Novo Disco/01 - A.opus"]);
    expect(releases.list(user.id)).toHaveLength(0);

    env.db.run("UPDATE releases SET status = 'new'");
    releases.dismiss(user.id, release?.id as number);
    expect(releases.list(user.id)).toHaveLength(0);
  });

  test("rotas: lista para todos, baixar só admin", async () => {
    env = await setup();
    await env.addUser("bia");
    const token = await env.login("bia");
    const res = await env.api(token, "/smart/releases");
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual([]);
    expect((await env.api(token, "/smart/releases/1/download", { method: "POST" })).status).toBe(403);
    expect((await env.api(token, "/smart/releases/1/dismiss", { method: "POST" })).status).toBe(400);
  });
});
