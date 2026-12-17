import { type Context, Hono } from "hono";
import { bearerAuth } from "hono/bearer-auth";
import { HTTPException } from "hono/http-exception";
import { z } from "zod";
import pkg from "../../package.json" with { type: "json" };
import { clientIp, tooManyAttempts } from "../auth/ratelimit.ts";
import { createSession, deleteSession, resolveSession } from "../auth/sessions.ts";
import { setPassword, verifyPassword } from "../auth/users.ts";
import { DeezerNotFoundError, DOWNLOAD_KINDS } from "../downloader.ts";
import {
  type AppEnv,
  badRequest,
  type Deps,
  forbidden,
  idParam,
  notFound,
  optionalInt,
  pageParams,
  parseJson,
} from "../http.ts";
import * as catalog from "../library/catalog.ts";
import { listFolder } from "../library/files.ts";
import { COVER_ID_RE } from "../library/library.ts";
import { LyricsUnavailableError } from "../library/lrclib.ts";
import { readLyrics } from "../library/lyrics.ts";
import { toAbsolute } from "../library/paths.ts";
import { TranscoderUnavailableError } from "../library/transcode.ts";
import { TranslationError, TranslationUnavailableError } from "../library/translate.ts";
import * as history from "../listening/history.ts";
import {
  LastfmBusyError,
  LastfmError,
  LastfmFileError,
  LastfmNoUserError,
  LastfmUnavailableError,
  LastfmUserNotFoundError,
} from "../listening/lastfm.ts";
import * as stats from "../listening/stats.ts";
import { Mixes } from "../smart/mixes.ts";
import { similarTracks } from "../smart/similar.ts";
import { recordSkips } from "../smart/skips.ts";
import * as userdata from "../userdata.ts";
import { upgradeWebSocket } from "../ws.ts";
import { adminApiRoutes } from "./admin.ts";
import { fileResponse } from "./stream.ts";

export const API_VERSION = 1;

const STREAM_PATH = /\/tracks\/\d+\/stream$/;

/**
 * API REST consumida pelo app Android, montada em /api/v1.
 * Autenticação: `Authorization: Bearer <token>` obtido em POST /auth/login.
 */
