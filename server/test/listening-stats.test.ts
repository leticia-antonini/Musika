import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { insertPlay, type PlayRow } from "../src/listening/history.ts";
import type { Overview, TopTrack, YearRecap } from "../src/listening/stats.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

const at = (iso: string) => Date.parse(iso);
/** Brasília, UTC−3. */
const OFFSET = -180;
/** Uma semana em horário local, do domingo 14/12/2025 ao sábado 20/12/2025 (testa a borda do dia). */
const FROM = at("2025-12-14T03:00:00Z");
const TO = at("2025-12-21T03:00:00Z");

describe("estatísticas de escuta", () => {
  let env: TestEnv;
  let ana: string;
  let bia: string;

  beforeEach(async () => {
    env = await setup();
    await env.writeFile("Adele/25/01.wav", await makeTaggedWav({ title: "Hello", artist: "Adele", album: "25" }));
    await env.writeFile(
      "Adele/25/02.wav",
      await makeTaggedWav({ title: "Send My Love", artist: "Adele", album: "25" }),
    );
    await env.library.scan();
    const anaId = (await env.addUser("ana")).id;
    const biaId = (await env.addUser("bia")).id;
    ana = await env.login("ana");
    bia = await env.login("bia");
    const ids = new Map(
      (env.db.query("SELECT id, title FROM tracks").all() as { id: number; title: string }[]).map((t) => [
        t.title,
        t.id,
      ]),
    );
    const lib = (title: string, playedAt: string): PlayRow => ({
      trackId: ids.get(title) ?? null,
      title,
      artist: "Adele",
      album: "25",
      duration: 1,
      playedAt: at(playedAt),
      source: "musika",
    });
    const creep = (playedAt: string): PlayRow => ({
      trackId: null,
      title: "Creep",
      artist: "Radiohead",
      album: "Pablo Honey",
      duration: null,
      playedAt: at(playedAt),
      source: "lastfm",
    });
    // 23h do domingo 14 no horário local (já é dia 15 em UTC).
    insertPlay(env.db, anaId, lib("Hello", "2025-12-15T02:00:00Z"));
    insertPlay(env.db, anaId, lib("Hello", "2025-12-15T13:00:00Z"));
    insertPlay(env.db, anaId, lib("Send My Love", "2025-12-16T13:00:00Z"));
    insertPlay(env.db, anaId, creep("2025-12-16T14:00:00Z"));
    insertPlay(env.db, anaId, creep("2024-06-01T12:00:00Z"));
    insertPlay(env.db, biaId, lib("Hello", "2025-12-15T13:00:00Z"));
  });
  afterEach(() => env.cleanup());

  const get = async <T>(token: string, path: string) => {
    const res = await env.api(token, path);
    expect(res.status).toBe(200);
    return (await res.json()) as T;
  };
  const week = `from=${FROM}&to=${TO}&utcOffset=${OFFSET}`;

  test("resumo do período no fuso do aparelho", async () => {
    const o = await get<Overview>(ana, `/stats?${week}`);
    expect(o.totals).toEqual({
      plays: 4,
      seconds: 3 + 210,
      estimated: true,
      tracks: 3,
      artists: 2,
      albums: 2,
      days: 3,
    });
    expect(o.previous?.plays).toBe(0);
    expect(o.topArtists.map((a) => [a.name, a.plays, a.artistId !== null])).toEqual([
      ["Adele", 3, true],
      ["Radiohead", 1, false],
    ]);
    expect(o.topAlbums[0]).toMatchObject({ title: "25", artist: "Adele", plays: 3 });
    expect(o.topAlbums[0]?.albumId).not.toBeNull();
    expect(o.topTracks[0]).toMatchObject({ title: "Hello", plays: 2 });
    expect(o.topTracks[0]?.track?.title).toBe("Hello");
    expect(o.topTracks.find((t) => t.title === "Creep")?.track).toBeNull();

    expect(o.timeline.unit).toBe("day");
    expect(o.timeline.buckets.map((b) => b.key)).toEqual([
      "2025-12-14",
      "2025-12-15",
      "2025-12-16",
      "2025-12-17",
      "2025-12-18",
      "2025-12-19",
      "2025-12-20",
    ]);
    expect(o.timeline.buckets.map((b) => b.plays)).toEqual([1, 1, 2, 0, 0, 0, 0]);
    expect(o.hours[23]).toBe(1);
    expect(o.hours[10]).toBe(2);
    expect(o.hours[11]).toBe(1);
    // Segunda = 0 ... domingo = 6.
    expect(o.weekdays).toEqual([1, 2, 0, 0, 0, 0, 1]);
    // Adele aparece pela primeira vez; Radiohead já tinha sido ouvido em 2024.
    expect(o.newArtists).toBe(1);
  });

  test("sempre: sem período anterior e linha do tempo por mês", async () => {
    const o = await get<Overview>(ana, `/stats?utcOffset=${OFFSET}`);
    expect(o.totals.plays).toBe(5);
    expect(o.previous).toBeNull();
    expect(o.timeline.unit).toBe("month");
    expect(o.timeline.buckets[0]?.key).toBe("2024-06");
    expect(o.timeline.buckets.reduce((n, b) => n + b.plays, 0)).toBe(5);
  });

  test("cada conta só vê as próprias escutas", async () => {
    const o = await get<Overview>(bia, `/stats?${week}`);
    expect(o.totals.plays).toBe(1);
    expect(o.topArtists.map((a) => a.name)).toEqual(["Adele"]);
    // A primeira escuta dela é na segunda, mas o gráfico mostra a semana inteira.
    expect(o.timeline.buckets.map((b) => b.plays)).toEqual([0, 1, 0, 0, 0, 0, 0]);
    expect(await get(bia, "/stats/missing")).toEqual({ tracks: [], artists: [] });
    expect(await get(bia, "/stats/years")).toEqual([2025]);
  });

  test("top paginado, faltando na biblioteca e anos", async () => {
    const page = await get<TopTrack[]>(ana, `/stats/top/tracks?${week}&limit=1&offset=1`);
    expect(page).toHaveLength(1);
    expect((await env.api(ana, "/stats/top/genres")).status).toBe(404);
    expect((await env.api(ana, `/stats?from=${TO}&to=${FROM}`)).status).toBe(400);

    expect(await get(ana, "/stats/missing")).toEqual({
      tracks: [{ title: "Creep", artist: "Radiohead", plays: 2 }],
      artists: [{ name: "Radiohead", plays: 2 }],
    });
    expect(await get(ana, `/stats/years?utcOffset=${OFFSET}`)).toEqual([2025, 2024]);
  });

  test("retrospectiva do ano", async () => {
    const r = await get<YearRecap>(ana, `/stats/year/2025?utcOffset=${OFFSET}`);
    expect(r.totals.plays).toBe(4);
    expect(r.months[11]).toBe(4);
    expect(r.topMonth).toBe(12);
    expect(r.longestStreak).toEqual({ days: 3, start: "2025-12-14", end: "2025-12-16" });
    expect(r.topDay).toEqual({ date: "2025-12-16", plays: 2 });
    expect(r.newArtists.count).toBe(1);
    expect(r.newArtists.top.map((a) => a.name)).toEqual(["Adele"]);

    const empty = await get<YearRecap>(ana, "/stats/year/2020");
    expect(empty).toMatchObject({ topMonth: null, longestStreak: null, topDay: null });
  });
});
