import { Directory, File, Paths } from "expo-file-system";
import { useEffect, useState } from "react";

import { currentApi } from "@/state/session";

/**
 * Capas baixadas com o token para o cache do app. O `Image` do Expo UI e a notificação do player
 * não mandam cabeçalhos, então mostram o arquivo local. O `coverId` é o SHA-1 da imagem: o arquivo
 * de um id nunca muda, e o cache nunca fica velho.
 */
const dir = () => new Directory(Paths.cache, "covers");
const inFlight = new Map<string, Promise<string | null>>();
const known = new Map<string, string>();

function localFile(coverId: string): File {
  return new File(dir(), coverId.replace(/[^a-zA-Z0-9._-]/g, "_"));
}

/** `file://` da capa já baixada, sem esperar. */
export function cachedCoverUri(coverId: string | null | undefined): string | null {
  if (!coverId) return null;
  const hit = known.get(coverId);
  if (hit) return hit;
  try {
    const f = localFile(coverId);
    if (f.exists && f.size > 0) {
      known.set(coverId, f.uri);
      return f.uri;
    }
  } catch {
    // sem acesso ao cache
  }
  return null;
}

/** Baixa a capa (uma vez por id, mesmo com várias telas pedindo juntas). */
export function loadCover(coverId: string | null | undefined): Promise<string | null> {
  if (!coverId) return Promise.resolve(null);
  const cached = cachedCoverUri(coverId);
  if (cached) return Promise.resolve(cached);
  const pending = inFlight.get(coverId);
  if (pending) return pending;
  const api = currentApi();
  if (!api) return Promise.resolve(null);
  const job = (async () => {
    try {
      const d = dir();
      if (!d.exists) d.create({ intermediates: true, idempotent: true });
      const target = localFile(coverId);
      const file = await File.downloadFileAsync(api.coverUrl(coverId), target, {
        headers: api.authHeaders,
        idempotent: true,
      });
      known.set(coverId, file.uri);
      return file.uri;
    } catch {
      return null;
    } finally {
      inFlight.delete(coverId);
    }
  })();
  inFlight.set(coverId, job);
  return job;
}

/** `file://` da capa, ou `null` enquanto baixa (ou se não tiver capa). */
export function useCover(coverId: string | null | undefined): string | null {
  const [loaded, setLoaded] = useState<{ id: string; uri: string | null } | null>(null);
  const cached = cachedCoverUri(coverId);
  useEffect(() => {
    if (!coverId || cachedCoverUri(coverId)) return;
    let alive = true;
    loadCover(coverId).then((uri) => alive && setLoaded({ id: coverId, uri }));
    return () => {
      alive = false;
    };
  }, [coverId]);
  return cached ?? (loaded && loaded.id === coverId ? loaded.uri : null);
}
