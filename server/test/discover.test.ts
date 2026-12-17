import { afterEach, describe, expect, test } from "bun:test";
import { existsSync } from "node:fs";
import { join } from "node:path";
import type { DeezerApi, DownloadJob, DownloadTarget, EnqueueOptions } from "../src/downloader.ts";
import * as catalog from "../src/library/catalog.ts";
import { insertPlay } from "../src/listening/history.ts";
import { DISCOVERY_TTL_MS, Discover } from "../src/smart/discover.ts";
import { dailySlot, Scheduler, weeklySlot } from "../src/smart/scheduler.ts";
import { createPlaylist, getPlaylist } from "../src/userdata.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

const track = (id: number, title: string, artist: string, album = `${title} (álbum)`) => ({
  id,
  title,
  readable: true,
  artist: { id: id * 10, name: artist },
  album: { id: id + 1000, title: album, cover_medium: `https://cdn/${id}.jpg` },
});

/** Deezer falso: "Banda A" tem dois relacionados e uma rádio. */
const fakeDeezer: Partial<DeezerApi> = {
  search: async (kind, q) =>
    kind === "artist" && q === "Banda A" ? { data: [{ id: 1, name: "Banda A" }] } : { data: [] },
  artistTop: async (id) =>
    id === "2"
      ? { data: [track(21, "Nova 1", "Nova"), track(22, "Nova 2", "Nova"), track(23, "Nova 3", "Nova")] }
      : { data: [track(31, "Já Tenho", "Outra"), track(32, "Outra Nova", "Outra")] },
  call: async (path) => {
    if (path === "artist/1/related")
      return {
        data: [
          { id: 2, name: "Nova" },
          { id: 3, name: "Outra" },
        ],
      };
    if (path === "artist/1/radio") return { data: [track(41, "Própria", "Banda A"), track(42, "Da Rádio", "Rádio")] };
    return { data: [] };
  },
};

