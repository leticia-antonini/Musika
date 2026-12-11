import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { join } from "node:path";
import { parseFile } from "music-metadata/node";
import {
  type AlbumDto,
  type ArtistDto,
  splitArtists,
  splitCommaAlbumArtists,
  splitCommaCredit,
  splitExistingArtists,
  type TrackDto,
} from "../src/library/catalog.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
let token: string;

beforeEach(async () => {
  env = await setup();
  await env.writeFile(
    "Ana/Junto/01.wav",
    await makeTaggedWav({ title: "Dueto", artist: "Ana/Bia", album: "Junto", track: 1 }),
  );
  await env.writeFile(
    "Ana/Junto/02.wav",
    await makeTaggedWav({ title: "Sozinha", artist: "Ana", album: "Junto", track: 2 }),
  );
  await env.writeFile("Rock/01.wav", await makeTaggedWav({ title: "Thunder", artist: "AC/DC", album: "Rock" }));
  await env.library.scan();
  await env.addUser("ana");
  token = await env.login("ana");
});

afterEach(() => env.cleanup());

const json = async <T>(path: string) => (await (await env.api(token, path)).json()) as T;
const artistByName = async (name: string) =>
  (await json<ArtistDto[]>("/artists")).find((a) => a.name === name) as ArtistDto;

