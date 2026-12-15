import { afterEach, expect, test } from "bun:test";
import { readdir } from "node:fs/promises";
import { join } from "node:path";
import { parseFile } from "music-metadata/node";
import { trackNoFromFile } from "../src/library/regroup.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
afterEach(() => env?.cleanup());

const track = (path: string) =>
  env.db
    .query<{ id: number; album: string; albumArtist: string; trackNo: number | null }, { path: string }>(
      `SELECT t.id, al.title AS album, ar.name AS albumArtist, t.track_no AS trackNo
       FROM tracks t JOIN albums al ON al.id = t.album_id JOIN artists ar ON ar.id = al.artist_id
       WHERE t.path = $path`,
    )
    .get({ path });

test("número da faixa pelo nome do arquivo", () => {
  expect(trackNoFromFile("Banda/Disco/07 - Sete.opus")).toBe(7);
  expect(trackNoFromFile("Banda/Disco/Sete.opus")).toBeNull();
});

test("devolve ao álbum da pasta as faixas com as tags de outro lançamento", async () => {
  env = await setup();
  const wav = (title: string, album: string, track: number, albumArtist = "Banda") =>
    makeTaggedWav({ title, artist: "Banda", album, albumArtist, track });
  // Como ficou depois do "Baixar de novo em 320": a 02 achou o single, a 03 uma coletânea.
  await env.writeFile("Banda/Disco/01 - Abertura.wav", await wav("Abertura", "Disco", 1));
  await env.writeFile("Banda/Disco/02 - Segunda.wav", await wav("Segunda", "Segunda", 1));
  await env.writeFile("Banda/Disco/03 - Terceira.wav", await wav("Terceira", "Hits 2000", 14, "Vários"));
  await env.writeFile("Banda/Disco/04 - Editada.wav", await wav("Editada", "Outro", 1));
  // Pasta em que nenhuma ficou no álbum: vale o nome dela, com o artista da pasta de cima.
  await env.writeFile("Banda/Perdido/01 - Um.wav", await wav("Um", "Um", 1));
  await env.writeFile("Banda/Perdido/02 - Dois.wav", await wav("Dois", "Dois", 1));
  // Pasta que não é Artista/Álbum: fica como está.
  await env.writeFile("Soltas/a.wav", await wav("A", "Álbum A", 1));
  await env.writeFile("Soltas/b.wav", await wav("B", "Álbum B", 1));
  await env.library.scan();
  const editada = track("Banda/Disco/04 - Editada.wav")?.id as number;
  env.db.query("UPDATE tracks SET metadata_locked = 1 WHERE id = $id").run({ id: editada });
  const segunda = track("Banda/Disco/02 - Segunda.wav")?.id;

  const job = env.regrouper.start();
  await env.regrouper.idle();
  expect(job).toMatchObject({ status: "completed", total: 4, moved: 4, failed: 0 });

  expect(track("Banda/Disco/02 - Segunda.wav")).toEqual({
    id: segunda as number,
    album: "Disco",
    albumArtist: "Banda",
    trackNo: 2,
  });
  expect(track("Banda/Disco/03 - Terceira.wav")).toMatchObject({ album: "Disco", albumArtist: "Banda", trackNo: 3 });
  expect(track("Banda/Disco/04 - Editada.wav")).toMatchObject({ album: "Outro" });
  expect(track("Banda/Perdido/01 - Um.wav")).toMatchObject({ album: "Perdido", trackNo: 1 });
  expect(track("Banda/Perdido/02 - Dois.wav")).toMatchObject({ album: "Perdido", trackNo: 2 });
  expect(track("Soltas/a.wav")).toMatchObject({ album: "Álbum A" });

  // Gravado no arquivo: uma varredura completa não desfaz, e não há mais nada a reagrupar.
  const meta = await parseFile(join(env.libraryDir, "Banda/Disco/03 - Terceira.wav"));
  expect(meta.common).toMatchObject({ album: "Disco", albumArtist: "Banda", trackNumber: 3 });
  await env.library.scan();
  expect(track("Banda/Disco/03 - Terceira.wav")).toMatchObject({ album: "Disco" });
  expect(env.regrouper.plan()).toEqual([]);
});