describe("Descobrir", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  async function prepare() {
    env = await setup();
    await env.writeFile("Banda A/X/01.wav", await makeTaggedWav({ title: "Hit", artist: "Banda A", album: "X" }));
    await env.writeFile("Outra/Y/01.wav", await makeTaggedWav({ title: "Já Tenho", artist: "Outra", album: "Y" }));
    await env.library.scan();
    const user = await env.addUser("ana", "admin");
    const hit = (env.db.query("SELECT id FROM tracks WHERE title = 'Hit'").get() as { id: number }).id;
    insertPlay(env.db, user.id, {
      trackId: hit,
      playedAt: Date.now() - 3600_000,
      title: "Hit",
      artist: "Banda A",
      album: "X",
      duration: 1,
      source: "musika",
    });
    const queued: { target: DownloadTarget; options: EnqueueOptions }[] = [];
    let now = Date.now();
    const discover = new Discover(
      env.db,
      env.library,
      {
        enabled: true,
        deezer: fakeDeezer as DeezerApi,
        enqueue: (target, options = {}) => {
          queued.push({ target, options });
          return { id: String(queued.length), title: target.title } as DownloadJob;
        },
      },
      { count: 20, now: () => now },
    );
    /** Simula o download terminar: grava o arquivo, varre e avisa. */
    const finish = async (index: number, rel: string, tags: { title: string; artist: string; album: string }) => {
      await env.writeFile(rel, await makeTaggedWav(tags));
      await env.library.scan();
      const item = queued[index] as (typeof queued)[number];
      await item.options.onDone?.({ status: "completed" } as DownloadJob, [rel]);
    };
    return { user, discover, queued, finish, setNow: (ms: number) => (now = ms) };
  }

  test("escolhe músicas novas de artistas parecidos e baixa em Descobertas/", async () => {
    const { user, discover, queued } = await prepare();
    const count = await discover.generate(user.id);
    const titles = queued.map((q) => q.target.title);
    // Sem o próprio artista, sem o que já existe e no máximo 2 por artista (Nova tem 3).
    expect(titles.filter((t) => t.startsWith("Nova — "))).toHaveLength(2);
    expect(titles.filter((t) => !t.startsWith("Nova — ")).sort()).toEqual(["Outra — Outra Nova", "Rádio — Da Rádio"]);
    expect(count).toBe(4);
    expect(queued.every((q) => q.options.dir === "Descobertas" && q.target.type === "track")).toBe(true);
    const state = discover.state(user.id);
    expect(state.items.every((i) => i.status === "pending" && i.reason === "Porque você ouve Banda A")).toBe(true);
    // Uma segunda leva não repete as sugeridas.
    const first = new Set(titles);
    queued.length = 0;
    await discover.generate(user.id).catch(() => 0);
    expect(queued.some((q) => first.has(q.target.title))).toBe(false);
  });

  test("a música baixada fica pronta e escondida do catálogo", async () => {
    const { user, discover, queued, finish } = await prepare();
    await discover.generate(user.id);
    const i = queued.findIndex((q) => q.target.title.startsWith("Nova — "));
    const name = queued[i]?.target.title.slice("Nova — ".length) as string;
    await finish(i, `Descobertas/Nova/${name} (álbum)/01 - ${name}.wav`, {
      title: `${name}`,
      artist: "Nova",
      album: `${name} (álbum)`,
    });
    const item = discover.state(user.id).items.find((it) => it.title === `${name}`);
    expect(item?.status).toBe("ready");
    expect(item?.track?.path).toStartWith("Descobertas/");
    expect(discover.activeTrackIds(user.id)).toEqual([item?.track?.id as number]);
    const page = { limit: 50, offset: 0 };
    expect(catalog.listAlbums(env.db, page).map((a) => a.title)).not.toContain(`${name} (álbum)`);
    expect(catalog.listArtists(env.db, page).map((a) => a.name)).not.toContain("Nova");
    expect(catalog.search(env.db, "Nova", 10).tracks).toHaveLength(0);
    expect(catalog.randomTracks(env.db, 50).some((t) => t.title === `${name}`)).toBe(false);
  });

  test("Gostei baixa o álbum, leva a faixa nas playlists e apaga a cópia sem favoritar", async () => {
    const { user, discover, queued, finish } = await prepare();
    await discover.generate(user.id);
    const i = queued.findIndex((q) => q.target.title.startsWith("Nova — "));
    const name = queued[i]?.target.title.slice("Nova — ".length) as string;
    const copy = `Descobertas/Nova/${name} (álbum)/01 - ${name}.wav`;
    await finish(i, copy, { title: `${name}`, artist: "Nova", album: `${name} (álbum)` });
    const item = discover.state(user.id).items.find((it) => it.title === `${name}`);
    const oldId = item?.track?.id as number;
    const playlist = createPlaylist(env.db, user.id, "Minha", [oldId]);

    discover.keep(user.id, item?.id as number);
    const albumJob = queued.length - 1;
    expect(queued[albumJob]?.target).toMatchObject({ type: "album", id: String(1000 + Number(name.slice(-1)) + 20) });
    expect(discover.state(user.id).items.find((it) => it.id === item?.id)?.status).toBe("keeping");

    await finish(albumJob, `Nova/${name} (álbum)/01 - ${name}.wav`, {
      title: `${name}`,
      artist: "Nova",
      album: `${name} (álbum)`,
    });
    const kept = discover.state(user.id).items.find((it) => it.id === item?.id);
    expect(kept?.status).toBe("kept");
    expect(kept?.track?.path).toBe(`Nova/${name} (álbum)/01 - ${name}.wav`);
    expect(getPlaylist(env.db, user.id, playlist)?.tracks.map((t) => t.id)).toEqual([kept?.track?.id as number]);
    expect(existsSync(join(env.library.root, copy))).toBe(false);
    expect(env.db.query("SELECT COUNT(*) AS n FROM favorites").get()).toEqual({ n: 0 });
    expect(catalog.listAlbums(env.db, { limit: 50, offset: 0 }).map((a) => a.title)).toContain(`${name} (álbum)`);
  });

  test("Não gostei apaga na hora; sem resposta, some em 30 dias", async () => {
    const { user, discover, queued, finish, setNow } = await prepare();
    await discover.generate(user.id);
    const [first, second] = queued
      .filter((q) => q.target.title.startsWith("Nova — "))
      .map((q) => q.target.title.slice("Nova — ".length));
    const a = `Descobertas/Nova/A/01 - ${first}.wav`;
    const b = `Descobertas/Nova/B/01 - ${second}.wav`;
    await finish(
      queued.findIndex((q) => q.target.title === `Nova — ${first}`),
      a,
      {
        title: first as string,
        artist: "Nova",
        album: "A",
      },
    );
    await finish(
      queued.findIndex((q) => q.target.title === `Nova — ${second}`),
      b,
      {
        title: second as string,
        artist: "Nova",
        album: "B",
      },
    );
    const items = discover.state(user.id).items;
    await discover.reject(user.id, items.find((it) => it.title === first)?.id as number);
    expect(existsSync(join(env.library.root, a))).toBe(false);
    expect(existsSync(join(env.library.root, "Descobertas/Nova/A"))).toBe(false);
    expect(existsSync(join(env.library.root, "Descobertas/Nova"))).toBe(true);
    expect(await discover.expire()).toBe(0);
    setNow(Date.now() + DISCOVERY_TTL_MS + 1000);
    expect(await discover.expire()).toBe(1);
    expect(existsSync(join(env.library.root, b))).toBe(false);
    expect(discover.state(user.id).items.some((it) => it.title === second)).toBe(false);
  });

  test("rotas só para admin", async () => {
    env = await setup();
    await env.addUser("bia");
    const token = await env.login("bia");
    expect((await env.api(token, "/smart/discover")).status).toBe(403);
    await env.addUser("adm", "admin");
    const admin = await env.login("adm");
    const res = await env.api(admin, "/smart/discover");
    expect(res.status).toBe(200);
    expect(await res.json()).toMatchObject({ generating: false, items: [] });
    // Sem Deezer configurado, gerar explica o motivo.
    const run = await env.api(admin, "/smart/discover/run", { method: "POST" });
    expect(run.status).toBe(400);
  });
});

