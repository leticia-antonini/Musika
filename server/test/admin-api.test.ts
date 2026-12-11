import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { existsSync } from "node:fs";
import { join } from "node:path";
import type { TrackDto } from "../src/library/catalog.ts";
import { makeTaggedWav, makeWav, setup, type TestEnv } from "./helpers.ts";

let env: TestEnv;
let admin: string;
let user: string;

beforeEach(async () => {
  env = await setup();
  await env.writeFile(
    "Banda/Disco/01.wav",
    await makeTaggedWav({ title: "Abertura", artist: "Banda", album: "Disco" }),
  );
  await env.library.scan();
  await env.addUser("root", "admin");
  await env.addUser("ana");
  admin = await env.login("root");
  user = await env.login("ana");
});

afterEach(() => env.cleanup());

const json = (body: unknown) => ({ method: "POST", body: JSON.stringify(body) });
const trackId = () => (env.db.query<{ id: number }, []>("SELECT id FROM tracks").get() as { id: number }).id;

describe("API de admin", () => {
  test("só admin", async () => {
    for (const [path, init] of [
      ["/admin/users", {}],
      ["/admin/scan", { method: "POST" }],
      ["/admin/jobs", {}],
    ] as const) {
      expect((await env.api(user, path, init)).status).toBe(403);
    }
  });

  test("varredura e edição de metadados", async () => {
    await env.writeFile(
      "Banda/Disco/02.wav",
      await makeTaggedWav({ title: "Segunda", artist: "Banda", album: "Disco" }),
    );
    const scan = await env.api(admin, "/admin/scan", { method: "POST" });
    expect(await scan.json()).toMatchObject({ added: 1, removed: 0, errors: 0 });

    const id = trackId();
    const res = await env.api(admin, `/admin/tracks/${id}`, {
      method: "PUT",
      body: JSON.stringify({
        title: "Nova",
        artist: "Ana; Bia",
        album: "Outro",
        year: 2020,
        trackNo: 3,
        genre: "Rock",
      }),
    });
    expect(res.status).toBe(200);
    const track = (await (await env.api(admin, `/tracks/${id}`)).json()) as TrackDto;
    expect(track).toMatchObject({
      title: "Nova",
      artistName: "Ana, Bia",
      albumTitle: "Outro",
      albumArtistName: "Ana",
      year: 2020,
      trackNo: 3,
      genre: "Rock",
      metadataLocked: true,
    });
    const bad = await env.api(admin, `/admin/tracks/${id}`, { method: "PUT", body: JSON.stringify({ title: "" }) });
    expect(bad.status).toBe(400);
    const unlocked = (await (
      await env.api(admin, `/admin/tracks/${id}/unlock`, { method: "POST" })
    ).json()) as TrackDto;
    expect(unlocked.metadataLocked).toBe(false);
  });

  test("pastas, mover, enviar e apagar", async () => {
    const id = trackId();
    const folder = await env.api(admin, "/admin/files/folders", json({ parent: "Banda", name: "Novo" }));
    expect(await folder.json()).toEqual({ path: "Banda/Novo" });
    const moved = await env.api(
      admin,
      "/admin/files/move",
      json({ from: "Banda/Disco/01.wav", to: "Banda/Novo/1.wav" }),
    );
    expect(await moved.json()).toEqual({ path: "Banda/Novo/1.wav" });
    expect(((await (await env.api(admin, `/tracks/${id}`)).json()) as TrackDto).path).toBe("Banda/Novo/1.wav");
    expect((await env.api(admin, "/admin/files/move", json({ from: "", to: "x" }))).status).toBe(400);

    const form = new FormData();
    form.set("folder", "Banda/Novo");
    form.append("files", new File([new Uint8Array(makeWav())], "2.wav"));
    form.append("files", new File(["oi"], "notas.txt"));
    const upload = await env.app.request("/api/v1/admin/files/upload", {
      method: "POST",
      headers: { Authorization: `Bearer ${admin}` },
      body: form,
    });
    expect(await upload.json()).toMatchObject({ saved: 1, indexed: 1, rejected: ["notas.txt"] });

    const del = await env.api(admin, "/admin/files/delete", json({ path: "Banda/Novo" }));
    expect(await del.json()).toEqual({ parent: "Banda" });
    expect(existsSync(join(env.libraryDir, "Banda/Novo"))).toBe(false);
    expect((await env.api(admin, `/tracks/${id}`)).status).toBe(404);
  });

  test("tarefas", async () => {
    const started = (await (await env.api(admin, "/admin/jobs/organize", { method: "POST" })).json()) as {
      kind: string;
      id: string;
    };
    expect(started.kind).toBe("organize");
    await env.organizer.idle();
    const job = await env.api(admin, `/admin/jobs/organize/${started.id}`);
    expect(await job.json()).toMatchObject({ kind: "organize", status: "completed", moved: 1 });
    expect((await env.api(admin, "/admin/jobs/nada/1")).status).toBe(404);
    const list = (await (await env.api(admin, "/admin/jobs")).json()) as { kind: string }[];
    expect(list.map((j) => j.kind)).toEqual(["organize"]);
  });

  test("contas", async () => {
    const created = await env.api(admin, "/admin/users", json({ username: "bia", password: "senha-forte-1" }));
    expect(created.status).toBe(201);
    const bia = (await created.json()) as { id: number; role: string };
    expect(bia.role).toBe("user");
    expect((await env.api(admin, "/admin/users", json({ username: "bia", password: "senha-forte-1" }))).status).toBe(
      400,
    );

    const patched = await env.api(admin, `/admin/users/${bia.id}`, {
      method: "PATCH",
      body: JSON.stringify({ role: "admin", password: "outra-senha-1" }),
    });
    expect(await patched.json()).toMatchObject({ username: "bia", role: "admin" });
    const users = (await (await env.api(admin, "/admin/users")).json()) as { username: string }[];
    expect(users.map((u) => u.username)).toEqual(["ana", "bia", "root"]);

    const me = (await (await env.api(admin, "/me")).json()) as { id: number };
    expect((await env.api(admin, `/admin/users/${me.id}`, { method: "DELETE" })).status).toBe(400);
    expect((await env.api(admin, `/admin/users/${bia.id}`, { method: "DELETE" })).status).toBe(204);
  });
});