describe("vários artistas", () => {
  test("separa nomes por / e ;, sem repetir e sem quebrar AC/DC", () => {
    expect(splitArtists(["Ana/Bia"])).toEqual(["Ana", "Bia"]);
    expect(splitArtists(["Ana; Bia;Cris"])).toEqual(["Ana", "Bia", "Cris"]);
    expect(splitArtists(["Ana", "ana", "Bia"])).toEqual(["Ana", "Bia"]);
    expect(splitArtists(["AC/DC"])).toEqual(["AC/DC"]);
    expect(splitArtists(["AC/DC; Ana"])).toEqual(["AC/DC", "Ana"]);
    expect(splitArtists([" "])).toEqual(["Artista desconhecido"]);
  });

  test("faixa com 'A/B' vira dois artistas, cada um com a faixa na sua página", async () => {
    const names = (await json<ArtistDto[]>("/artists")).map((a) => a.name);
    expect(names).toEqual(["AC/DC", "Ana", "Bia"]);

    const dueto = (await json<TrackDto[]>("/tracks")).find((t) => t.title === "Dueto") as TrackDto;
    expect(dueto.artistName).toBe("Ana, Bia");
    expect(dueto.artists.map((a) => a.name)).toEqual(["Ana", "Bia"]);
    expect(dueto.artistId).toBe(dueto.artists[0]?.id as number);

    const bia = await artistByName("Bia");
    expect(bia.trackCount).toBe(1);
    const page = await json<{ tracks: TrackDto[]; albums: AlbumDto[] }>(`/artists/${bia.id}`);
    expect(page.tracks.map((t) => t.title)).toEqual(["Dueto"]);

    const ana = await artistByName("Ana");
    expect(ana.trackCount).toBe(2);
    // O álbum fica com o primeiro artista, sem se dividir.
    const albums = await json<AlbumDto[]>("/albums");
    expect(albums.filter((a) => a.title === "Junto").map((a) => a.artistName)).toEqual(["Ana"]);
  });

  test("busca pelo segundo artista acha a faixa", async () => {
    const r = await json<{ tracks: TrackDto[] }>("/search?q=bia");
    expect(r.tracks.map((t) => t.title)).toEqual(["Dueto"]);
  });

  test("edição aceita vários artistas separados por ;", async () => {
    const sozinha = (await json<TrackDto[]>("/tracks")).find((t) => t.title === "Sozinha") as TrackDto;
    const { track } = await env.library.updateMetadata(sozinha.id, {
      title: "Sozinha",
      artist: "Ana; Cris",
      album: "Junto",
      albumArtist: "",
      year: null,
      trackNo: 2,
      discNo: null,
      genre: null,
    });
    expect(track.artists.map((a) => a.name)).toEqual(["Ana", "Cris"]);
    const meta = await parseFile(join(env.libraryDir, track.path));
    expect(meta.common.artist).toBe("Ana; Cris");

    await env.library.scan();
    const after = await json<TrackDto>(`/tracks/${sozinha.id}`);
    expect(after.artistName).toBe("Ana, Cris");
  });

  test("artista do álbum 'A, B' só é separado quando os dois são artistas da faixa", async () => {
    expect(splitCommaCredit("Ana, Bia", ["Ana", "Bia"])).toEqual(["Ana", "Bia"]);
    expect(splitCommaCredit("Tyler, The Creator", ["Tyler, The Creator"])).toEqual(["Tyler, The Creator"]);
    expect(splitCommaCredit("Ana, Cris", ["Ana", "Bia"])).toEqual(["Ana, Cris"]);

    await env.writeFile(
      "Willy/Cheat/01.wav",
      await makeTaggedWav({ title: "Cheat", artist: "Willy/Traq", albumArtist: "Willy, Traq", album: "Cheat" }),
    );
    await env.library.scan();
    const cheat = (await json<TrackDto[]>("/tracks")).find((t) => t.title === "Cheat") as TrackDto;
    expect(cheat.artistName).toBe("Willy, Traq");
    expect(cheat.albumArtistName).toBe("Willy");
    const names = (await json<ArtistDto[]>("/artists")).map((a) => a.name);
    expect(names).not.toContain("Willy, Traq");
    expect((await artistByName("Traq")).trackCount).toBe(1);
  });

  test("a migração tira o artista 'A, B' dos álbuns que já existiam", async () => {
    const dueto = (await json<TrackDto[]>("/tracks")).find((t) => t.title === "Dueto") as TrackDto;
    const db = env.db;
    const joined = (db.query("INSERT INTO artists (name) VALUES ('Ana, Bia') RETURNING id").get() as { id: number }).id;
    const album = (
      db.query("INSERT INTO albums (title, artist_id) VALUES ('Junto', $joined) RETURNING id").get({ joined }) as {
        id: number;
      }
    ).id;
    db.query("UPDATE tracks SET album_id = $album WHERE id = $id").run({ album, id: dueto.id });

    splitCommaAlbumArtists(db);

    const after = await json<TrackDto>(`/tracks/${dueto.id}`);
    expect(after.albumArtistName).toBe("Ana");
    expect((await json<ArtistDto[]>("/artists")).map((a) => a.name)).not.toContain("Ana, Bia");
  });

  test("a migração separa artistas que já estavam juntos no banco", async () => {
    // Simula o banco antigo: uma faixa travada apontando para um artista "Ana/Bia" e um álbum dele.
    const dueto = (await json<TrackDto[]>("/tracks")).find((t) => t.title === "Dueto") as TrackDto;
    const db = env.db;
    const joined = (db.query("INSERT INTO artists (name) VALUES ('Ana/Bia') RETURNING id").get() as { id: number }).id;
    const album = (
      db.query("INSERT INTO albums (title, artist_id) VALUES ('Antigo', $joined) RETURNING id").get({ joined }) as {
        id: number;
      }
    ).id;
    db.query("DELETE FROM track_artists WHERE track_id = $id").run({ id: dueto.id });
    db.query("INSERT INTO track_artists (track_id, artist_id, position) VALUES ($id, $joined, 0)").run({
      id: dueto.id,
      joined,
    });
    db.query("UPDATE tracks SET artist_id = $joined, album_id = $album, metadata_locked = 1 WHERE id = $id").run({
      id: dueto.id,
      joined,
      album,
    });

    splitExistingArtists(db);

    const after = await json<TrackDto>(`/tracks/${dueto.id}`);
    expect(after.artists.map((a) => a.name)).toEqual(["Ana", "Bia"]);
    expect(after.albumArtistName).toBe("Ana");
    expect(after.albumTitle).toBe("Antigo");
    const names = (await json<ArtistDto[]>("/artists")).map((a) => a.name);
    expect(names).not.toContain("Ana/Bia");
  });
});
