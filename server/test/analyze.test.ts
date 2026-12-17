import { afterEach, describe, expect, test } from "bun:test";
import { type AnalyzeApi, type AudioFeatures, parseFeatures } from "../src/library/analyze.ts";
import { WorkerOfflineError } from "../src/library/workers.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

export function fakeFeatures(seed: number, overrides: Partial<AudioFeatures> = {}): AudioFeatures {
  return {
    version: 1,
    bpm: 100 + seed,
    key: "C major",
    loudness: -12,
    happy: 0.5,
    sad: 0.5,
    relaxed: 0.5,
    aggressive: 0.1,
    party: 0.3,
    acoustic: 0.3,
    electronic: 0.3,
    danceability: 0.5,
    instrumental: 0.1,
    genres: [{ name: "Pop---Ballad", score: 0.4 }],
    embedding: Float32Array.from({ length: 8 }, (_, i) => Math.sin(seed + i)),
    ...overrides,
  };
}

describe("análise de áudio", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  const addTracks = async () => {
    await env.writeFile("A/X/01.wav", await makeTaggedWav({ title: "Um", artist: "A", album: "X" }));
    await env.writeFile("A/X/02.wav", await makeTaggedWav({ title: "Dois", artist: "A", album: "X" }));
  };

  test("faixas novas são analisadas depois da varredura", async () => {
    const seen: string[] = [];
    const api: AnalyzeApi = async ({ name }) => {
      seen.push(name);
      return fakeFeatures(seen.length);
    };
    env = await setup({ analyzeApi: api });
    await addTracks();
    await env.library.scan();
    await env.analyzer.idle();
    expect(seen.sort()).toEqual(["01.wav", "02.wav"]);
    const rows = env.db.query("SELECT bpm, genres, length(embedding) AS bytes, error FROM track_features").all() as {
      bpm: number;
      genres: string;
      bytes: number;
      error: string | null;
    }[];
    expect(rows).toHaveLength(2);
    expect(rows[0]?.bytes).toBe(32);
    expect(rows[0]?.error).toBeNull();
    expect(JSON.parse(rows[0]?.genres ?? "[]")[0].name).toBe("Pop---Ballad");
    expect(env.analyzer.counts()).toEqual({ analyzed: 2, pending: 0, failed: 0 });

    // Nada novo: a próxima varredura não cria tarefa.
    await env.library.scan();
    expect(env.analyzer.list()).toHaveLength(1);
  });

  test("falha de um arquivo fica marcada e só o botão tenta de novo", async () => {
    let fail = true;
    env = await setup({
      analyzeApi: async ({ name }) => {
        if (fail && name === "02.wav") throw new Error("arquivo corrompido");
        return fakeFeatures(1);
      },
    });
    await addTracks();
    await env.library.scan();
    await env.analyzer.idle();
    expect(env.analyzer.counts()).toEqual({ analyzed: 1, pending: 0, failed: 1 });
    expect(env.analyzer.list()[0]?.status).toBe("completed_with_errors");

    fail = false;
    expect(env.analyzer.queuePending()).toBeNull();
    env.analyzer.start();
    await env.analyzer.idle();
    expect(env.analyzer.counts()).toEqual({ analyzed: 2, pending: 0, failed: 0 });
  });

  test("analisador desligado deixa as faixas pendentes", async () => {
    env = await setup({
      analyzeApi: async () => {
        throw new WorkerOfflineError("desligado");
      },
    });
    await addTracks();
    await env.library.scan();
    await env.analyzer.idle();
    expect(env.analyzer.list()[0]?.status).toBe("failed");
    expect(env.analyzer.counts()).toEqual({ analyzed: 0, pending: 2, failed: 0 });
  });

  test("lê a resposta do serviço", () => {
    const embedding = Float32Array.from([0.5, -1, 2]);
    const f = parseFeatures({
      version: 1,
      bpm: 120,
      key: "A minor",
      loudness: -10,
      happy: 0.9,
      sad: 0.1,
      relaxed: 0.2,
      aggressive: 0,
      party: 0.7,
      acoustic: 0.1,
      electronic: 0.8,
      danceability: 0.95,
      instrumental: 0.05,
      genres: [{ name: "Electronic---House", score: 0.6 }],
      embedding: Buffer.from(embedding.buffer).toString("base64"),
    });
    expect([...f.embedding]).toEqual([0.5, -1, 2]);
    expect(f.danceability).toBe(0.95);
    expect(() => parseFeatures({ version: 1 })).toThrow();
  });
});
