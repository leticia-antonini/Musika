import { afterEach, describe, expect, test } from "bun:test";
import type { TrackDto } from "../src/library/catalog.ts";
import {
  type LyricsTranslation,
  LyricsTranslator,
  ollamaTranslate,
  type TranslateApi,
} from "../src/library/translate.ts";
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

describe("traduzir todas as letras", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  test("traduz só as que faltam, pula as sem letra e acompanha pela API admin", async () => {
    const fake = fakeTranslator();
    env = await setup({ translateApi: fake.api });
    for (const [file, title] of [
      ["Banda/01.wav", "Um"],
      ["Banda/02.wav", "Dois"],
      ["Outra/01.wav", "Três"],
    ] as const) {
      await env.writeFile(file, await makeTaggedWav({ title, artist: "Banda", album: "Disco" }));
    }
    await env.writeFile("Banda/01.lrc", new TextEncoder().encode("[00:01.00]Hello"));
    await env.writeFile("Outra/01.lrc", new TextEncoder().encode("[00:01.00]Bye"));
    await env.library.scan();
    await env.addUser("adm", "admin");
    const token = await env.login("adm");

    const first = await env.api(token, "/admin/jobs/translate", {
      method: "POST",
      body: JSON.stringify({ path: "Banda" }),
    });
    expect(first.status).toBe(202);
    await env.translator.idle();
    const [job] = (await (await env.api(token, "/admin/jobs")).json()) as Record<string, unknown>[];
    expect(job).toMatchObject({
      kind: "translate",
      path: "Banda",
      status: "completed",
      total: 2,
      translated: 1,
      skipped: 1,
    });
    expect(fake.calls).toEqual([["Hello"]]);

    // A biblioteca toda: "Banda/01" já está guardada, só "Outra/01" vai para o modelo.
    await env.api(token, "/admin/jobs/translate", { method: "POST", body: "{}" });
    await env.translator.idle();
    expect(env.translator.listJobs().find((j) => j.path === "")).toMatchObject({ total: 3, translated: 1, skipped: 2 });
    expect(fake.calls).toEqual([["Hello"], ["Bye"]]);
  });

  test("para na primeira música quando o computador de tradução está desligado", async () => {
    env = await setup({ translateApi: ollamaTranslate("http://127.0.0.1:9", "qwen3:8b") });
    for (const n of ["01", "02"]) {
      await env.writeFile(`Banda/${n}.wav`, await makeTaggedWav({ title: n, artist: "Banda", album: "Disco" }));
      await env.writeFile(`Banda/${n}.lrc`, new TextEncoder().encode("[00:01.00]Hello"));
    }
    await env.library.scan();
    env.translator.start();
    await env.translator.idle();
    expect(env.translator.listJobs()[0]).toMatchObject({ status: "failed", done: 0 });
    expect(env.translator.listJobs()[0]?.error).toContain("não respondeu");
  });

  test("começar de novo não traduz o que já foi traduzido", async () => {
    const fake = fakeTranslator();
    env = await setup({ translateApi: fake.api });
    for (const n of ["01", "02"]) {
      await env.writeFile(`Banda/${n}.wav`, await makeTaggedWav({ title: n, artist: "Banda", album: "Disco" }));
      await env.writeFile(`Banda/${n}.lrc`, new TextEncoder().encode(`[00:01.00]Linha ${n}`));
    }
    await env.library.scan();
    env.translator.start();
    await env.translator.idle();
    const again = env.translator.start();
    await env.translator.idle();
    expect(env.translator.getJob(again.id)).toMatchObject({ status: "completed", translated: 0, skipped: 2 });
    expect(fake.calls).toEqual([["Linha 01"], ["Linha 02"]]);
  });

  test("com dois computadores traduz duas ao mesmo tempo e segue quando um desliga", async () => {
    let active = 0;
    let peak = 0;
    const used: string[] = [];
    const worker =
      (name: string): TranslateApi =>
      async (lines) => {
        active++;
        peak = Math.max(peak, active);
        await Bun.sleep(20);
        active--;
        used.push(name);
        return { sourceLanguage: "EN", texts: lines.map((t) => `PT:${t}`) };
      };
    env = await setup({ translateApi: [worker("a"), worker("b")] });
    for (const n of ["01", "02", "03", "04"]) {
      await env.writeFile(`Banda/${n}.wav`, await makeTaggedWav({ title: n, artist: "Banda", album: "Disco" }));
      await env.writeFile(`Banda/${n}.lrc`, new TextEncoder().encode(`[00:01.00]Linha ${n}`));
    }
    await env.library.scan();
    const job = env.translator.start();
    await env.translator.idle();
    expect(env.translator.getJob(job.id)).toMatchObject({ status: "completed", translated: 4 });
    expect(peak).toBe(2);
    expect(new Set(used)).toEqual(new Set(["a", "b"]));

    // Um desligado: o outro faz tudo, sem a tarefa falhar.
    const fake = fakeTranslator();
    const off = ollamaTranslate("http://127.0.0.1:9", "qwen3:8b");
    const env2 = await setup({ translateApi: [off, fake.api] });
    try {
      for (const n of ["01", "02", "03"]) {
        await env2.writeFile(`Banda/${n}.wav`, await makeTaggedWav({ title: n, artist: "Banda", album: "Disco" }));
        await env2.writeFile(`Banda/${n}.lrc`, new TextEncoder().encode(`[00:01.00]Outra ${n}`));
      }
      await env2.library.scan();
      const second = env2.translator.start();
      await env2.translator.idle();
      expect(env2.translator.getJob(second.id)).toMatchObject({ status: "completed", translated: 3, failed: 0 });
      expect(fake.calls).toHaveLength(3);
    } finally {
      env2.cleanup();
    }
  });

  test("sem Ollama a API admin responde 503", async () => {
    env = await setup();
    await env.addUser("adm", "admin");
    const res = await env.api(await env.login("adm"), "/admin/jobs/translate", { method: "POST", body: "{}" });
    expect(res.status).toBe(503);
  });
});

