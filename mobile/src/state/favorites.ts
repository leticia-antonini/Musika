import { createStore, useStore } from "@/lib/store";
import { currentApi, sessionStore } from "@/state/session";

/** Ids das faixas favoritas da conta, para os corações de todas as listas. */
export const favoritesStore = createStore<ReadonlySet<number>>(new Set());

export async function refreshFavorites(): Promise<void> {
  const api = currentApi();
  if (!api) return;
  try {
    favoritesStore.set(new Set(await api.favoriteIds()));
  } catch {
    // sem rede: mantém o que já tinha
  }
}

/** Marca/desmarca na hora e desfaz se o servidor recusar. */
export async function toggleFavorite(trackId: number): Promise<boolean> {
  const api = currentApi();
  if (!api) return false;
  const was = favoritesStore.get().has(trackId);
  const apply = (on: boolean) =>
    favoritesStore.set((s) => {
      const next = new Set(s);
      if (on) next.add(trackId);
      else next.delete(trackId);
      return next;
    });
  apply(!was);
  try {
    await (was ? api.removeFavorite(trackId) : api.addFavorite(trackId));
    return true;
  } catch {
    apply(was);
    return false;
  }
}

export function useIsFavorite(trackId: number | undefined): boolean {
  return useStore(favoritesStore, (s) => trackId !== undefined && s.has(trackId));
}

// Trocou de conta: zera e recarrega.
sessionStore.subscribe(() => {
  if (sessionStore.get().status !== "signedIn") favoritesStore.set(new Set());
});
