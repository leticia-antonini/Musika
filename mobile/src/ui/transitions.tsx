import { defaultTabsSlotRender, type TabSlotProps } from "expo-router/ui";
import { type ReactNode, useEffect } from "react";
import Animated, { useAnimatedStyle, useSharedValue, withSpring } from "react-native-reanimated";

import { Springs } from "@/ui/motion";

/*
 * Padrões de transição do Material 3 (m3.material.io/styles/motion/transitions/transition-patterns):
 * - ir e voltar dentro de uma aba: a animação nativa do Android (pilha nativa, eixo X com fade);
 * - "container transform" só na capa (`sharedCover`) ao abrir um álbum pelo card, com a página em fade;
 * - "fade through" entre as abas da barra de navegação.
 */

// A próxima tela aberta por `useNav` teve a capa voando (abre com fade); ligada à rota quando ela aparece.
let pending: number | null = null;
const sharedRoutes = new Map<string, boolean>();

export function markNextShared(shared: boolean) {
  pending = shared ? Date.now() : null;
}

/** A rota `key` abriu com a capa voando? Decide na primeira vez que a rota aparece. */
export function isSharedRoute(key: string): boolean {
  if (!sharedRoutes.has(key)) {
    sharedRoutes.set(key, pending !== null && Date.now() - pending < 2000);
    pending = null;
  }
  return sharedRoutes.get(key) ?? false;
}

/**
 * Entrada de uma aba (fade through): só opacidade, que o Android compõe sem redesenhar a tela.
 * Escalar a tela inteira obrigaria o Compose a redesenhar a cada quadro.
 */
function FadeThrough({ focused, children }: { focused: boolean; children: ReactNode }) {
  const progress = useSharedValue(0);
  useEffect(() => {
    progress.set(focused ? withSpring(1, Springs.effectsSlow) : 0);
  }, [focused, progress]);
  const style = useAnimatedStyle(() => ({
    opacity: progress.value,
  }));
  return <Animated.View style={[{ flex: 1 }, style]}>{children}</Animated.View>;
}

export const fadeThroughTabs: NonNullable<TabSlotProps["renderFn"]> = (descriptor, options) =>
  defaultTabsSlotRender(
    {
      ...descriptor,
      render: () => <FadeThrough focused={options.isFocused}>{descriptor.render()}</FadeThrough>,
    },
    options,
  );
