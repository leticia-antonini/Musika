import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { existsSync } from "node:fs";
import { join } from "node:path";
import { parseFile } from "music-metadata/node";
import type { UpgradeSources } from "../src/library/upgrade.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

const hasFfmpeg = Boolean(Bun.which("ffmpeg"));

let env: TestEnv;
const downloads: string[] = [];

/** Um MP3 de verdade na qualidade pedida, como o deemix entregaria. */
async function mp3(abs: string, kbps: number) {
  const proc = Bun.spawn([
    ...["ffmpeg", "-loglevel", "error", "-nostdin", "-y", "-f", "lavfi", "-i", "sine=d=1"],
    ...["-c:a", "libmp3lame", "-b:a", `${kbps}k`, "-metadata", "title=Do Deezer", abs],
  ]);
  if ((await proc.exited) !== 0) throw new Error("ffmpeg falhou");
}

function sources(kbps = 320): Partial<UpgradeSources> {
  return {
    trackByIsrc: () => Promise.reject(new Error("sem ISRC")),
    searchTracks: async (q) => {
      if (q.includes("Sumida")) return { data: [] };
      const title = /track:"([^"]+)"/.exec(q)?.[1];
      return title ? { data: [{ id: 42, title, artist: { name: "Banda" }, duration: 1 }] } : { data: [] };
    },
    openSession: async () => ({
      download: async (id, dir) => {
        downloads.push(id);
        const abs = join(dir, `${id}.mp3`);
        await mp3(abs, kbps);
        return abs;
      },
    }),
  };
}

const row = (id: number) =>
  env.db
    .query<{ path: string; title: string; source: number | null }, { id: number }>(
      "SELECT path, title, source_bitrate AS source FROM tracks WHERE id = $id",
    )
    .get({ id });
const idOf = (path: string) =>
  (
    env.db.query<{ id: number }, { path: string }>("SELECT id FROM tracks WHERE path = $path").get({ path }) as {
      id: number;
    }
  ).id;

async function prepare(kbps?: number) {
  env = await setup({ upgradeSources: sources(kbps) });
  downloads.length = 0;
  for (const [file, title] of [
    ["01.wav", "Abertura"],
    ["02.wav", "Segunda"],
    ["03.wav", "Sumida"],
  ] as const) {
    await env.writeFile(`Banda/Disco/${file}`, await makeTaggedWav({ title, artist: "Banda", album: "Disco" }));
  }
  await env.writeFile("Banda/Disco/02.lrc", new TextEncoder().encode("[00:00.00]Oi"));
  await env.library.scan();
}

afterEach(() => env.cleanup());

describe("baixar de novo em 320", () => {
  beforeEach(() => {
    downloads.length = 0;
  });

  test.skipIf(!hasFfmpeg)("troca por Opus feito do MP3 320, mantendo id, letra e metadados editados", async () => {
    await prepare();
    // Um Opus convertido de um arquivo de 128 kbps (o WAV de teste) e um WAV de 128 kbps.
    await env.transcoder.toOpus("Banda/Disco/02.wav");
    expect(row(idOf("Banda/Disco/02.opus"))?.source).toBe(128);
    const abertura = idOf("Banda/Disco/01.wav");
    const segunda = idOf("Banda/Disco/02.opus");
    expect(env.upgrader.candidates("Banda").map((t) => t.path)).toEqual([
      "Banda/Disco/01.wav",
      "Banda/Disco/02.opus",
      "Banda/Disco/03.wav",
    ]);

    // Abertura foi editada no painel (travada). Nenhuma fica com as tags do Deezer: só o áudio muda.
    env.db.query("UPDATE tracks SET metadata_locked = 1 WHERE id = $id").run({ id: abertura });
    const job = env.upgrader.start("Banda");
    await env.upgrader.idle();
    expect(job).toMatchObject({ status: "completed", total: 3, upgraded: 2, notFound: 1, failed: 0 });
    expect(downloads).toEqual(["42", "42"]);

    expect(row(abertura)).toMatchObject({ path: "Banda/Disco/01.opus", title: "Abertura", source: 320 });
    expect(row(segunda)).toMatchObject({ path: "Banda/Disco/02.opus", title: "Segunda", source: 320 });
    const meta = await parseFile(join(env.libraryDir, "Banda/Disco/02.opus"));
    expect(meta.common).toMatchObject({ title: "Segunda", album: "Disco", artist: "Banda" });
    const lib = env.libraryDir;
    expect(existsSync(join(lib, "Banda/Disco/01.wav"))).toBe(false);
    expect(existsSync(join(lib, "Banda/Disco/02.lrc"))).toBe(true);
    expect(existsSync(join(lib, "Banda/Disco/03.wav"))).toBe(true);
    expect(existsSync(join(lib, ".musika-upgrade"))).toBe(false);

    // Agora só a que não está no Deezer continua candidata, e a varredura não estranha nada.
    expect(env.upgrader.candidates("").map((t) => t.path)).toEqual(["Banda/Disco/03.wav"]);
    expect(await env.library.scan()).toMatchObject({ added: 0, removed: 0 });
  });

  test.skipIf(!hasFfmpeg)("não aceita o que vier abaixo de 320", async () => {
    await prepare(128);
    const id = idOf("Banda/Disco/01.wav");
    const job = env.upgrader.start("Banda/Disco");
    await env.upgrader.idle();
    expect(job).toMatchObject({ upgraded: 0, failed: 2 });
    expect(job.error).toContain("não 320");
    expect(row(id)?.path).toBe("Banda/Disco/01.wav");
  });

  test("um erro no login para tudo", async () => {
    env = await setup({
      upgradeSources: {
        ...sources(),
        openSession: () => Promise.reject(new Error("A conta do Deezer configurada não tem acesso a MP3 320")),
      },
    });
    await env.writeFile("A/01.wav", await makeTaggedWav({ title: "Abertura", artist: "Banda", album: "Disco" }));
    await env.library.scan();
    if (!env.transcoder.available) return;
    const job = env.upgrader.start("");
    await env.upgrader.idle();
    expect(job.status).toBe("failed");
    expect(job.error).toContain("MP3 320");
  });
});
