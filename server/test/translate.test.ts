import { afterEach, describe, expect, test } from "bun:test";
import type { TrackDto } from "../src/library/catalog.ts";
import { type LyricsTranslation, ollamaTranslate, type TranslateApi } from "../src/library/translate.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

/** Tradutor falso: troca o texto por "PT:<texto>" e guarda os pedidos. */
function fakeTranslator(language = "EN") {
  const calls: string[][] = [];
  const api: TranslateApi = async (lines) => {
    calls.push(lines);
    return { sourceLanguage: language, texts: lines.map((text) => `PT:${text}`) };
  };
  return { api, calls };
}

describe("tradução de letras", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  async function prepare(translateApi: TranslateApi | undefined, lrc: string) {
    env = await setup({ translateApi });
    await env.writeFile("Banda/01.wav", await makeTaggedWav({ title: "Abertura", artist: "Banda", album: "Disco" }));
    await env.writeFile("Banda/01.lrc", new TextEncoder().encode(lrc));
    await env.library.scan();
    await env.addUser("ana");
    const token = await env.login("ana");
    const [track] = (await (await env.api(token, "/tracks")).json()) as [TrackDto];
    const translate = () => env.api(token, `/tracks/${(track as TrackDto).id}/lyrics/translation`, { method: "POST" });
    return { translate };
  }

  test("traduz linha a linha mantendo os tempos, uma vez só por texto, e guarda", async () => {
    const fake = fakeTranslator();
    const { translate } = await prepare(fake.api, "[00:01.00]Hello\n[00:02.00]\n[00:03.00]World\n[00:04.00]Hello");
    const res = await translate();
    expect(res.status).toBe(200);
    const body = (await res.json()) as LyricsTranslation;
    expect(body).toEqual({
      sourceLanguage: "EN",
      sameLanguage: false,
      lines: [
        { timeMs: 1000, text: "PT:Hello" },
        { timeMs: 2000, text: "" },
        { timeMs: 3000, text: "PT:World" },
        { timeMs: 4000, text: "PT:Hello" },
      ],
    });
    // O refrão repetido e a linha vazia não vão de novo para o modelo.
    expect(fake.calls).toEqual([["Hello", "World"]]);

    // Pedir de novo lê a tradução guardada, sem chamar o tradutor.
    expect(await (await translate()).json()).toEqual(body);
    expect(fake.calls).toHaveLength(1);
  });

  test("letra já em português não é traduzida", async () => {
    const { translate } = await prepare(fakeTranslator("PT").api, "Olá\nMundo");
    const body = (await (await translate()).json()) as LyricsTranslation;
    expect(body.sameLanguage).toBe(true);
    expect(body.lines).toEqual([]);
  });

  test("sem Ollama configurado responde 503 com o motivo", async () => {
    const { translate } = await prepare(undefined, "[00:01.00]Hello");
    const res = await translate();
    expect(res.status).toBe(503);
    expect(((await res.json()) as { error: string }).error).toContain("MUSIKA_OLLAMA_URL");
  });
});

describe("ollamaTranslate", () => {
  test("pede JSON estruturado e tenta de novo quando faltam linhas", async () => {
    const requests: { model: string; format: unknown; messages: { content: string }[] }[] = [];
    const server = Bun.serve({
      port: 0,
      async fetch(req) {
        const body = (await req.json()) as (typeof requests)[number];
        requests.push(body);
        // Na primeira vez "esquece" uma linha; na segunda acerta.
        const translations = requests.length === 1 ? ["Olá"] : ["Olá", "Mundo"];
        return Response.json({ message: { content: JSON.stringify({ sourceLanguage: "en", translations }) } });
      },
    });
    try {
      const api = ollamaTranslate(`http://localhost:${server.port}/`, "qwen3:8b");
      expect(await api(["Hello", "World"])).toEqual({ sourceLanguage: "EN", texts: ["Olá", "Mundo"] });
      expect(requests).toHaveLength(2);
      expect(requests[0]?.model).toBe("qwen3:8b");
      expect(requests[0]?.format).toMatchObject({ type: "object" });
      expect(JSON.parse(requests[0]?.messages[1]?.content ?? "")).toEqual({ lines: ["Hello", "World"] });
    } finally {
      server.stop(true);
    }
  });

  test("computador desligado vira uma mensagem clara", async () => {
    const api = ollamaTranslate("http://127.0.0.1:9", "qwen3:8b");
    await expect(api(["Hello"])).rejects.toThrow("não respondeu");
  });
});
