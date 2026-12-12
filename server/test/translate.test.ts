import { afterEach, describe, expect, test } from "bun:test";
import type { TrackDto } from "../src/library/catalog.ts";
import type { DeeplApi, LyricsTranslation } from "../src/library/translate.ts";
import { makeTaggedWav, setup, type TestEnv } from "./helpers.ts";

/** DeepL falso: traduz trocando o texto por "PT:<texto>" e conta os pedidos. */
function fakeDeepl(language = "EN") {
  const calls: { texts: string[]; context: string }[] = [];
  const api: DeeplApi = async (texts, context) => {
    calls.push({ texts, context });
    return texts.map((text) => ({ text: `PT:${text}`, detectedSourceLanguage: language }));
  };
  return { api, calls };
}

describe("tradução de letras", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  async function prepare(deeplApi: DeeplApi | undefined, lrc: string) {
    env = await setup({ deeplApi });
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
    const deepl = fakeDeepl();
    const { translate } = await prepare(deepl.api, "[00:01.00]Hello\n[00:02.00]\n[00:03.00]World\n[00:04.00]Hello");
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
    // O refrão repetido e a linha vazia não gastam cota; a letra inteira vai como contexto.
    expect(deepl.calls).toEqual([{ texts: ["Hello", "World"], context: "Hello\nWorld" }]);

    // Pedir de novo lê a tradução guardada, sem chamar o DeepL.
    expect(await (await translate()).json()).toEqual(body);
    expect(deepl.calls).toHaveLength(1);
  });

  test("letra já em português não é traduzida", async () => {
    const { translate } = await prepare(fakeDeepl("PT-BR").api, "Olá\nMundo");
    const body = (await (await translate()).json()) as LyricsTranslation;
    expect(body.sameLanguage).toBe(true);
    expect(body.lines).toEqual([]);
  });

  test("sem chave do DeepL responde 503 com o motivo", async () => {
    const { translate } = await prepare(undefined, "[00:01.00]Hello");
    const res = await translate();
    expect(res.status).toBe(503);
    expect(((await res.json()) as { error: string }).error).toContain("MUSIKA_DEEPL_API_KEY");
  });
});