test("junta pastas que só mudam nas maiúsculas, mantendo ids, letras e capa", async () => {
  env = await setup();
  const wav = (title: string) => makeTaggedWav({ title, artist: "Clube", album: "Clube da Esquina" });
  await env.writeFile("Milton/Clube da Esquina/01 - Um.wav", await wav("Um"));
  await env.writeFile("Milton/Clube da Esquina/02 - Dois.wav", await wav("Dois"));
  await env.writeFile("Milton/Clube da Esquina/cover.jpg", new Uint8Array([1]));
  await env.writeFile("Milton/Clube Da Esquina/03 - Tres.wav", await wav("Tres"));
  await env.writeFile("Milton/Clube Da Esquina/03 - Tres.lrc", new TextEncoder().encode("[00:00.00]Oi"));
  await env.writeFile("Milton/Clube Da Esquina/02 - Dois.wav", await wav("Dois"));
  await env.writeFile("Milton/Clube Da Esquina/cover.jpg", new Uint8Array([2]));
  await env.writeFile("MILTON/Clube da Esquina/04 - Quatro.wav", await wav("Quatro"));
  await env.library.scan();
  const tres = track("Milton/Clube Da Esquina/03 - Tres.wav")?.id;
  const quatro = track("MILTON/Clube da Esquina/04 - Quatro.wav")?.id;

  const job = env.regrouper.start();
  await env.regrouper.idle();
  expect(job).toMatchObject({ status: "completed", mergedFolders: 2, duplicates: 1 });

  const dir = join(env.libraryDir, "Milton/Clube da Esquina");
  expect((await readdir(env.libraryDir)).sort()).toEqual(["Milton"]);
  expect((await readdir(join(env.libraryDir, "Milton"))).sort()).toEqual(["Clube da Esquina"]);
  expect((await readdir(dir)).sort()).toEqual([
    "01 - Um.wav",
    "02 - Dois (1).wav",
    "02 - Dois.wav",
    "03 - Tres.lrc",
    "03 - Tres.wav",
    "04 - Quatro.wav",
    "cover.jpg",
  ]);
  expect(track("Milton/Clube da Esquina/03 - Tres.wav")?.id).toBe(tres as number);
  expect(track("Milton/Clube da Esquina/04 - Quatro.wav")?.id).toBe(quatro as number);
  expect(await env.library.scan()).toMatchObject({ added: 0, removed: 0 });
});

test.skipIf(!Bun.which("ffmpeg"))("MP3 com ID3v2.3 fica corrigido só no banco, travado", async () => {
  env = await setup();
  await env.writeFile(
    "Janet/janet/01 - Um.wav",
    await makeTaggedWav({ title: "Um", artist: "Janet", album: "janet", track: 1 }),
  );
  const abs = join(env.libraryDir, "Janet/janet/09 - Nove.mp3");
  const proc = Bun.spawn([
    ...["ffmpeg", "-loglevel", "error", "-nostdin", "-y", "-f", "lavfi", "-i", "sine=d=1", "-id3v2_version", "3"],
    ...["-metadata", "title=Nove", "-metadata", "artist=Janet", "-metadata", "album=Single", abs],
  ]);
  expect(await proc.exited).toBe(0);
  await env.library.scan();

  const job = env.regrouper.start();
  await env.regrouper.idle();
  expect(job).toMatchObject({ status: "completed", moved: 1, failed: 0 });
  expect(track("Janet/janet/09 - Nove.mp3")).toMatchObject({ album: "janet", trackNo: 9 });
  await env.library.scan();
  expect(track("Janet/janet/09 - Nove.mp3")).toMatchObject({ album: "janet" });
});
