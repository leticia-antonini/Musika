import { Stack } from "expo-router/js-stack";

import { useAppColors } from "@/ui/theme";
import { containerTransformOptions, originForRoute, sharedAxisOptions } from "@/ui/transitions";

/** Cada aba começa numa tela diferente; álbum, artista etc. existem em todas. */
export const unstable_settings = {
  anchor: "index",
  library: { anchor: "library" },
  search: { anchor: "search" },
  playlists: { anchor: "playlists" },
};

/**
 * Pilha em JS (não a nativa) para usar as transições do Material 3: "container transform" quando a
 * tela foi aberta a partir de um card (álbum, artista, playlist) e "shared axis X" no resto.
 */
export default function TabStack() {
  const colors = useAppColors();
  return (
    <Stack
      screenOptions={({ route }) => {
        const origin = originForRoute(route.key ?? route.name);
        return {
          headerShown: false,
          cardStyle: { backgroundColor: colors.surface },
          cardOverlayEnabled: false,
          ...(origin ? containerTransformOptions(origin) : sharedAxisOptions),
        };
      }}
    />
  );
}
