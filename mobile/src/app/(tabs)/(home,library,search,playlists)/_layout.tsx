import { Stack } from "expo-router";

import { useAppColors } from "@/ui/theme";

/** Cada aba começa numa tela diferente; álbum, artista etc. existem em todas. */
export const unstable_settings = {
  anchor: "index",
  library: { anchor: "library" },
  search: { anchor: "search" },
  playlists: { anchor: "playlists" },
};

export default function TabStack() {
  const colors = useAppColors();
  return (
    <Stack
      screenOptions={{
        headerShown: false,
        animation: "slide_from_right",
        contentStyle: { backgroundColor: colors.surface },
      }}
    />
  );
}
