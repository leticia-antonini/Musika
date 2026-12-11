import { afterEach, describe, expect, test } from "bun:test";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { coverUrl } from "../src/library/covers.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
let started = false;
afterEach(() => {
  if (started) env.cleanup();
  started = false;
});

const enc = (s: string) => new TextEncoder().encode(s);

const albumCovers = () =>
  Object.fromEntries(
    env.db
      .query<{ title: string; cover: string | null }, []>("SELECT title, cover_id AS cover FROM albums")
      .all()
      .map((r) => [r.title, r.cover]),
  );

describe("corrigir capas", () => {
  test("coverUrl exige o mesmo título e artista", () => {
    const body = {
      data: [
        { title: "Wombo Combo (Remix)", artist: { name: "Outro" }, cover_xl: "errado" },
        { title: "Wombo Combo", artist: { name: "Shotgun Willy" }, cover_xl: "certo" },
      ],
    };
    expect(coverUrl(body, { title: "Wombo Combo", artist: "shotgun willy" })).toBe("certo");
    expect(coverUrl(body, { title: "Outro Disco", artist: "Shotgun Willy" })).toBeUndefined();
    expect(coverUrl({ error: {} }, { title: "x", artist: "y" })).toBeUndefined();
  });

  test("troca a capa dividida entre álbuns diferentes pela do Deezer", async () => {
    const queries: string[] = [];
    started = true;
    env = await setup({
      coverSources: {
        searchAlbums: async (q) => {
          queries.push(q);
          const title = /album:"([^"]+)"/.exec(q)?.[1] ?? "";
          if (title === "Sumido") return { data: [] };
          return { data: [{ title, artist: { name: "Willy" }, cover_xl: `https://img/${title}` }] };
        },
        download: async (url) => ({ data: enc(`imagem de ${url}`), mime: "image/jpeg" }),
      },
    });
    // Como o deemix deixava: avulsas soltas na raiz, todas com o cover.jpg da primeira.
    await env.writeFile("cover.jpg", enc("capa do primeiro"));
    for (const album of ["Mexico", "Wombo Combo", "Sumido"]) {
      await env.writeFile(`${album}.wav`, await makeTaggedWav({ title: album, artist: "Willy", album }));
    }
    // Álbum com a capa própria: não é consultado.
    await env.writeFile("Ana/Disco/cover.jpg", enc("capa da Ana"));
    await env.writeFile("Ana/Disco/01.wav", await makeTaggedWav({ title: "Um", artist: "Ana", album: "Disco" }));
    await env.library.scan();
    const before = albumCovers();
    expect(new Set([before.Mexico, before["Wombo Combo"], before.Sumido]).size).toBe(1);

    const job = env.covers.start();
    await env.covers.idle();
    expect(job).toMatchObject({ status: "completed", total: 3, found: 2, notFound: 1, failed: 0 });
    expect(queries).not.toContain('artist:"Ana" album:"Disco"');

    const after = albumCovers();
    expect(after.Disco).toBe(before.Disco);
    expect(after.Sumido).toBe(before.Sumido);
    expect(after.Mexico).not.toBe(before.Mexico);
    expect(after["Wombo Combo"]).not.toBe(after.Mexico);
    const trackCover = env.db
      .query<{ cover: string }, []>("SELECT cover_id AS cover FROM tracks WHERE title = 'Wombo Combo'")
      .get();
    expect(trackCover?.cover).toBe(after["Wombo Combo"] as string);
    // A raiz tem músicas de vários álbuns: o cover.jpg dela não é trocado.
    expect(readFileSync(join(env.libraryDir, "cover.jpg"), "utf8")).toBe("capa do primeiro");
  });

  test("grava o cover.jpg na pasta quando ela é só do álbum", async () => {
    started = true;
    env = await setup({
      coverSources: {
        searchAlbums: async () => ({ data: [{ title: "Solo", artist: { name: "Willy" }, cover_big: "u" }] }),
        download: async () => ({ data: enc("nova"), mime: "image/png" }),
      },
    });
    await env.writeFile("Willy/Solo/01.wav", await makeTaggedWav({ title: "Solo", artist: "Willy", album: "Solo" }));
    await env.library.scan();
    env.covers.start();
    await env.covers.idle();
    expect(readFileSync(join(env.libraryDir, "Willy/Solo/cover.png"), "utf8")).toBe("nova");
    expect(existsSync(join(env.libraryDir, "Willy/Solo/cover.jpg"))).toBe(false);
    // A varredura seguinte não desfaz: a pasta agora tem a capa certa.
    await env.library.scan();
    expect(albumCovers().Solo).toBeTruthy();
  });
});
