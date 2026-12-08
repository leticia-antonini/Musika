import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { existsSync } from "node:fs";
import { join } from "node:path";
import { parseFile } from "music-metadata/node";
import { Downloader } from "../src/downloader.ts";
import type { AlbumDto, TrackDto } from "../src/library/catalog.ts";
import { movePath } from "../src/library/files.ts";
import { makeTaggedWav, makeWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
let token: string;

beforeEach(async () => {
  env = await setup();
  await env.writeFile(
    "Banda/Disco/01.wav",
    await makeTaggedWav({ title: "Abertura", artist: "Banda", album: "Disco", track: 1 }),
  );
  await env.writeFile(
    "Banda/Disco/02.wav",
    await makeTaggedWav({ title: "Segunda", artist: "Banda", album: "Disco", track: 2 }),
  );
  await env.writeFile("Soltas/sem tags.wav", makeWav());
  await env.library.scan();
  await env.addUser("ana");
  token = await env.login("ana");
});

afterEach(() => env.cleanup());

describe("auth", () => {
  test("rotas exigem token", async () => {
    const res = await env.app.request("/api/v1/tracks");
    expect(res.status).toBe(401);
  });

  test("login com senha errada", async () => {
    const res = await env.app.request("/api/v1/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ username: "ana", password: "errada!!" }),
    });
    expect(res.status).toBe(401);
  });

  test("logout invalida o token", async () => {
    expect((await env.api(token, "/auth/logout", { method: "POST" })).status).toBe(204);
    expect((await env.api(token, "/me")).status).toBe(401);
  });
});

describe("downloads", () => {
  test("lista fila vazia para admin", async () => {
    await env.addUser("root", "admin");
    const response = await env.api(await env.login("root"), "/downloads");
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual([]);
  });

  test("conta comum não vê nem cria downloads", async () => {
    expect((await env.api(token, "/downloads")).status).toBe(403);
    expect((await env.api(token, "/downloads/abc")).status).toBe(403);
    const post = await env.api(token, "/downloads", {
      method: "POST",
      body: JSON.stringify({ url: "https://www.deezer.com/track/123" }),
    });
    expect(post.status).toBe(403);
    expect(((await post.json()) as { error: string }).error).toContain("administradores");
  });

  test("recusa novos jobs sem credenciais configuradas no servidor", async () => {
    await env.addUser("root", "admin");
    const response = await env.api(await env.login("root"), "/downloads", {
      method: "POST",
      body: JSON.stringify({ url: "https://www.deezer.com/track/123", bitrate: "320" }),
    });
    expect(response.status).toBe(503);
  });

  test("aceita apenas links HTTPS de domínios Deezer", () => {
    const downloader = new Downloader(env.library, {
      arl: "teste",
      email: undefined,
      password: undefined,
      recaptchaToken: undefined,
      bitrate: "320",
      maxConcurrent: 1,
    });
    expect(() => downloader.enqueue("http://127.0.0.1/track/123")).toThrow();
    expect(() => downloader.enqueue("https://example.com/track/123")).toThrow();
  });

  test("email e senha habilitam login sem ARL", () => {
    const downloader = new Downloader(env.library, {
      arl: undefined,
      email: "conta@example.com",
      password: "senha",
      recaptchaToken: undefined,
      bitrate: "320",
      maxConcurrent: 1,
    });
    expect(downloader.enabled).toBe(true);
  });
});

describe("catálogo", () => {
  test("varredura lê tags e usa fallback de nome de arquivo/pasta", async () => {
    const tracks = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    expect(tracks.map((t) => t.title).sort()).toEqual(["Abertura", "Segunda", "sem tags"]);
    const untagged = tracks.find((t) => t.title === "sem tags");
    expect(untagged?.albumTitle).toBe("Soltas");
    expect(untagged?.artistName).toBe("Artista desconhecido");
    expect(untagged?.duration).toBeCloseTo(1, 1);
  });

  test("álbum lista faixas na ordem do número da faixa", async () => {
    const albums = (await (await env.api(token, "/albums")).json()) as AlbumDto[];
    const disco = albums.find((a) => a.title === "Disco") as AlbumDto;
    const detail = (await (await env.api(token, `/albums/${disco.id}`)).json()) as AlbumDto & { tracks: TrackDto[] };
    expect(detail.tracks.map((t) => t.title)).toEqual(["Abertura", "Segunda"]);
    expect(detail.artistName).toBe("Banda");
  });

  test("busca", async () => {
    const r = (await (await env.api(token, "/search?q=banda")).json()) as { tracks: TrackDto[]; artists: unknown[] };
    expect(r.tracks).toHaveLength(2);
    expect(r.artists).toHaveLength(1);
  });

  test("navegação por pastas", async () => {
    const root = (await (await env.api(token, "/folders")).json()) as { folders: { path: string }[] };
    expect(root.folders.map((f) => f.path)).toEqual(["Banda", "Soltas"]);
    const disco = (await (await env.api(token, "/folders?path=Banda/Disco")).json()) as { tracks: TrackDto[] };
    expect(disco.tracks).toHaveLength(2);
  });

  test("arquivo removido do disco sai do catálogo na próxima varredura", async () => {
    await Bun.file(join(env.libraryDir, "Soltas/sem tags.wav")).delete();
    const r = await env.library.scan();
    expect(r.removed).toBe(1);
    const tracks = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    expect(tracks).toHaveLength(2);
  });
});

