import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { existsSync, mkdirSync } from "node:fs";
import { join } from "node:path";
import { titleKey } from "../src/downloader.ts";
import type { TrackDto } from "../src/library/catalog.ts";
import type { TranscodeJob } from "../src/library/transcode.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

const hasFfmpeg = Boolean(Bun.which("ffmpeg"));

let env: TestEnv;
let admin: string;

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
  await env.writeFile("Banda/Disco/01.lrc", new TextEncoder().encode("[00:00.00]Oi"));
  await env.library.scan();
  await env.addUser("root", "admin");
  admin = await env.login("root");
});

afterEach(() => env.cleanup());

const trackAt = (path: string) =>
  env.db.query<{ id: number }, { path: string }>("SELECT id FROM tracks WHERE path = $path").get({ path });

async function waitJob(id: string): Promise<TranscodeJob> {
  for (let i = 0; i < 200; i++) {
    const job = env.transcoder.get(id);
    if (job && job.status !== "queued" && job.status !== "running") return job;
    await Bun.sleep(50);
  }
  throw new Error("A conversão não terminou a tempo.");
}

describe("conversão para Opus", () => {
  test.skipIf(!hasFfmpeg)("troca o arquivo, mantém o id, as tags e a letra", async () => {
    const before = trackAt("Banda/Disco/01.wav");
    expect(before).toBeTruthy();
    const dst = await env.transcoder.toOpus("Banda/Disco/01.wav");
    expect(dst).toBe("Banda/Disco/01.opus");
    expect(existsSync(join(env.libraryDir, "Banda/Disco/01.wav"))).toBe(false);
    expect(existsSync(join(env.libraryDir, "Banda/Disco/01.opus"))).toBe(true);
    expect(trackAt("Banda/Disco/01.opus")?.id).toBe(before?.id as number);

    const track = (await (await env.api(admin, `/tracks/${before?.id}`)).json()) as TrackDto;
    expect(track).toMatchObject({ title: "Abertura", artistName: "Banda", albumTitle: "Disco", mime: "audio/ogg" });
    const lyrics = await env.api(admin, `/tracks/${before?.id}/lyrics`);
    expect(lyrics.status).toBe(200);
  });

  test.skipIf(!hasFfmpeg)("a capa embutida vai junto para o Opus", async () => {
    // Duas músicas avulsas na mesma pasta, cada uma com a sua capa: cada uma continua com a dela.
    const ffmpeg = async (args: string[]) => {
      const proc = Bun.spawn(["ffmpeg", "-loglevel", "error", "-nostdin", "-y", ...args]);
      expect(await proc.exited).toBe(0);
    };
    mkdirSync(join(env.libraryDir, "Soltas"));
    for (const [name, color] of [
      ["vermelha", "red"],
      ["azul", "blue"],
    ] as const) {
      const png = join(env.libraryDir, `.${name}.png`);
      await ffmpeg(["-f", "lavfi", "-i", `color=${color}:s=32x32:d=1`, "-frames:v", "1", png]);
      await ffmpeg([
        ...["-f", "lavfi", "-i", "sine=d=1", "-i", png, "-map", "0:a", "-map", "1:v"],
        ...["-c:a", "flac", "-c:v", "png", "-disposition:v", "attached_pic"],
        ...["-metadata", `title=${name}`, "-metadata", "artist=Banda", "-metadata", `album=${name}`],
        join(env.libraryDir, `Soltas/${name}.flac`),
      ]);
    }
    await env.library.scan();
    const covers = () =>
      env.db
        .query<{ cover: string | null }, []>(
          "SELECT cover_id AS cover FROM tracks WHERE folder = 'Soltas' ORDER BY path",
        )
        .all()
        .map((r) => r.cover);
    const before = covers();
    expect(new Set(before).size).toBe(2);

    await env.transcoder.toOpus("Soltas/vermelha.flac");
    await env.transcoder.toOpus("Soltas/azul.flac");
    expect(covers()).toEqual(before);
    const { parseFile } = await import("music-metadata");
    const meta = await parseFile(join(env.libraryDir, "Soltas/azul.opus"));
    expect(meta.common.picture?.[0]?.format).toBe("image/png");
  });

  test.skipIf(!hasFfmpeg)("POST /transcodes converte uma pasta inteira", async () => {
    const ids = [trackAt("Banda/Disco/01.wav")?.id, trackAt("Banda/Disco/02.wav")?.id];
    const res = await env.api(admin, "/transcodes", { method: "POST", body: JSON.stringify({ path: "Banda" }) });
    expect(res.status).toBe(202);
    const job = await waitJob(((await res.json()) as TranscodeJob).id);
    expect(job).toMatchObject({ status: "completed", total: 2, done: 2, failed: 0 });
    expect([trackAt("Banda/Disco/01.opus")?.id, trackAt("Banda/Disco/02.opus")?.id]).toEqual(ids);
    expect(env.db.query("SELECT COUNT(*) AS n FROM tracks").get()).toEqual({ n: 2 });
  });

  test("valida caminho e permissão", async () => {
    const outside = await env.api(admin, "/transcodes", {
      method: "POST",
      body: JSON.stringify({ path: "../fora" }),
    });
    // normalizeRel prende o caminho na raiz: "../fora" vira "fora", que não existe.
    expect(outside.status).toBe(hasFfmpeg ? 404 : 503);
    expect(existsSync(join(env.libraryDir, "Banda/Disco/01.wav"))).toBe(true);
    await env.addUser("ana");
    const user = await env.login("ana");
    expect((await env.api(user, "/transcodes")).status).toBe(403);
  });

  test("sem ffmpeg, recusa converter e baixar em Opus", async () => {
    const offline = await setup({ ffmpegPath: "/nao/existe/ffmpeg", deemixArl: "teste" });
    try {
      await offline.addUser("root", "admin");
      const token = await offline.login("root");
      const res = await offline.api(token, "/transcodes", { method: "POST", body: JSON.stringify({ path: "" }) });
      expect(res.status).toBe(503);
      const download = await offline.api(token, "/downloads", {
        method: "POST",
        body: JSON.stringify({ type: "album", id: "302127", title: "Discovery", bitrate: "opus" }),
      });
      expect(download.status).toBe(400);
      expect(((await download.json()) as { error: string }).error).toContain("ffmpeg");
    } finally {
      offline.cleanup();
    }
  });
});

