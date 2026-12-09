import { createStore } from "@/lib/store";

/** Faixas esperando o diálogo "Adicionar à playlist" (nulo = fechado). */
export const addToPlaylistStore = createStore<number[] | null>(null);

export function askAddToPlaylist(trackIds: number[]) {
  if (trackIds.length) addToPlaylistStore.set(trackIds);
}