export function apiRoutes(deps: Deps) {
  const { db, library, downloader, transcoder, lyrics, translator, lastfm, config, loginLimiter } = deps;
  const api = new Hono<AppEnv>();

  api.get("/server", (c) => c.json({ name: "Musika", version: pkg.version, apiVersion: API_VERSION }));

  api.post("/auth/login", async (c) => {
    const body = await parseJson(
      c,
      z.object({ username: z.string(), password: z.string(), deviceName: z.string().max(100).optional() }),
    );
    const ip = clientIp(c, config.trustProxy);
    const wait = loginLimiter.retryAfter(ip, body.username);
    if (wait > 0) {
      c.header("Retry-After", String(wait));
      return c.json({ error: tooManyAttempts(wait) }, 429);
    }
    const user = await verifyPassword(db, body.username, body.password);
    if (!user) {
      loginLimiter.fail(ip, body.username);
      return c.json({ error: "Usuário ou senha incorretos." }, 401);
    }
    loginLimiter.succeed(ip, body.username);
    const token = createSession(db, user.id, "api", body.deviceName);
    return c.json({ token, user });
  });

  // Tudo abaixo exige token.
  const verifyToken = (token: string, c: Context<AppEnv>) => {
    const user = resolveSession(db, token, "api");
    if (!user) return false;
    c.set("user", user);
    c.set("token", token);
    return true;
  };
  const bearer = bearerAuth({ verifyToken: (token, c) => verifyToken(token, c as Context<AppEnv>) });
  api.use("*", async (c, next) => {
    // O player de fila do app (expo-audio) não manda cabeçalhos no áudio: o stream também aceita
    // o token em `?token=`. Só ele; o resto da API continua exigindo o cabeçalho.
    const queryToken = c.req.query("token");
    if (queryToken && !c.req.header("Authorization") && STREAM_PATH.test(c.req.path)) {
      if (!verifyToken(queryToken, c)) return c.json({ error: "Sessão inválida. Entre de novo." }, 401);
      return next();
    }
    return bearer(c as never, next);
  });

  api.post("/auth/logout", (c) => {
    deleteSession(db, c.get("token"));
    return c.body(null, 204);
  });

  api.get("/me", (c) => c.json(c.get("user")));

  api.route("/admin", adminApiRoutes(deps));

  // Progresso de todas as tarefas (downloads, Opus, letras, organizar, capas, 320, tradução), ao vivo.
  // A 1ª mensagem traz todas as listas; as seguintes, só as que mudaram, cada uma inteira.
  api.get("/events", (c) => {
    if (c.get("user").role !== "admin") forbidden("Só administradores acompanham as tarefas.");
    return upgradeWebSocket(c, (send) => deps.events.subscribe((changed) => send(JSON.stringify(changed))));
  });

  // Downloads são executados dentro do processo Musika pela biblioteca deemix. Como gravam na
  // biblioteca compartilhada, só contas admin podem usar (e ver a fila).
  api.use("/downloads/*", (c, next) => {
    if (c.get("user").role !== "admin") forbidden("Só administradores podem baixar músicas.");
    return next();
  });
  api.get("/downloads", (c) => c.json(downloader.list()));
  // Antes de /downloads/:id, senão "search" seria lido como id de job.
  api.get("/downloads/search", async (c) => {
    const query = z
      .object({ q: z.string().trim().min(1).max(200), type: z.enum(DOWNLOAD_KINDS).optional() })
      .safeParse({ q: c.req.query("q") ?? "", type: c.req.query("type") || undefined });
    if (!query.success) badRequest("Informe o que buscar (até 200 caracteres) e um tipo válido.");
    try {
      return c.json(await downloader.search(query.data.q, query.data.type));
    } catch {
      return c.json({ error: "Não foi possível buscar no Deezer." }, 502);
    }
  });
  // Página do artista: top músicas e lançamentos, marcando o que já está na biblioteca.
  api.get("/downloads/artists/:id", async (c) => {
    const id = c.req.param("id");
    if (!/^\d{1,20}$/.test(id)) notFound();
    try {
      return c.json(await downloader.artistPage(id));
    } catch (error) {
      if (error instanceof DeezerNotFoundError) notFound();
      return c.json({ error: "Não foi possível abrir o artista no Deezer." }, 502);
    }
  });
  api.post("/downloads", async (c) => {
    const body = await parseJson(
      c,
      z.object({
        type: z.enum(DOWNLOAD_KINDS),
        id: z.string().regex(/^\d{1,20}$/),
        title: z.string().trim().max(300),
      }),
    );
    if (!downloader.enabled) {
      return c.json({ error: "Configure email/senha do Deezer ou ARL no servidor." }, 503);
    }
    try {
      return c.json(downloader.enqueue(body), 202);
    } catch (error) {
      return c.json({ error: error instanceof Error ? error.message : String(error) }, 400);
    }
  });
  api.get("/downloads/:id", (c) => c.json(downloader.get(c.req.param("id")) ?? notFound()));

  // Conversão para Opus do que já está na biblioteca (arquivo ou pasta). Também reescreve arquivos
  // compartilhados, então só admin.
  api.use("/transcodes/*", (c, next) => {
    if (c.get("user").role !== "admin") forbidden("Só administradores podem converter músicas.");
    return next();
  });
  api.get("/transcodes", (c) => c.json(transcoder.list()));
  api.post("/transcodes", async (c) => {
    const body = await parseJson(c, z.object({ path: z.string().max(4096) }));
    try {
      return c.json(await transcoder.convert(body.path), 202);
    } catch (error) {
      if (error instanceof TranscoderUnavailableError) return c.json({ error: error.message }, 503);
      throw error;
    }
  });
  api.get("/transcodes/:id", (c) => c.json(transcoder.get(c.req.param("id")) ?? notFound()));

  // Busca no LRCLIB as letras que faltam numa pasta ("" = biblioteca toda). Grava .lrc na biblioteca: só admin.
  api.use("/lyrics/jobs/*", (c, next) => {
    if (c.get("user").role !== "admin") forbidden("Só administradores podem buscar letras.");
    return next();
  });
  api.get("/lyrics/jobs", (c) => c.json(lyrics.list()));
  api.post("/lyrics/jobs", async (c) => {
    const body = await parseJson(c, z.object({ path: z.string().max(4096).default("") }));
    try {
      return c.json(lyrics.fetchMissing(body.path), 202);
    } catch (error) {
      if (error instanceof LyricsUnavailableError) return c.json({ error: error.message }, 503);
      throw error;
    }
  });
  api.get("/lyrics/jobs/:id", (c) => c.json(lyrics.get(c.req.param("id")) ?? notFound()));

  api.put("/me/password", async (c) => {
    const user = c.get("user");
    const body = await parseJson(c, z.object({ currentPassword: z.string(), newPassword: z.string() }));
    if (!(await verifyPassword(db, user.username, body.currentPassword))) {
      return c.json({ error: "Senha atual incorreta." }, 400);
    }
    await setPassword(db, user.id, body.newPassword);
    // Trocar a senha derruba todas as sessões; devolve um token novo para este aparelho.
    return c.json({ token: createSession(db, user.id, "api") });
  });

  // Catálogo (compartilhado entre todas as contas)
  api.get("/tracks", (c) =>
    c.json(
      catalog.listTracks(db, pageParams(c), {
        albumId: optionalInt(c.req.query("albumId")),
        artistId: optionalInt(c.req.query("artistId")),
      }),
    ),
  );
  api.get("/tracks/random", (c) => c.json(catalog.randomTracks(db, pageParams(c, 50).limit)));
  api.get("/tracks/:id", (c) => c.json(catalog.getTrack(db, idParam(c)) ?? notFound()));

  api.get("/tracks/:id/stream", async (c) => {
    const track = catalog.getTrack(db, idParam(c)) ?? notFound();
    return fileResponse(toAbsolute(library.root, track.path), track.mime, c.req.header("range"));
  });

  // Letra do arquivo .lrc com o mesmo nome da música. 404 quando não há letra.
  api.get("/tracks/:id/lyrics", async (c) => {
    const track = catalog.getTrack(db, idParam(c)) ?? notFound();
    const lyrics = await readLyrics(toAbsolute(library.root, track.path));
    return c.json(lyrics ?? notFound("Esta música não tem letra."));
  });

  // Tradução da letra para pt-BR (Ollama), só quando o app pede; fica guardada para as próximas vezes.
  api.post("/tracks/:id/lyrics/translation", async (c) => {
    const track = catalog.getTrack(db, idParam(c)) ?? notFound();
    const lyrics = (await readLyrics(toAbsolute(library.root, track.path))) ?? notFound("Esta música não tem letra.");
    try {
      return c.json(await translator.translate(lyrics));
    } catch (error) {
      if (error instanceof TranslationUnavailableError || error instanceof TranslationError) {
        return c.json({ error: error.message }, 503);
      }
      throw error;
    }
  });

  api.get("/albums", (c) =>
    c.json(catalog.listAlbums(db, pageParams(c), { artistId: optionalInt(c.req.query("artistId")) })),
  );
  api.get("/albums/recent", (c) => c.json(catalog.recentAlbums(db, pageParams(c, 20).limit)));
  api.get("/albums/:id", (c) => {
    const album = catalog.getAlbum(db, idParam(c)) ?? notFound();
    return c.json({ ...album, tracks: catalog.listTracks(db, { limit: 1000, offset: 0 }, { albumId: album.id }) });
  });

  api.get("/artists", (c) => c.json(catalog.listArtists(db, pageParams(c))));
  api.get("/artists/:id", (c) => {
    const artist = catalog.getArtist(db, idParam(c)) ?? notFound();
    return c.json({
      ...artist,
      albums: catalog.listAlbums(db, { limit: 500, offset: 0 }, { artistId: artist.id }),
      tracks: catalog.listTracks(db, { limit: 500, offset: 0 }, { artistId: artist.id }),
    });
  });

  api.get("/search", (c) => {
    const q = c.req.query("q")?.trim() ?? "";
    if (!q) return c.json({ tracks: [], albums: [], artists: [] });
    return c.json(catalog.search(db, q, pageParams(c, 20).limit));
  });

  api.get("/folders", async (c) => {
    const path = c.req.query("path") ?? "";
    const entries = await listFolder(library, path);
    const tracks = catalog.getTracksByIds(
      db,
      entries.flatMap((e) => (e.trackId ? [e.trackId] : [])),
    );
    return c.json({
      path,
      folders: entries.filter((e) => e.type === "folder").map(({ name, path }) => ({ name, path })),
      tracks,
    });
  });

  api.get("/covers/:coverId", async (c) => {
    const id = c.req.param("coverId");
    if (!COVER_ID_RE.test(id)) notFound();
    const file = Bun.file(`${library.coversDir}/${id}`);
    if (!(await file.exists())) notFound();
    return new Response(file, { headers: { "Cache-Control": "private, max-age=31536000, immutable" } });
  });

  // Dados da conta
  api.get("/playlists", (c) => c.json(userdata.listPlaylists(db, c.get("user").id)));

  api.post("/playlists", async (c) => {
    const body = await parseJson(
      c,
      z.object({ name: z.string().trim().min(1).max(200), trackIds: z.array(z.number().int()).optional() }),
    );
    const id = userdata.createPlaylist(db, c.get("user").id, body.name, body.trackIds);
    return c.json(userdata.getPlaylist(db, c.get("user").id, id), 201);
  });

  api.get("/playlists/:id", (c) => c.json(userdata.getPlaylist(db, c.get("user").id, idParam(c)) ?? notFound()));

  api.patch("/playlists/:id", async (c) => {
    const body = await parseJson(
      c,
      z.object({
        name: z.string().trim().min(1).max(200).optional(),
        trackIds: z.array(z.number().int()).optional(),
      }),
    );
    const userId = c.get("user").id;
    const id = idParam(c);
    if (!userdata.updatePlaylist(db, userId, id, body)) notFound();
    return c.json(userdata.getPlaylist(db, userId, id));
  });

  api.post("/playlists/:id/tracks", async (c) => {
    const body = await parseJson(c, z.object({ trackIds: z.array(z.number().int()).min(1) }));
    const userId = c.get("user").id;
    const id = idParam(c);
    if (!userdata.appendToPlaylist(db, userId, id, body.trackIds)) notFound();
    return c.json(userdata.getPlaylist(db, userId, id));
  });

  api.delete("/playlists/:id", (c) => {
    if (!userdata.deletePlaylist(db, c.get("user").id, idParam(c))) notFound();
    return c.body(null, 204);
  });

  api.get("/favorites", (c) => c.json(userdata.listFavorites(db, c.get("user").id)));
  api.get("/favorites/ids", (c) => c.json(userdata.favoriteIds(db, c.get("user").id)));
  api.put("/favorites/:id", (c) => {
    if (!userdata.setFavorite(db, c.get("user").id, idParam(c), true)) notFound();
    return c.body(null, 204);
  });
  api.delete("/favorites/:id", (c) => {
    if (!userdata.setFavorite(db, c.get("user").id, idParam(c), false)) notFound();
    return c.body(null, 204);
  });

  const playBody = z.object({ trackId: z.number().int(), playedAt: z.number().int().optional() });
  api.post("/plays", async (c) => {
    const body = await parseJson(c, playBody);
    if (history.recordPlays(db, c.get("user").id, [body]) === 0 && !catalog.getTrack(db, body.trackId)) notFound();
    // Música tocada ganha a tradução da letra em segundo plano, para estar pronta na próxima vez.
    translator.queueTrack(body.trackId);
    return c.body(null, 204);
  });
  // Escutas guardadas no aparelho enquanto estava sem internet.
  api.post("/plays/batch", async (c) => {
    const body = await parseJson(c, z.object({ plays: z.array(playBody).max(1000) }));
    const saved = history.recordPlays(db, c.get("user").id, body.plays);
    for (const id of new Set(body.plays.map((p) => p.trackId))) translator.queueTrack(id);
    return c.json({ saved });
  });
  // "Continuar tocando": músicas da biblioteca parecidas com as últimas da fila.
  api.post("/radio", async (c) => {
    const body = await parseJson(
      c,
      z.object({
        seeds: z.array(z.number().int()).min(1).max(20),
        exclude: z.array(z.number().int()).max(5000).optional(),
        limit: z.number().int().min(1).max(50).optional(),
      }),
    );
    const ids = similarTracks(db, deps.features, c.get("user").id, {
      seeds: body.seeds,
      exclude: body.exclude,
      limit: body.limit ?? 15,
      hidden: catalog.isDiscoveryPath,
    });
    return c.json(catalog.getTracksByIds(db, ids));
  });

  // Mixes automáticos: humores (análise de áudio) e as mais ouvidas de ontem e da semana passada.
  const mixes = new Mixes(db, deps.features);
  const mixOptions = (c: Context<AppEnv>) => {
    const utcOffset = optionalInt(c.req.query("utcOffset")) ?? 0;
    if (Math.abs(utcOffset) > 14 * 60) badRequest("Fuso inválido.");
    return { utcOffset, hidden: catalog.isDiscoveryPath };
  };
  api.get("/smart/mixes", (c) => c.json(mixes.list(c.get("user").id, mixOptions(c))));
  api.get("/smart/mixes/:key", (c) =>
    c.json(mixes.get(c.get("user").id, c.req.param("key"), mixOptions(c)) ?? notFound()),
  );
  api.post("/smart/mixes/:key/save", (c) => {
    const userId = c.get("user").id;
    const opts = mixOptions(c);
    const mix = mixes.get(userId, c.req.param("key"), opts) ?? notFound();
    const name = mixes.playlistName(mix, opts);
    const id = userdata.createPlaylist(
      db,
      userId,
      name,
      mix.tracks.map((t) => t.id),
    );
    return c.json(userdata.getPlaylist(db, userId, id), 201);
  });

  // Descobrir (só admin, porque baixa para a biblioteca compartilhada).
  const discoverAdmin = (c: Context<AppEnv>) => {
    if (c.get("user").role !== "admin") forbidden("Só administradores usam o Descobrir.");
    return c.get("user").id;
  };
  const discoverErrors = async <T>(run: () => T | Promise<T>): Promise<T> => {
    try {
      return await run();
    } catch (error) {
      if (error instanceof HTTPException) throw error;
      return badRequest(error instanceof Error ? error.message : String(error));
    }
  };
  // Lançamentos dos artistas mais ouvidos: todos veem e dispensam; baixar é só para admin.
  const releaseId = (c: Context<AppEnv>) => optionalInt(c.req.param("id")) ?? notFound();
  api.get("/smart/releases", (c) => c.json(deps.releases.list(c.get("user").id)));
  api.post("/smart/releases/:id/download", async (c) => {
    if (c.get("user").role !== "admin") forbidden("Só administradores podem baixar músicas.");
    const id = releaseId(c);
    return c.json(await discoverErrors(() => deps.releases.download(c.get("user").id, id)), 202);
  });
  api.post("/smart/releases/:id/dismiss", async (c) => {
    const id = releaseId(c);
    await discoverErrors(() => deps.releases.dismiss(c.get("user").id, id));
    return c.body(null, 204);
  });
  api.get("/smart/discover", (c) => c.json(deps.discover.state(discoverAdmin(c))));
  api.post("/smart/discover/run", async (c) => {
    const userId = discoverAdmin(c);
    await discoverErrors(() => deps.discover.start(userId));
    return c.json(deps.discover.state(userId), 202);
  });
  api.post("/smart/discoveries/:id/keep", async (c) => {
    const userId = discoverAdmin(c);
    const id = optionalInt(c.req.param("id")) ?? notFound();
    await discoverErrors(() => deps.discover.keep(userId, id));
    return c.json(deps.discover.state(userId));
  });
  api.post("/smart/discoveries/:id/reject", async (c) => {
    const userId = discoverAdmin(c);
    const id = optionalInt(c.req.param("id")) ?? notFound();
    await discoverErrors(() => deps.discover.reject(userId, id));
    return c.json(deps.discover.state(userId));
  });

  // Músicas puladas no começo (o app manda em lotes, com a fila offline das escutas).
  api.post("/skips/batch", async (c) => {
    const body = await parseJson(
      c,
      z.object({
        skips: z
          .array(
            z.object({
              trackId: z.number().int(),
              skippedAt: z.number().int(),
              positionMs: z.number().int().min(0).optional(),
            }),
          )
          .max(1000),
      }),
    );
    return c.json({ saved: recordSkips(db, c.get("user").id, body.skips) });
  });
  api.get("/plays", (c) =>
    c.json(history.listPlays(db, c.get("user").id, optionalInt(c.req.query("before")), pageParams(c, 50).limit)),
  );
  api.delete("/plays/imported", (c) => c.json({ removed: history.deleteImported(db, c.get("user").id) }));
  api.delete("/plays/:id", (c) => {
    if (!history.deletePlay(db, c.get("user").id, idParam(c))) notFound();
    return c.body(null, 204);
  });
  // Importação do Last.fm da própria conta.
  const lastfmErrors = (c: Context<AppEnv>, error: unknown) => {
    if (error instanceof LastfmUnavailableError) return c.json({ error: error.message }, 503);
    if (error instanceof LastfmUserNotFoundError) return c.json({ error: error.message }, 404);
    if (error instanceof LastfmNoUserError) return c.json({ error: error.message }, 400);
    if (error instanceof LastfmFileError) return c.json({ error: error.message }, 400);
    if (error instanceof LastfmBusyError) return c.json({ error: error.message }, 409);
    if (error instanceof LastfmError) return c.json({ error: `O Last.fm não respondeu: ${error.message}` }, 502);
    throw error;
  };
  api.get("/me/lastfm", (c) => c.json(lastfm.account(c.get("user").id)));
  api.put("/me/lastfm", async (c) => {
    const body = await parseJson(c, z.object({ username: z.string().trim().min(1).max(64) }));
    try {
      return c.json(await lastfm.setUsername(c.get("user").id, body.username));
    } catch (error) {
      return lastfmErrors(c, error);
    }
  });
  api.delete("/me/lastfm", (c) => {
    lastfm.forget(c.get("user").id);
    return c.body(null, 204);
  });
  // Histórico exportado do Last.fm (JSON, o arquivo inteiro no corpo): não precisa de API key.
  api.post("/me/lastfm/file", async (c) => {
    try {
      lastfm.importFile(c.get("user").id, await c.req.text());
      return c.json(lastfm.account(c.get("user").id), 202);
    } catch (error) {
      return lastfmErrors(c, error);
    }
  });
  api.post("/me/lastfm/import", (c) => {
    try {
      lastfm.start(c.get("user").id);
      return c.json(lastfm.account(c.get("user").id), 202);
    } catch (error) {
      return lastfmErrors(c, error);
    }
  });

  // Estatísticas de escuta da conta. `from`/`to` em ms (padrão: tudo até agora); `utcOffset` em minutos.
  const rangeOf = (c: Context<AppEnv>): stats.Range => {
    const from = optionalInt(c.req.query("from")) ?? 0;
    const to = optionalInt(c.req.query("to")) ?? Date.now() + 60_000;
    const utcOffset = optionalInt(c.req.query("utcOffset")) ?? 0;
    if (to <= from) badRequest("O fim do período precisa ser depois do começo.");
    if (Math.abs(utcOffset) > 14 * 60) badRequest("Fuso inválido.");
    return { from, to, utcOffset };
  };
  api.get("/stats", (c) => c.json(stats.overview(db, c.get("user").id, rangeOf(c))));
  api.get("/stats/top/:kind", (c) => {
    const kind = c.req.param("kind");
    if (kind !== "artists" && kind !== "albums" && kind !== "tracks") notFound();
    return c.json(stats.top(db, c.get("user").id, kind, rangeOf(c), pageParams(c, 50)));
  });
  api.get("/stats/missing", (c) => c.json(stats.missing(db, c.get("user").id, rangeOf(c), pageParams(c, 50).limit)));
  api.get("/stats/years", (c) => c.json(stats.years(db, c.get("user").id, rangeOf(c).utcOffset)));
  api.get("/stats/year/:year", (c) => {
    const year = Number(c.req.param("year"));
    if (!Number.isInteger(year) || year < 1970 || year > 9999) notFound();
    return c.json(stats.yearRecap(db, c.get("user").id, year, rangeOf(c).utcOffset));
  });
  api.get("/plays/recent", (c) => c.json(userdata.recentlyPlayed(db, c.get("user").id, pageParams(c, 20).limit)));
  api.get("/plays/top", (c) => c.json(userdata.mostPlayed(db, c.get("user").id, pageParams(c, 20).limit)));

  return api;
}