describe("página do artista no Deezer", () => {
  const deezerApi = {
    artist: async (id: string) =>
      id === "27"
        ? { id: 27, name: "Banda", nb_album: 3, nb_fan: 100, picture_xl: "https://cdn.example/p.jpg" }
        : { error: { type: "DataException", message: "no data", code: 800 } },
    artistTop: async () => ({
      data: [
        { id: 1, title: "Abertura (Remastered)", artist: { name: "Banda" }, album: { title: "Disco" } },
        { id: 2, title: "Outra", artist: { name: "Banda" }, album: { title: "Single" } },
      ],
    }),
    artistAlbums: async () => ({
      data: [
        { id: 10, title: "Disco (Deluxe Edition)", record_type: "album", release_date: "2001-03-07", nb_tracks: 14 },
        { id: 11, title: "Novo", record_type: "single", release_date: "2024-01-01", cover_medium: "https://c/x.jpg" },
        { id: 12, title: "Ao Vivo", record_type: "compile", release_date: "2010-05-05" },
        { id: 10, title: "Disco (Deluxe Edition)", record_type: "album", release_date: "2001-03-07" },
        { id: "x", title: "inválido" },
      ],
    }),
  };

  test("lista lançamentos do mais novo ao mais antigo e marca o que já existe", async () => {
    const page = await setup({ deezerApi });
    try {
      await page.writeFile("D/01.wav", await makeTaggedWav({ title: "Abertura", artist: "Banda", album: "Disco" }));
      await page.library.scan();
      await page.addUser("root", "admin");
      const res = await page.api(await page.login("root"), "/downloads/artists/27");
      expect(res.status).toBe(200);
      expect(await res.json()).toEqual({
        artist: { id: "27", name: "Banda", pictureUrl: "https://cdn.example/p.jpg", albums: 3, fans: 100 },
        top: [
          { type: "track", id: "1", title: "Abertura (Remastered)", subtitle: "Banda — Disco", inLibrary: true },
          { type: "track", id: "2", title: "Outra", subtitle: "Banda — Single", inLibrary: false },
        ],
        releases: [
          { id: "11", title: "Novo", coverUrl: "https://c/x.jpg", recordType: "single", year: 2024, inLibrary: false },
          { id: "12", title: "Ao Vivo", recordType: "compile", year: 2010, inLibrary: false },
          { id: "10", title: "Disco (Deluxe Edition)", recordType: "album", year: 2001, tracks: 14, inLibrary: true },
        ],
      });
    } finally {
      page.cleanup();
    }
  });

  test("artista inexistente é 404; erro de rede é 502", async () => {
    const page = await setup({
      deezerApi: { ...deezerApi, artistTop: () => Promise.reject(new Error("offline")) },
    });
    try {
      await page.addUser("root", "admin");
      const token = await page.login("root");
      expect((await page.api(token, "/downloads/artists/27")).status).toBe(502);
      expect((await page.api(token, "/downloads/artists/abc")).status).toBe(404);
    } finally {
      page.cleanup();
    }
    const missing = await setup({ deezerApi });
    try {
      await missing.addUser("root", "admin");
      expect((await missing.api(await missing.login("root"), "/downloads/artists/99")).status).toBe(404);
    } finally {
      missing.cleanup();
    }
  });

  test("titleKey ignora acentos, caixa e sufixos de edição", () => {
    expect(titleKey("Discovery (Deluxe Edition)")).toBe("discovery");
    expect(titleKey("Ação [Remastered 2011]")).toBe("acao");
    expect(titleKey("Random Access Memories - Remastered")).toBe("random access memories");
    expect(titleKey("(Intro)")).toBe("(intro)");
  });
});
