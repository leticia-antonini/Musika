import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { existsSync, readdirSync } from "node:fs";
import { join } from "node:path";
import type { TrackDto } from "../src/library/catalog.ts";
import { safeName, targetPath } from "../src/library/organize.ts";
import { makeTaggedWav, makeWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
let token: string;

const enc = (s: string) => new TextEncoder().encode(s);

beforeEach(async () => {
  env = await setup();
  // Como o deemix baixava antes: "Artista - Álbum" na raiz, e músicas avulsas soltas.
  await env.writeFile(
    "Willy - Viva La Kid/01 - Abertura.wav",
    await makeTaggedWav({ title: "Abertura", artist: "Willy", album: "Viva La Kid", track: 1 }),
  );
  await env.writeFile("Willy - Viva La Kid/01 - Abertura.lrc", enc("[00:01.00]Oi\n"));
  await env.writeFile("Willy - Viva La Kid/cover.jpg", enc("jpg"));
  await env.writeFile(
    "Willy - Viva La Kid/02 - Segunda.wav",
    await makeTaggedWav({ title: "Segunda", artist: "Willy", album: "Viva La Kid", track: 2 }),
  );
  await env.writeFile(
    "Willy - Solta.wav",
    await makeTaggedWav({ title: "Solta: parte 1?", artist: "Willy/Traq", album: "Solta", track: 3 }),
  );
  // Já no lugar certo: não mexe.
  await env.writeFile(
    "Ana/Disco/01 - Certa.wav",
    await makeTaggedWav({ title: "Certa", artist: "Ana", album: "Disco", track: 1 }),
  );
  // Arquivo que não é música fica onde está, e a pasta dele também.
  await env.writeFile("Willy - Viva La Kid/notas.txt", enc("não apagar"));
  await env.writeFile("Soltas/sem tags.wav", makeWav());
  await env.library.scan();
  await env.addUser("ana");
  token = await env.login("ana");
});

afterEach(() => env.cleanup());

const tracks = async () => (await (await env.api(token, "/tracks")).json()) as TrackDto[];

describe("organizar pastas", () => {
  test("nomes seguros e caminho de destino", () => {
    expect(safeName('a/b:c*?"<>|')).toBe("a_b_c______");
    expect(safeName(".hack")).toBe("_hack");
    expect(safeName("fim. ")).toBe("fim");
    expect(safeName("  ")).toBe("_");
    expect(targetPath({ path: "x/y.OPUS", title: "T", trackNo: 7, album: "Al", albumArtist: "Ar" })).toBe(
      "Ar/Al/07 - T.opus",
    );
    expect(targetPath({ path: "y.mp3", title: "T", trackNo: null, album: "Al", albumArtist: "Ar" })).toBe(
      "Ar/Al/T.mp3",
    );
  });

  test("move para Artista/Álbum/NN - Título, mantendo ids, letras e capa", async () => {
    const before = await tracks();
    const abertura = before.find((t) => t.title === "Abertura") as TrackDto;
    await env.api(token, `/favorites/${abertura.id}`, { method: "PUT" });

    const job = env.organizer.start();
    await env.organizer.idle();
    expect(job).toMatchObject({ status: "completed", total: 5, done: 5, failed: 0, moved: 4 });

    const after = await tracks();
    const paths = Object.fromEntries(after.map((t) => [t.title, t.path]));
    expect(paths).toEqual({
      Abertura: "Willy/Viva La Kid/01 - Abertura.wav",
      Segunda: "Willy/Viva La Kid/02 - Segunda.wav",
      "Solta: parte 1?": "Willy/Solta/03 - Solta_ parte 1_.wav",
      Certa: "Ana/Disco/01 - Certa.wav",
      "sem tags": "Artista desconhecido/Soltas/sem tags.wav",
    });
    expect(after.find((t) => t.title === "Abertura")?.id).toBe(abertura.id);
    expect(await (await env.api(token, "/favorites/ids")).json()).toEqual([abertura.id]);

    const lib = env.libraryDir;
    expect(existsSync(join(lib, "Willy/Viva La Kid/01 - Abertura.lrc"))).toBe(true);
    expect(existsSync(join(lib, "Willy/Viva La Kid/cover.jpg"))).toBe(true);
    // A pasta antiga tinha um arquivo que não é música: fica, sem a capa nem as músicas.
    expect(readdirSync(join(lib, "Willy - Viva La Kid")).sort()).toEqual(["cover.jpg", "notas.txt"]);
    expect(existsSync(join(lib, "Soltas"))).toBe(false);
    expect(existsSync(join(lib, "Willy - Solta.wav"))).toBe(false);

    // A próxima varredura não acha nada sumido nem novo.
    const scan = await env.library.scan();
    expect(scan).toMatchObject({ added: 0, removed: 0 });

    // Rodar de novo não move nada.
    const again = env.organizer.start();
    await env.organizer.idle();
    expect(again.moved).toBe(0);
  });

  test("não sobrescreve outra música com o mesmo destino", async () => {
    await env.writeFile(
      "Outra pasta/x.wav",
      await makeTaggedWav({ title: "Certa", artist: "Ana", album: "Disco", track: 1 }),
    );
    await env.library.scan();
    const job = env.organizer.start();
    await env.organizer.idle();
    expect(job.failed).toBe(0);
    const certas = (await tracks()).filter((t) => t.title === "Certa").map((t) => t.path);
    expect(certas.sort()).toEqual(["Ana/Disco/01 - Certa (1).wav", "Ana/Disco/01 - Certa.wav"]);
  });

  test('pasta que só muda nas maiúsculas vai para o nome do banco, sem " (1)"', async () => {
    // O artista "Ana" já existe; o Deezer mandou "ANA" e o deemix criou outra pasta.
    await env.writeFile(
      "ANA/Disco/02 - Outra.wav",
      await makeTaggedWav({ title: "Outra", artist: "ANA", album: "Disco", track: 2 }),
    );
    await env.library.scan();
    const job = env.organizer.start();
    await env.organizer.idle();
    expect(job.failed).toBe(0);
    expect(readdirSync(join(env.libraryDir, "Ana/Disco")).sort()).toEqual(["01 - Certa.wav", "02 - Outra.wav"]);
    expect(existsSync(join(env.libraryDir, "ANA"))).toBe(false);
  });

  test("não espalha a capa de uma pasta com vários álbuns", async () => {
    // Avulsas soltas na raiz dividiam o cover.jpg que o deemix gravou para a primeira.
    await env.writeFile("cover.jpg", enc("capa de um single"));
    await env.writeFile("Outro single.wav", await makeTaggedWav({ title: "Outro", artist: "Willy", album: "Outro" }));
    await env.library.scan();
    env.organizer.start();
    await env.organizer.idle();
    expect(existsSync(join(env.libraryDir, "Willy/Solta/03 - Solta_ parte 1_.wav"))).toBe(true);
    expect(existsSync(join(env.libraryDir, "Willy/Solta/cover.jpg"))).toBe(false);
    expect(existsSync(join(env.libraryDir, "Willy/Outro/Outro.wav"))).toBe(true);
    expect(existsSync(join(env.libraryDir, "Willy/Outro/cover.jpg"))).toBe(false);
    // A pasta de um álbum só continua levando a capa.
    expect(existsSync(join(env.libraryDir, "Willy/Viva La Kid/cover.jpg"))).toBe(true);
  });

  test("a varredura completa espera a organização terminar", async () => {
    env.organizer.start();
    const scan = env.library.scan();
    await env.organizer.idle();
    const r = await scan;
    expect(r.removed).toBe(0);
    expect(r.added).toBe(0);
  });
});
