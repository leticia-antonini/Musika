import { Surface } from "@expo/ui/jetpack-compose";
import { fillMaxSize } from "@expo/ui/jetpack-compose/modifiers";
import type { ReactNode } from "react";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { useChromeHeight } from "@/ui/chrome";
import { ThemedHost } from "@/ui/theme";

/** Tela inteira em Compose: `Host` com o tema + `Surface` que pinta o fundo e a cor do texto. */
export function Screen({ children }: { children: ReactNode }) {
  return (
    <ThemedHost style={{ flex: 1 }}>
      <Surface modifiers={[fillMaxSize()]}>{children}</Surface>
    </ThemedHost>
  );
}

/** Padding das listas: barra de status em cima, mini player + barra de navegação embaixo. */
export function useListPadding(extraTop = 0) {
  const insets = useSafeAreaInsets();
  const chrome = useChromeHeight();
  return { top: insets.top + extraTop, bottom: chrome + 16, start: 0, end: 0 };
}
