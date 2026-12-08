import { notFound } from "../http.ts";

/**
 * Resposta de arquivo com suporte a HTTP Range (206 Partial Content), usada pelo player
 * do app para seek e para retomar downloads.
 */
export async function fileResponse(path: string, mime: string, rangeHeader: string | undefined): Promise<Response> {
  const file = Bun.file(path);
  // Faixa no banco cujo arquivo sumiu do disco (antes da próxima varredura): 404, não um 200 vazio.
  if (!(await file.exists())) notFound("Arquivo da música não encontrado no disco.");
  const size = file.size;
  const base = {
    "Accept-Ranges": "bytes",
    "Content-Type": mime,
    "Cache-Control": "private, max-age=3600",
  };
  if (!rangeHeader) {
    return new Response(file, { headers: { ...base, "Content-Length": String(size) } });
  }
  const range = parseRange(rangeHeader, size);
  if (!range) {
    return new Response(null, { status: 416, headers: { ...base, "Content-Range": `bytes */${size}` } });
  }
  const [start, end] = range;
  return new Response(file.slice(start, end + 1), {
    status: 206,
    headers: {
      ...base,
      "Content-Length": String(end - start + 1),
      "Content-Range": `bytes ${start}-${end}/${size}`,
    },
  });
}

/** Aceita um único intervalo: "bytes=a-b", "bytes=a-" ou "bytes=-n". */
export function parseRange(header: string, size: number): [number, number] | null {
  const m = /^bytes=(\d*)-(\d*)$/.exec(header.trim());
  if (!m || (m[1] === "" && m[2] === "") || size === 0) return null;
  let start: number;
  let end: number;
  if (m[1] === "") {
    const suffix = Number(m[2]);
    if (suffix === 0) return null;
    start = Math.max(size - suffix, 0);
    end = size - 1;
  } else {
    start = Number(m[1]);
    end = m[2] === "" ? size - 1 : Math.min(Number(m[2]), size - 1);
  }
  if (start > end || start >= size) return null;
  return [start, end];
}
