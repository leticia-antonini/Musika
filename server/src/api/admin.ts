import { Hono } from "hono";
import { bodyLimit } from "hono/body-limit";
import { z } from "zod";
import { createUser, deleteUser, getUser, listUsers, setPassword, setRole } from "../auth/users.ts";
import { type AppEnv, type Deps, forbidden, idParam, notFound, parseJson } from "../http.ts";
import { getTrack } from "../library/catalog.ts";
import { createFolder, deletePath, movePath, saveUploads } from "../library/files.ts";
import { parentOf } from "../library/paths.ts";

/** Tarefas de manutenção da biblioteca que o app acompanha por polling. */
export const ADMIN_JOB_KINDS = ["organize", "covers", "upgrade", "translate"] as const;
type AdminJobKind = (typeof ADMIN_JOB_KINDS)[number];

const nullableInt = z.number().int().min(0).max(9999).nullable().optional();

/**
 * O que o painel `/admin` faz, para o app (só contas admin): varredura, edição de metadados, arquivos
 * e pastas, organizar pastas, corrigir capas, baixar de novo em 320 e contas. Montado em
 * `/api/v1/admin`, atrás do mesmo Bearer do resto da API.
 */
export function adminApiRoutes({ db, library, config, organizer, covers, upgrader, translator }: Deps) {
  const admin = new Hono<AppEnv>();
  admin.use("*", (c, next) => {
    if (c.get("user").role !== "admin") forbidden("Só administradores podem fazer isso.");
    return next();
  });

  admin.post("/scan", async (c) => {
    const r = await library.scan();
    return c.json({ added: r.added, updated: r.updated, removed: r.removed, errors: r.errors.length });
  });

  // Metadados. A faixa (com todos os campos editáveis) vem de GET /tracks/:id.
  admin.put("/tracks/:id", async (c) => {
    const id = idParam(c);
    const body = await parseJson(
      c,
      z.object({
        title: z.string().trim().min(1).max(500),
        artist: z.string().trim().min(1).max(500),
        album: z.string().trim().min(1).max(500),
        albumArtist: z.string().trim().max(500).optional(),
        year: nullableInt,
        trackNo: nullableInt,
        discNo: nullableInt,
        genre: z.string().trim().max(200).nullable().optional(),
      }),
    );
    if (!getTrack(db, id)) notFound("Faixa não encontrada.");
    const r = await library.updateMetadata(id, {
      title: body.title,
      artist: body.artist,
      album: body.album,
      albumArtist: body.albumArtist || body.artist,
      year: body.year ?? null,
      trackNo: body.trackNo ?? null,
      discNo: body.discNo ?? null,
      genre: body.genre || null,
    });
    return c.json(r);
  });
  admin.post("/tracks/:id/unlock", async (c) => {
    const id = idParam(c);
    if (!getTrack(db, id)) notFound("Faixa não encontrada.");
    await library.unlockMetadata(id);
    return c.json(getTrack(db, id));
  });

  // Arquivos e pastas (a listagem é GET /folders?path=).
  admin.post("/files/folders", async (c) => {
    const body = await parseJson(c, z.object({ parent: z.string().max(4096).default(""), name: z.string().max(200) }));
    return c.json({ path: await createFolder(library, body.parent, body.name) }, 201);
  });
  admin.post("/files/move", async (c) => {
    const body = await parseJson(c, z.object({ from: z.string().max(4096), to: z.string().max(4096) }));
    return c.json({ path: await movePath(library, body.from, body.to) });
  });
  admin.post("/files/delete", async (c) => {
    const body = await parseJson(c, z.object({ path: z.string().max(4096) }));
    await deletePath(library, body.path);
    return c.json({ parent: parentOf(body.path) });
  });
  admin.post("/files/upload", bodyLimit({ maxSize: config.maxUploadBytes }), async (c) => {
    const body = await c.req.parseBody({ all: true });
    const folder = typeof body.folder === "string" ? body.folder : "";
    const raw = body.files;
    const files = (Array.isArray(raw) ? raw : [raw]).filter((f): f is File => f instanceof File && f.size > 0);
    if (files.length === 0) return c.json({ error: "Escolha ao menos um arquivo." }, 400);
    const r = await saveUploads(library, folder, files);
    return c.json({
      saved: r.saved.length,
      indexed: r.scan.added + r.scan.updated,
      rejected: r.rejected,
      errors: r.scan.errors.map((e) => e.path),
    });
  });

  // Tarefas: organizar pastas, corrigir capas, baixar de novo em 320 e traduzir letras.
  const jobsOf = (kind: AdminJobKind) =>
    (kind === "translate"
      ? translator.listJobs()
      : (kind === "organize" ? organizer : kind === "covers" ? covers : upgrader).list()
    ).map((job) => ({ kind, ...job }));
  admin.get("/jobs", (c) => c.json(ADMIN_JOB_KINDS.flatMap(jobsOf).sort((a, b) => b.createdAt - a.createdAt)));
  admin.get("/jobs/:kind/:id", (c) => {
    const kind = ADMIN_JOB_KINDS.find((k) => k === c.req.param("kind")) ?? notFound();
    return c.json(jobsOf(kind).find((j) => j.id === c.req.param("id")) ?? notFound());
  });
  admin.post("/jobs/organize", (c) => c.json({ kind: "organize", ...organizer.start() }, 202));
  admin.post("/jobs/covers", (c) => c.json({ kind: "covers", ...covers.start() }, 202));
  admin.post("/jobs/upgrade", async (c) => {
    const body = await parseJson(c, z.object({ path: z.string().max(4096).default("") }));
    try {
      return c.json({ kind: "upgrade", ...upgrader.start(body.path) }, 202);
    } catch (error) {
      return c.json({ error: error instanceof Error ? error.message : String(error) }, 503);
    }
  });

  admin.post("/jobs/translate", async (c) => {
    const body = await parseJson(c, z.object({ path: z.string().max(4096).default("") }));
    try {
      return c.json({ kind: "translate", ...translator.start(body.path) }, 202);
    } catch (error) {
      return c.json({ error: error instanceof Error ? error.message : String(error) }, 503);
    }
  });

  // Contas
  const role = z.enum(["admin", "user"]);
  admin.get("/users", (c) => c.json(listUsers(db)));
  admin.post("/users", async (c) => {
    const body = await parseJson(
      c,
      z.object({ username: z.string().trim(), password: z.string(), role: role.default("user") }),
    );
    return c.json(await createUser(db, body.username, body.password, body.role), 201);
  });
  admin.patch("/users/:id", async (c) => {
    const id = idParam(c);
    const body = await parseJson(c, z.object({ role: role.optional(), password: z.string().optional() }));
    if (!getUser(db, id)) notFound("Usuário não encontrado.");
    if (body.role) setRole(db, id, body.role);
    if (body.password !== undefined) await setPassword(db, id, body.password);
    return c.json(getUser(db, id));
  });
  admin.delete("/users/:id", (c) => {
    const id = idParam(c);
    if (id === c.get("user").id) return c.json({ error: "Não é possível remover a própria conta." }, 400);
    deleteUser(db, id);
    return c.body(null, 204);
  });

  return admin;
}
