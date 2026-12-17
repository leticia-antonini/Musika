import { afterEach, describe, expect, test } from "bun:test";
import type { TrackDto } from "../src/library/catalog.ts";
import type { PlayDto } from "../src/listening/history.ts";
import { type LastfmAccount, type LastfmApi, LastfmError } from "../src/listening/lastfm.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

type Scrobble = { artist: string; title: string; album?: string; uts?: number; nowPlaying?: boolean };

const item = (s: Scrobble) => ({
  name: s.title,
  artist: { "#text": s.artist },
  album: { "#text": s.album ?? "" },
  ...(s.nowPlaying ? { "@attr": { nowplaying: "true" } } : { date: { uts: String(s.uts) } }),
});

/** Last.fm falso: devolve as páginas dadas e anota cada chamada. */
function fakeLastfm(pages: Scrobble[][], options: { failOnce?: { page: number; code: number } } = {}) {
  const calls: { method: string; params: Record<string, string> }[] = [];
  let failed = false;
  const api: LastfmApi = async (method, params) => {
    calls.push({ method, params });
    if (method === "user.getinfo") {
      if (params.user?.toLowerCase() !== "ana_fm") throw new LastfmError(6, "User not found");
      return { user: { name: "Ana_FM" } };
    }
    const page = Number(params.page);
    if (options.failOnce?.page === page && !failed) {
      failed = true;
      throw new LastfmError(options.failOnce.code, "Rate limit exceeded");
    }
    const from = Number(params.from);
    const visible = pages.map((p) => p.filter((s) => s.nowPlaying || (s.uts ?? 0) >= from));
    const total = visible.flat().filter((s) => !s.nowPlaying).length;
    const tracks = (visible[page - 1] ?? []).map(item);
    return {
      recenttracks: {
        // Uma faixa só vem como objeto, não como lista.
        track: tracks.length === 1 ? tracks[0] : tracks,
        "@attr": { page: String(page), totalPages: String(total ? pages.length : 0), total: String(total) },
      },
    };
  };
  return { api, calls };
}

const PAGES: Scrobble[][] = [
  [
    { artist: "Adele", title: "Hello", album: "25", nowPlaying: true },
    { artist: "Adele", title: "Hello (Remastered)", album: "25", uts: 1_700_000_300 },
    { artist: "Radiohead", title: "Creep", album: "Pablo Honey", uts: 1_700_000_200 },
  ],
  [{ artist: "Radiohead", title: "Karma Police", album: "OK Computer", uts: 1_700_000_100 }],
];

