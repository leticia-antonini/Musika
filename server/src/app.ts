import { Hono } from "hono";
import { HTTPException } from "hono/http-exception";
import { adminRoutes } from "./admin/routes.tsx";
import { apiRoutes } from "./api/routes.ts";
import { UserError } from "./auth/users.ts";
import type { AppEnv, Deps } from "./http.ts";

import { PathError } from "./library/paths.ts";

export function createApp(deps: Deps) {
  const app = new Hono<AppEnv>();

  app.onError((err, c) => {
    if (err instanceof HTTPException) {
      // bearerAuth e afins já montam a própria resposta (com WWW-Authenticate).
      if (err.status === 401) return err.getResponse();
      return c.json({ error: err.message }, err.status);
    }
    if (err instanceof UserError || err instanceof PathError) return c.json({ error: err.message }, 400);
    if ((err as NodeJS.ErrnoException).code === "ENOENT") return c.json({ error: "Não encontrado." }, 404);
    console.error(err);
    return c.json({ error: "Erro interno." }, 500);
  });

  app.notFound((c) => c.json({ error: "Não encontrado." }, 404));

  app.get("/", (c) => c.redirect("/admin"));
  app.get("/health", (c) => c.json({ ok: true }));
  app.route("/api/v1", apiRoutes(deps));
  app.route("/admin", adminRoutes(deps));

  return app;
}
