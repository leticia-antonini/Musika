import { Stack } from "expo-router";

import { useAppColors } from "@/ui/theme";
import { isSharedRoute } from "@/ui/transitions";

/** Cada aba começa numa tela diferente; álbum, artista etc. existem em todas. */
export const unstable_settings = {
  anchor: "index",
  library: { anchor: "library" },
  search: { anchor: "search" },
  playlists: { anchor: "playlists" },
};

/**
 * Pilha nativa (react-native-screens): as trocas de tela usam a animação do próprio Android (a
 * mesma dos apps do sistema, eixo X com fade, rodando fora do JS) e o voltar preditivo. Quando a
 * tela foi aberta por um card de álbum, a capa voa à parte (`sharedCover`) e a página só faz fade.
 */
export default function TabStack() {
  const colors = useAppColors();
  return (
    <Stack
      screenOptions={({ route }) => ({
        headerShown: false,
        contentStyle: { backgroundColor: colors.surface },
        animation: isSharedRoute(route.key ?? route.name) ? "fade" : "default",
      })}
    />
  );
}
