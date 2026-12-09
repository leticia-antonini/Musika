import { Stack } from "expo-router/js-stack";

import { useAppColors } from "@/ui/theme";
import { fadeOptions, isSharedRoute, sharedAxisOptions } from "@/ui/transitions";

/** Cada aba começa numa tela diferente; álbum, artista etc. existem em todas. */
export const unstable_settings = {
  anchor: "index",
  library: { anchor: "library" },
  search: { anchor: "search" },
  playlists: { anchor: "playlists" },
};

/**
 * Pilha em JS (não a nativa) para usar as transições do Material 3: fade quando a tela foi aberta
 * por um card (a capa voa à parte) e "shared axis X" no resto.
 */
export default function TabStack() {
  const colors = useAppColors();
  return (
    <Stack
      screenOptions={({ route }) => {
        const shared = isSharedRoute(route.key ?? route.name);
        return {
          headerShown: false,
          cardStyle: { backgroundColor: colors.surface },
          cardOverlayEnabled: false,
          ...(shared ? fadeOptions : sharedAxisOptions),
        };
      }}
    />
  );
}