describe("agendador", () => {
  test("horários semanal e diário", () => {
    // Quinta, 17/12/2026, 10h (hora local).
    const now = new Date(2026, 11, 17, 10);
    expect(new Date(weeklySlot(5)(now))).toEqual(new Date(2026, 11, 14, 5));
    expect(new Date(weeklySlot(5)(new Date(2026, 11, 14, 4)))).toEqual(new Date(2026, 11, 7, 5));
    expect(new Date(dailySlot(4)(now))).toEqual(new Date(2026, 11, 17, 4));
    expect(new Date(dailySlot(4)(new Date(2026, 11, 17, 3)))).toEqual(new Date(2026, 11, 16, 4));
  });

  test("na primeira vez só marca; depois roda uma vez por horário", async () => {
    const env = await setup();
    try {
      let now = new Date(2026, 11, 17, 10).getTime();
      let runs = 0;
      const scheduler = new Scheduler(env.db, [{ key: "t", lastSlot: dailySlot(4), run: () => runs++ }], () => now);
      await scheduler.tick();
      expect(runs).toBe(0);
      now = new Date(2026, 11, 18, 3).getTime();
      await scheduler.tick();
      expect(runs).toBe(0);
      now = new Date(2026, 11, 18, 5).getTime();
      await scheduler.tick();
      await scheduler.tick();
      expect(runs).toBe(1);
    } finally {
      env.cleanup();
    }
  });
});
