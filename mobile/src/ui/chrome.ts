import { createStore, useStore } from "@/lib/store";

/**
 * Altura (dp) do que flutua no rodapé (mini player + barra de navegação). As listas somam isso ao
 * padding de baixo para o último item não ficar escondido.
 */
export const chromeStore = createStore(0);

export function useChromeHeight(): number {
  return useStore(chromeStore);
}

/** "Tocando agora" aberto ou fechado. */
export const nowPlayingStore = createStore(false);

export function openNowPlaying() {
  nowPlayingStore.set(true);
}

export function closeNowPlaying() {
  nowPlayingStore.set(false);
}

/** Mensagem curta no rodapé (o "snackbar"). */
export const snackbarStore = createStore<{ id: number; text: string } | null>(null);

let snackId = 0;
export function showMessage(text: string) {
  snackbarStore.set({ id: ++snackId, text });
}
