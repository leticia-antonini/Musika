import { afterEach, expect, test } from "bun:test";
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
