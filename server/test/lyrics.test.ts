import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { existsSync } from "node:fs";
import { join } from "node:path";
import type { TrackDto } from "../src/library/catalog.ts";
import { deletePath, movePath } from "../src/library/files.ts";
import { type Lyrics, parseLrc } from "../src/library/lyrics.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

describe("parseLrc", () => {
  test("letra sincronizada, ordenada, com metadados ignorados", () => {
    const r = parseLrc("﻿[ar:Banda]\n[ti:Abertura]\n[00:12.50]Segunda linha\n[00:01.00]Primeira linha\n[01:02.345]Fim");
    expect(r.synced).toBe(true);
    expect(r.lines).toEqual([
      { timeMs: 1000, text: "Primeira linha" },
      { timeMs: 12500, text: "Segunda linha" },
      { timeMs: 62345, text: "Fim" },
    ]);
  });

  test("várias marcações na mesma linha e linhas vazias como pausa", () => {
    const r = parseLrc("[00:10.00][00:30.00]Refrão\r\n[00:20.00]\r\n[00:25]Verso");
    expect(r.lines.map((l) => [l.timeMs, l.text])).toEqual([
      [10000, "Refrão"],
      [20000, ""],
      [25000, "Verso"],
      [30000, "Refrão"],
    ]);
  });

  test("offset e formato enhanced", () => {
    const r = parseLrc("[offset:+500]\n[00:02.00]<00:02.00>Olá <00:02.50>mundo");
    expect(r.lines).toEqual([{ timeMs: 1500, text: "Olá mundo" }]);
    expect(parseLrc("[offset:-1000]\n[00:00.50]x").lines[0]?.timeMs).toBe(1500);
  });

  test("sem marcações de tempo vira letra não sincronizada", () => {
    const r = parseLrc("\n[ar:Banda]\nLinha um\n\nLinha dois\n\n");
    expect(r).toEqual({
      synced: false,
      lines: [
        { timeMs: 0, text: "Linha um" },
        { timeMs: 0, text: "" },
        { timeMs: 0, text: "Linha dois" },
      ],
    });
  });
});

describe("letras na biblioteca", () => {
  let env: TestEnv;
  let token: string;
  let track: TrackDto;

  beforeEach(async () => {
    env = await setup();
    await env.writeFile("Banda/01.wav", await makeTaggedWav({ title: "Abertura", artist: "Banda", album: "Disco" }));
    await env.writeFile("Banda/01.LRC", new TextEncoder().encode("[00:01.00]Oi\n[00:02.00]Tchau"));
    await env.library.scan();
    await env.addUser("ana");
    token = await env.login("ana");
    [track] = (await (await env.api(token, "/tracks")).json()) as [TrackDto];
  });
  afterEach(() => env.cleanup());

  test("API devolve a letra do .lrc com o mesmo nome", async () => {
    const res = await env.api(token, `/tracks/${track.id}/lyrics`);
    expect(res.status).toBe(200);
    const lyrics = (await res.json()) as Lyrics;
    expect(lyrics.synced).toBe(true);
    expect(lyrics.lines.map((l) => l.text)).toEqual(["Oi", "Tchau"]);
  });

  test("404 quando não há letra", async () => {
    await env.writeFile("Outra/02.wav", await makeTaggedWav({ title: "Sem letra" }));
    await env.library.scan();
    const tracks = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    const other = tracks.find((t) => t.title === "Sem letra") as TrackDto;
    expect((await env.api(token, `/tracks/${other.id}/lyrics`)).status).toBe(404);
  });

  test("mover a música leva a letra junto, e apagar remove as duas", async () => {
    await movePath(env.library, "Banda/01.wav", "Novos/Abertura.wav");
    expect(existsSync(join(env.libraryDir, "Novos/Abertura.LRC"))).toBe(true);
    expect((await env.api(token, `/tracks/${track.id}/lyrics`)).status).toBe(200);

    await deletePath(env.library, "Novos/Abertura.wav");
    expect(existsSync(join(env.libraryDir, "Novos/Abertura.LRC"))).toBe(false);
  });
});
