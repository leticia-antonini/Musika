import { router, useSegments } from "expo-router";
import { useMemo } from "react";

import { flightStore } from "@/ui/sharedCover";
import { markNextShared } from "@/ui/transitions";

/** Abas da barra de navegação. Cada uma tem a própria pilha (grupos do Expo Router). */
export const TABS = ["(home)", "(library)", "(search)", "(playlists)"] as const;
export type TabGroup = (typeof TABS)[number];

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
    // Aberta por um card, a capa já está voando (`AlbumCard`): a página só aparece com fade.
    const pushFromCard = (path: string) => {
      markNextShared(flightStore.get()?.hide.startsWith("header:") ?? false);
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