describe("tradução automática das músicas tocadas", () => {
  let env: TestEnv;
  afterEach(() => env.cleanup());

  async function prepare(translateApi: TranslateApi | undefined) {
    env = await setup({ translateApi });
    for (const n of ["01", "02"]) {
      await env.writeFile(`Banda/${n}.wav`, await makeTaggedWav({ title: n, artist: "Banda", album: "Disco" }));
      await env.writeFile(`Banda/${n}.lrc`, new TextEncoder().encode(`[00:01.00]Hello ${n}`));
    }
    await env.library.scan();
    await env.addUser("ana");
    const token = await env.login("ana");
    const tracks = (await (await env.api(token, "/tracks")).json()) as TrackDto[];
    const play = (id: number) => env.api(token, "/plays", { method: "POST", body: JSON.stringify({ trackId: id }) });
    return { tracks, play };
  }

  test("tocar uma música traduz a letra dela em segundo plano", async () => {
    const fake = fakeTranslator();
    const { tracks, play } = await prepare(fake.api);
    const first = tracks.find((t) => t.title === "01") as TrackDto;
    expect((await play(first.id)).status).toBe(204);
    await env.translator.autoIdle();
    expect(fake.calls).toEqual([["Hello 01"]]);

    // Tocar de novo não traduz outra vez.
    await play(first.id);
    await env.translator.autoIdle();
    expect(fake.calls).toHaveLength(1);
  });

  test("traduz as que já foram tocadas antes e ignora as nunca tocadas", async () => {
    const fake = fakeTranslator();
    const { tracks } = await prepare(undefined);
    const second = tracks.find((t) => t.title === "02") as TrackDto;
    const first = tracks.find((t) => t.title === "01") as TrackDto;
    env.db.query("INSERT INTO plays (user_id, track_id, played_at) VALUES (1, $id, 1)").run({ id: second.id });
    // Escutas importadas do Last.fm não enfileiram tradução (seriam milhares de uma vez).
    env.db
      .query("INSERT INTO plays (user_id, track_id, played_at, source) VALUES (1, $id, 2, 'lastfm')")
      .run({ id: first.id });
    const translator = new LyricsTranslator(env.db, env.library, env.dataDir, fake.api);
    translator.queuePlayed();
    await translator.autoIdle();
    expect(fake.calls).toEqual([["Hello 02"]]);
  });

  test("sem Ollama, tocar continua funcionando", async () => {
    const { tracks, play } = await prepare(undefined);
    expect((await play((tracks[0] as TrackDto).id)).status).toBe(204);
  });
});

describe("ollamaTranslate", () => {
  test("pede JSON estruturado e tenta de novo quando faltam linhas", async () => {
    const requests: { model: string; format: unknown; messages: { content: string }[] }[] = [];
    const server = Bun.serve({
      port: 0,
      async fetch(req) {
        if (new URL(req.url).pathname === "/api/version") return Response.json({ version: "0.0.0" });
        const body = (await req.json()) as (typeof requests)[number];
        requests.push(body);
        // Na primeira vez "esquece" uma linha; na segunda acerta.
        const translations = requests.length === 1 ? { "1": "Olá" } : { "1": "Olá", "2": "Mundo" };
        return Response.json({ message: { content: JSON.stringify({ sourceLanguage: "en", translations }) } });
      },
    });
    try {
      const api = ollamaTranslate(`http://localhost:${server.port}/`, "qwen3:8b");
      expect(await api(["Hello", "World"])).toEqual({ sourceLanguage: "EN", texts: ["Olá", "Mundo"] });
      expect(requests).toHaveLength(2);
      expect(requests[0]?.model).toBe("qwen3:8b");
      // Uma tradução obrigatória por número de linha.
      expect(requests[0]?.format).toMatchObject({
        properties: { translations: { required: ["1", "2"], additionalProperties: false } },
      });
      expect(JSON.parse(requests[0]?.messages[1]?.content ?? "")).toEqual({ lines: { "1": "Hello", "2": "World" } });
    } finally {
      server.stop(true);
    }
  });

  test("computador desligado vira uma mensagem clara", async () => {
    const api = ollamaTranslate("http://127.0.0.1:9", "qwen3:8b");
    await expect(api(["Hello"])).rejects.toThrow("não respondeu");
  });
});
