/**
 * Exemplos do JSON real do servidor (os mesmos do ApiContractTest do app Kotlin). O TypeScript
 * confere em tempo de compilação que os tipos aceitam esses formatos; o teste confere os campos.
 */
import type { AlbumDetail, LoginResponse, Lyrics } from "@/api/types";

describe("contrato da API", () => {
  it("lê o detalhe de um álbum", () => {
    const album: AlbumDetail = JSON.parse(`
      {"id":1,"title":"Disco","artistId":2,"artistName":"Banda","year":null,"coverId":null,
       "trackCount":1,"duration":1.5,"tracks":[
         {"id":10,"title":"Abertura","artistId":2,"artistName":"Banda","albumId":1,"albumTitle":"Disco",
          "albumArtistName":"Banda","trackNo":1,"discNo":null,"year":null,"genre":null,"duration":1.5,
          "bitrate":128,"mime":"audio/wav","size":16044,"coverId":null,"path":"Banda/01.wav",
          "folder":"Banda","metadataLocked":false,"campoNovo":"ignorado"}]}`);
    expect(album.title).toBe("Disco");
    expect(album.year).toBeNull();
    expect(album.tracks[0]?.trackNo).toBe(1);
  });

  it("lê o login", () => {
    const res: LoginResponse = JSON.parse(`{"token":"abc","user":{"id":1,"username":"admin","role":"admin","createdAt":1}}`);
    expect(res.user.role).toBe("admin");
  });

  it("lê a letra", () => {
    const lyrics: Lyrics = JSON.parse(`{"synced":true,"lines":[{"timeMs":1000,"text":"Oi"},{"timeMs":2000,"text":""}]}`);
    expect(lyrics.synced).toBe(true);
    expect(lyrics.lines[0]?.timeMs).toBe(1000);
  });
});