describe("streaming", () => {
  test("responde 206 com Range", async () => {
    const [track] = (await (await env.api(token, "/tracks?limit=1")).json()) as TrackDto[];
    const full = await env.api(token, `/tracks/${track?.id}/stream`);
    expect(full.status).toBe(200);
    expect(full.headers.get("accept-ranges")).toBe("bytes");
    const size = (await full.arrayBuffer()).byteLength;

    const part = await env.api(token, `/tracks/${track?.id}/stream`, { headers: { Range: "bytes=10-19" } });
    expect(part.status).toBe(206);
    expect(part.headers.get("content-range")).toBe(`bytes 10-19/${size}`);
    expect((await part.arrayBuffer()).byteLength).toBe(10);

    const bad = await env.api(token, `/tracks/${track?.id}/stream`, { headers: { Range: `bytes=${size}-` } });
    expect(bad.status).toBe(416);
  });
});

describe("dados por conta", () => {
  test("playlists de uma conta não aparecem para outra", async () => {
    const [a, b] = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    const created = await env.api(token, "/playlists", {
      method: "POST",
      body: JSON.stringify({ name: "Minha", trackIds: [b?.id, a?.id] }),
    });
    expect(created.status).toBe(201);
    const pl = (await created.json()) as { id: number; tracks: TrackDto[] };
    expect(pl.tracks.map((t) => t.id)).toEqual([b?.id as number, a?.id as number]);

    await env.addUser("bia");
    const other = await env.login("bia");
    expect(await (await env.api(other, "/playlists")).json()).toEqual([]);
    expect((await env.api(other, `/playlists/${pl.id}`)).status).toBe(404);
    expect((await env.api(other, `/playlists/${pl.id}`, { method: "DELETE" })).status).toBe(404);
    expect((await env.api(token, `/playlists/${pl.id}`)).status).toBe(200);
  });

  test("favoritos e histórico", async () => {
    const [a] = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    expect((await env.api(token, `/favorites/${a?.id}`, { method: "PUT" })).status).toBe(204);
    expect(await (await env.api(token, "/favorites/ids")).json()).toEqual([a?.id]);
    await env.api(token, "/plays", { method: "POST", body: JSON.stringify({ trackId: a?.id }) });
    const recent = (await (await env.api(token, "/plays/recent")).json()) as TrackDto[];
    expect(recent.map((t) => t.id)).toEqual([a?.id as number]);

    await env.addUser("bia");
    const other = await env.login("bia");
    expect(await (await env.api(other, "/favorites/ids")).json()).toEqual([]);
  });
});

describe("arquivos e metadados", () => {
  test("mover pasta preserva o id da faixa (e as playlists)", async () => {
    const before = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    const abertura = before.find((t) => t.title === "Abertura") as TrackDto;
    await env.api(token, `/favorites/${abertura.id}`, { method: "PUT" });

    await movePath(env.library, "Banda", "Artistas/Banda");
    const after = (await (await env.api(token, `/tracks/${abertura.id}`)).json()) as TrackDto;
    expect(after.path).toBe("Artistas/Banda/Disco/01.wav");
    expect(existsSync(join(env.libraryDir, after.path))).toBe(true);

    const r = await env.library.scan();
    expect(r.added).toBe(0);
    expect(r.removed).toBe(0);
    expect(await (await env.api(token, "/favorites/ids")).json()).toEqual([abertura.id]);
  });

  test("edição de metadados grava no arquivo e sobrevive a nova varredura", async () => {
    const tracks = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    const t = tracks.find((x) => x.title === "Segunda") as TrackDto;
    const r = await env.library.updateMetadata(t.id, {
      title: "Segunda (Remaster)",
      artist: "Banda",
      album: "Disco",
      albumArtist: "Banda",
      year: 2020,
      trackNo: 2,
      discNo: 1,
      genre: "Rock",
    });
    expect(r.writtenToFile).toBe(true);
    const meta = await parseFile(join(env.libraryDir, t.path));
    expect(meta.common.title).toBe("Segunda (Remaster)");

    await env.library.scan();
    const after = (await (await env.api(token, `/tracks/${t.id}`)).json()) as TrackDto;
    expect(after.title).toBe("Segunda (Remaster)");
    expect(after.genre).toBe("Rock");
    expect(after.metadataLocked).toBe(true);
  });
});