describe("importação do Last.fm", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  async function prepare(api?: LastfmApi) {
    env = await setup({ lastfmApi: api });
    await env.writeFile("Adele/25/01.wav", await makeTaggedWav({ title: "Hello", artist: "Adele", album: "25" }));
    await env.library.scan();
    await env.addUser("ana");
    await env.addUser("bia");
    return { ana: await env.login("ana"), bia: await env.login("bia") };
  }
  const json = async <T>(res: Response) => (await res.json()) as T;
  const setUser = (token: string, username: string) =>
    env.api(token, "/me/lastfm", { method: "PUT", body: JSON.stringify({ username }) });
  const importNow = async (token: string) => {
    const res = await env.api(token, "/me/lastfm/import", { method: "POST" });
    await env.lastfm.idle();
    return res;
  };

  test("sem API key a importação fica desligada", async () => {
    const { ana } = await prepare();
    expect(await json(await env.api(ana, "/me/lastfm"))).toMatchObject({ available: false, username: null });
    expect((await setUser(ana, "ana_fm")).status).toBe(503);
  });

  test("valida o usuário e guarda a grafia do Last.fm", async () => {
    const { ana } = await prepare(fakeLastfm(PAGES).api);
    expect((await setUser(ana, "ninguem")).status).toBe(404);
    const account = await json<LastfmAccount>(await setUser(ana, "ana_fm"));
    expect(account).toMatchObject({ available: true, username: "Ana_FM", importedAt: null, job: null });
  });

  test("importa todas as páginas, casa com a biblioteca e não duplica ao atualizar", async () => {
    const fake = fakeLastfm(PAGES);
    const { ana } = await prepare(fake.api);
    await setUser(ana, "ana_fm");
    expect((await importNow(ana)).status).toBe(202);

    const account = await json<LastfmAccount>(await env.api(ana, "/me/lastfm"));
    expect(account.job).toMatchObject({ status: "completed", total: 3, done: 3, imported: 3, matched: 1, skipped: 0 });
    expect(account.importedAt).not.toBeNull();

    const plays = await json<PlayDto[]>(await env.api(ana, "/plays"));
    expect(plays.map((p) => [p.title, p.source, p.playedAt])).toEqual([
      ["Hello (Remastered)", "lastfm", 1_700_000_300_000],
      ["Creep", "lastfm", 1_700_000_200_000],
      ["Karma Police", "lastfm", 1_700_000_100_000],
    ]);
    expect(plays[0]?.track?.title).toBe("Hello");

    // A segunda importação só pede o que veio depois do último scrobble.
    fake.calls.length = 0;
    await importNow(ana);
    expect(fake.calls[0]?.params.from).toBe("1700000301");
    expect((await json<PlayDto[]>(await env.api(ana, "/plays"))).length).toBe(3);

    // Removidas as importadas, a próxima importação recomeça do zero.
    await env.api(ana, "/plays/imported", { method: "DELETE" });
    await importNow(ana);
    expect((await json<PlayDto[]>(await env.api(ana, "/plays"))).length).toBe(3);
  });

  test("tenta de novo quando o Last.fm pede para esperar", async () => {
    const { ana } = await prepare(fakeLastfm(PAGES, { failOnce: { page: 2, code: 29 } }).api);
    await setUser(ana, "ana_fm");
    await importNow(ana);
    const account = await json<LastfmAccount>(await env.api(ana, "/me/lastfm"));
    expect(account.job).toMatchObject({ status: "completed", imported: 3 });
  });

  test("erro definitivo do Last.fm termina a tarefa com o motivo", async () => {
    const { ana } = await prepare(fakeLastfm(PAGES, { failOnce: { page: 1, code: 17 } }).api);
    await setUser(ana, "ana_fm");
    await importNow(ana);
    const account = await json<LastfmAccount>(await env.api(ana, "/me/lastfm"));
    expect(account.job).toMatchObject({ status: "failed", error: "Rate limit exceeded" });
    expect(account.importedAt).toBeNull();
  });

  test("escuta já registrada no Musika não entra de novo pelo Last.fm", async () => {
    const { ana } = await prepare(fakeLastfm(PAGES).api);
    const [hello] = await json<TrackDto[]>(await env.api(ana, "/tracks"));
    // A escuta do app foi 2 minutos antes do scrobble (um scrobbler no celular mandou ao Last.fm).
    const userId = (env.db.query("SELECT id FROM users WHERE username = 'ana'").get() as { id: number }).id;
    env.db
      .query(
        `INSERT INTO plays (user_id, track_id, played_at, title, artist, album, title_key, artist_key, album_key)
         VALUES ($userId, $trackId, $at, 'Hello', 'Adele', '25', 'hello', 'adele', '25')`,
      )
      .run({ userId, trackId: hello?.id ?? 0, at: 1_700_000_180_000 });
    await setUser(ana, "ana_fm");
    await importNow(ana);
    const account = await json<LastfmAccount>(await env.api(ana, "/me/lastfm"));
    expect(account.job).toMatchObject({ imported: 2, skipped: 1 });
  });

  test("cada conta tem o próprio usuário e importação", async () => {
    const { ana, bia } = await prepare(fakeLastfm(PAGES).api);
    await setUser(ana, "ana_fm");
    await importNow(ana);
    expect(await json(await env.api(bia, "/me/lastfm"))).toMatchObject({ username: null, job: null });
    expect((await env.api(bia, "/me/lastfm/import", { method: "POST" })).status).toBe(400);
    expect(await json(await env.api(bia, "/plays"))).toEqual([]);
    expect(await json(await env.api(bia, "/plays/imported", { method: "DELETE" }))).toEqual({ removed: 0 });
    expect((await json<PlayDto[]>(await env.api(ana, "/plays"))).length).toBe(3);
  });

  describe("arquivo exportado", () => {
    /** O formato do lastfm.ghan.nl: lista de páginas de user.getRecentTracks. */
    const exported = (pages: Scrobble[][]) =>
      JSON.stringify(
        pages.map((p, i) => ({
          track: p.map(item),
          "@attr": { user: "ana_fm", page: String(i + 1), totalPages: String(pages.length) },
        })),
      );
    const sendFile = async (token: string, body: string) => {
      const res = await env.api(token, "/me/lastfm/file", { method: "POST", body });
      await env.lastfm.idle();
      return res;
    };
    const plays = async (token: string) => json<PlayDto[]>(await env.api(token, "/plays?limit=100"));

    test("importa sem API key, casa com a biblioteca e não duplica ao enviar de novo", async () => {
      const { ana } = await prepare();
      const res = await sendFile(ana, exported(PAGES));
      expect(res.status).toBe(202);
      const account = await json<LastfmAccount>(await env.api(ana, "/me/lastfm"));
      expect(account.available).toBe(false);
      expect(account.job).toMatchObject({
        status: "completed",
        source: "file",
        username: "ana_fm",
        imported: 3,
        matched: 1,
      });
      const list = await plays(ana);
      expect(list.map((p) => p.title)).toEqual(["Hello (Remastered)", "Creep", "Karma Police"]);
      expect(list[0]?.track?.title).toBe("Hello");

      await sendFile(ana, exported(PAGES));
      const again = await json<LastfmAccount>(await env.api(ana, "/me/lastfm"));
      expect(again.job).toMatchObject({ status: "completed", imported: 0, skipped: 3 });
      expect(await plays(ana)).toHaveLength(3);
    });

    test("aceita uma página da API ou uma lista de scrobbles", async () => {
      const { ana, bia } = await prepare();
      const page = { recenttracks: { track: PAGES[0]?.map(item), "@attr": { user: "ana_fm" } } };
      await sendFile(ana, JSON.stringify(page));
      expect(await plays(ana)).toHaveLength(2);
      await sendFile(bia, JSON.stringify(PAGES[1]?.map(item)));
      expect(await plays(bia)).toHaveLength(1);
    });

    test("arquivo que não é do Last.fm é recusado", async () => {
      const { ana } = await prepare();
      for (const body of ["não é json", "{}", "[]", JSON.stringify([{ foo: 1 }])]) {
        const res = await sendFile(ana, body);
        expect(res.status).toBe(400);
        expect(((await res.json()) as { error: string }).error).toContain("Arquivo não reconhecido");
      }
      expect(await plays(ana)).toHaveLength(0);
    });

    test("o arquivo de uma conta não aparece na outra", async () => {
      const { ana, bia } = await prepare();
      await sendFile(ana, exported(PAGES));
      expect(await plays(bia)).toHaveLength(0);
      expect((await json<LastfmAccount>(await env.api(bia, "/me/lastfm"))).job).toBeNull();
    });
  });
});
