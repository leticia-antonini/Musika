import { describe, expect, test } from "bun:test";
import { parseRange } from "../src/api/stream.ts";
import { normalizeRel, PathError, toAbsolute } from "../src/library/paths.ts";

describe("normalizeRel", () => {
  test("normaliza separadores e barras", () => {
    expect(normalizeRel("")).toBe("");
    expect(normalizeRel("/")).toBe("");
    expect(normalizeRel("a\\b/")).toBe("a/b");
    expect(normalizeRel("a/./b//c")).toBe("a/b/c");
  });

  test("não deixa sair da biblioteca", () => {
    expect(normalizeRel("../etc/passwd")).toBe("etc/passwd");
    expect(normalizeRel("a/../../b")).toBe("b");
    expect(() => normalizeRel("a\0b")).toThrow(PathError);
    expect(toAbsolute("/lib", "../x")).toBe("/lib/x");
  });
});

describe("parseRange", () => {
  test("intervalos válidos", () => {
    expect(parseRange("bytes=0-99", 1000)).toEqual([0, 99]);
    expect(parseRange("bytes=900-", 1000)).toEqual([900, 999]);
    expect(parseRange("bytes=-100", 1000)).toEqual([900, 999]);
    expect(parseRange("bytes=500-5000", 1000)).toEqual([500, 999]);
  });

  test("intervalos inválidos", () => {
    expect(parseRange("bytes=1000-", 1000)).toBeNull();
    expect(parseRange("bytes=5-1", 1000)).toBeNull();
    expect(parseRange("bytes=-", 1000)).toBeNull();
    expect(parseRange("items=0-1", 1000)).toBeNull();
  });
});
