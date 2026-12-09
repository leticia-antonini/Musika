import { createStore, useStore } from "@/lib/store";
import { miniCoverStore, type Rect } from "@/ui/motion";

/**
 * Altura (dp) do que flutua no rodapé (mini player + barra de navegação). As listas somam isso ao
 * padding de baixo para o último item não ficar escondido.
 */
export const chromeStore = createStore(0);

export function useChromeHeight(): number {
  return useStore(chromeStore);
}

/**
 * "Tocando agora": `open` monta a tela; `closing` pede a animação de fechar (a tela se desmonta
 * sozinha no fim). `origin` é de onde a capa sai ao abrir e para onde volta ao fechar.
 */
export type NowPlayingState = {
  phase: "closed" | "open" | "closing";
  origin: Rect | null;
};

export const nowPlayingStore = createStore<NowPlayingState>({
  phase: "closed",
  origin: null,
});

/** Abre "Tocando agora" crescendo a partir de `origin` (padrão: a capa do mini player). */
export function openNowPlaying(origin?: Rect | null) {
  if (nowPlayingStore.get().phase === "open") return;
  nowPlayingStore.set({
    phase: "open",
    origin: origin ?? miniCoverStore.get(),
  });
}

/** Fecha "Tocando agora" encolhendo de volta para o mini player. */
export function closeNowPlaying() {
  const s = nowPlayingStore.get();
  if (s.phase !== "open") return;
  nowPlayingStore.set({
    phase: "closing",
    origin: miniCoverStore.get() ?? s.origin,
  });
}

/** Chamado pela própria tela quando a animação de fechar termina. */
export function finishCloseNowPlaying() {
  nowPlayingStore.set({ phase: "closed", origin: null });
}

/** Mensagem curta no rodapé (o "snackbar"). */
export const snackbarStore = createStore<{ id: number; text: string } | null>(null);

let snackId = 0;
export function showMessage(text: string) {
  snackbarStore.set({ id: ++snackId, text });
}
