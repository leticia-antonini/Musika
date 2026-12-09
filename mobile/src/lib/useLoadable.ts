import { type DependencyList, useCallback, useEffect, useMemo, useState } from "react";

import { errorText } from "@/api/client";

export type Loadable<T> =
  | { status: "loading" }
  | { status: "ready"; value: T }
  | { status: "error"; message: string };

type Result<T> = { gen: object; attempt: number; state: Loadable<T> };

const LOADING = { status: "loading" } as const;

/**
 * Carrega dados para uma tela e recarrega quando `deps` mudam. `reload()` tenta de novo
 * (`reload(true)` mantém o conteúdo na tela enquanto busca); `setValue` troca o valor depois de
 * uma edição sem buscar de novo. Respostas de uma carga antiga são descartadas.
 */
export function useLoadable<T>(load: () => Promise<T>, deps: DependencyList) {
  // Identidade que muda junto com `deps`.
  // eslint-disable-next-line react-hooks/exhaustive-deps, react-hooks/use-memo
  const gen = useMemo(() => ({}), deps);
  const [attempt, setAttempt] = useState({ n: 0, quiet: false });
  const [result, setResult] = useState<Result<T> | null>(null);

  useEffect(() => {
    let alive = true;
    const done = (state: Loadable<T>) => alive && setResult({ gen, attempt: attempt.n, state });
    load().then(
      (value) => done({ status: "ready", value }),
      (e: unknown) => done({ status: "error", message: errorText(e) }),
    );
    return () => {
      alive = false;
    };
    // `load` muda a cada render; quem decide recarregar é `gen` (deps) e `attempt`.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [gen, attempt]);

  let state: Loadable<T> = LOADING;
  if (result && result.gen === gen) {
    if (result.attempt === attempt.n || (attempt.quiet && result.state.status === "ready")) state = result.state;
  }

  const reload = useCallback((quiet = false) => setAttempt((a) => ({ n: a.n + 1, quiet })), []);
  const setValue = useCallback(
    (value: T) => setResult({ gen, attempt: attempt.n, state: { status: "ready", value } }),
    [gen, attempt.n],
  );
  return { state, reload, setValue };
}
