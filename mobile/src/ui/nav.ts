import { router, useSegments } from "expo-router";
import { useMemo } from "react";

import { touchOrigin } from "@/ui/motion";
import { setNextOrigin } from "@/ui/transitions";

/** Abas da barra de navegação. Cada uma tem a própria pilha (grupos do Expo Router). */
export const TABS = ["(home)", "(library)", "(search)", "(playlists)"] as const;
export type TabGroup = (typeof TABS)[number];

/** Tamanho aproximado dos cards de álbum/artista/playlist, de onde a tela nova sai. */
const CARD_SIZE = 140;

function currentTab(segments: string[]): TabGroup {
  const group = segments.find((s): s is TabGroup => (TABS as readonly string[]).includes(s));
  return group ?? "(home)";
}

/**
 * Navegação dentro da aba atual: álbum, artista etc. abrem na pilha da aba em que o usuário está,
 * e a barra e o mini player continuam visíveis.
 */
export function useNav() {
  const segments = useSegments() as string[];
  const tab = currentTab(segments);
  return useMemo(() => {
    const base = `/(tabs)/${tab}`;
    const push = (path: string) => router.push(`${base}/${path}` as never);
    // Álbum, artista e playlist abrem crescendo a partir do card tocado (container transform).
    const pushFromCard = (path: string) => {
      setNextOrigin(touchOrigin(CARD_SIZE));
      push(path);
    };
    return {
      tab,
      album: (id: number) => pushFromCard(`album/${id}`),
      artist: (id: number) => pushFromCard(`artist/${id}`),
      playlist: (id: number) => pushFromCard(`playlist/${id}`),
      folder: (path: string) => push(`folder?path=${encodeURIComponent(path)}`),
      favorites: () => push("favorites"),
      settings: () => push("settings"),
      back: () => (router.canGoBack() ? router.back() : undefined),
    };
  }, [tab]);
}
