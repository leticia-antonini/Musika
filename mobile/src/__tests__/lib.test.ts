import { normalizeServerUrl } from "@/api/client";
import { audioInfo, formatDuration, plural } from "@/lib/format";
import { currentLineIndex } from "@/lib/lyrics";
import { chunk, fetchAll } from "@/lib/paging";
import { filterByQuery, searchKey, stableKeys } from "@/lib/search";
import { moved, shuffled } from "@/lib/shuffle";
import { isNewer, parseVersion } from "@/lib/version";

describe("normalizeServerUrl", () => {
  it("põe http e uma barra no fim", () => {
    expect(normalizeServerUrl("192.168.0.10:4533")).toBe("http://192.168.0.10:4533/");
    expect(normalizeServerUrl(" https://musica.exemplo.com// ")).toBe("https://musica.exemplo.com/");
  });
});

describe("formatação", () => {
  it("formata durações", () => {
    expect(formatDuration(0)).toBe("0:00");
    expect(formatDuration(187.9)).toBe("3:07");
    expect(formatDuration(3723)).toBe("1:02:03");
  });
  it("plural", () => {
    expect(plural(1, "música", "músicas")).toBe("1 música");
    expect(plural(3, "música", "músicas")).toBe("3 músicas");
  });
  it("descreve o áudio", () => {
    expect(audioInfo({ mime: "audio/flac", bitrate: 941 })).toBe("FLAC · 941 kbps");
    expect(audioInfo({ mime: "audio/mpeg", bitrate: null })).toBe("MP3");
    expect(audioInfo(undefined)).toBeNull();
  });
});

describe("busca local", () => {
  it("ignora acentos e maiúsculas", () => {
    expect(searchKey("Canção ÉPICA")).toBe("cancao epica");
    const items = [{ t: "Coração" }, { t: "Outra" }];
    expect(filterByQuery(items, "  CORACAO ", (i) => [i.t])).toEqual([{ t: "Coração" }]);
    expect(filterByQuery(items, "", (i) => [i.t])).toBe(items);
  });
  it("gera chaves estáveis para itens repetidos", () => {
    expect(stableKeys([1, 2, 1], (x) => x)).toEqual(["1#1", "2#1", "1#2"]);
  });
});

describe("versões", () => {
  it("compara", () => {
    expect(parseVersion("v1.2.3-beta")).toEqual([1, 2, 3]);
    expect(parseVersion("abc")).toBeNull();
    expect(isNewer("v0.9.1", "0.9.0")).toBe(true);
    expect(isNewer("v0.9.0", "0.9.0")).toBe(false);
    expect(isNewer("v0.10.0", "0.9.9")).toBe(true);
    expect(isNewer("v1.0", "1.0.1")).toBe(false);
  });
});

describe("letra", () => {
  const lines = [
    { timeMs: 1000, text: "a" },
    { timeMs: 2000, text: "b" },
    { timeMs: 5000, text: "c" },
  ];
  it("acha a linha atual", () => {
    expect(currentLineIndex(lines, 500)).toBe(-1);
    expect(currentLineIndex(lines, 1000)).toBe(0);
    expect(currentLineIndex(lines, 4999)).toBe(1);
    expect(currentLineIndex(lines, 99999)).toBe(2);
  });
});

describe("listas", () => {
  it("embaralha sem perder itens", () => {
    const out = shuffled([1, 2, 3, 4, 5]);
    expect([...out].sort()).toEqual([1, 2, 3, 4, 5]);
  });
  it("move itens", () => {
    expect(moved([1, 2, 3], 0, 2)).toEqual([2, 3, 1]);
  });
  it("divide em linhas", () => {
    expect(chunk([1, 2, 3], 2)).toEqual([[1, 2], [3]]);
  });
  it("busca todas as páginas", async () => {
    const data = Array.from({ length: 250 }, (_, i) => i);
    const all = await fetchAll(async (limit, offset) => data.slice(offset, offset + limit));
    expect(all).toHaveLength(250);
  });
});
