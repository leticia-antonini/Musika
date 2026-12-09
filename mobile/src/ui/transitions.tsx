import { defaultTabsSlotRender, type TabSlotProps } from "expo-router/ui";
import type { StackCardStyleInterpolator, StackNavigationOptions } from "expo-router/js-stack";
import { type ReactNode, useEffect } from "react";
import { Animated as RNAnimated, Easing as RNEasing } from "react-native";
import Animated, { useAnimatedStyle, useSharedValue, withTiming } from "react-native-reanimated";

import { M3, type Rect } from "@/ui/motion";

/*
 * Padrões de transição do Material 3 (m3.material.io/styles/motion/transitions/transition-patterns):
 * - "shared axis X" para ir e voltar dentro de uma aba;
 * - "container transform" para abrir álbum/artista/playlist a partir do card tocado;
 * - "fade through" entre as abas da barra de navegação.
 */

const SHARED_AXIS_OFFSET = 30;

/** Ir e voltar: a tela nova entra deslizando 30dp e aparecendo; a anterior sai pelo outro lado. */
export const sharedAxisX: StackCardStyleInterpolator = ({ current, next }) => {
  const enterX = current.progress.interpolate({
    inputRange: [0, 1],
    outputRange: [SHARED_AXIS_OFFSET, 0],
  });
  const enterOpacity = current.progress.interpolate({
    inputRange: [0, 0.35, 1],
    outputRange: [0, 0, 1],
  });
  if (!next)
    return {
      cardStyle: { opacity: enterOpacity, transform: [{ translateX: enterX }] },
    };
  const exitX = next.progress.interpolate({
    inputRange: [0, 1],
    outputRange: [0, -SHARED_AXIS_OFFSET],
  });
  const exitOpacity = next.progress.interpolate({
    inputRange: [0, 0.35, 1],
    outputRange: [1, 0, 0],
  });
  return {
    cardStyle: {
      opacity: RNAnimated.multiply(enterOpacity, exitOpacity),
      transform: [{ translateX: RNAnimated.add(enterX, exitX) }],
    },
  };
};

/**
 * Abrir a partir de um card: a tela cresce (como um app abrindo a partir do ícone) de `origin` até
 * ocupar tudo, e ao voltar encolhe de novo até o card.
 */
export function containerTransform(origin: Rect): StackCardStyleInterpolator {
  return ({ current, next, layouts: { screen } }) => {
    const scale = Math.min(1, origin.width / Math.max(1, screen.width));
    const dx = origin.x + origin.width / 2 - screen.width / 2;
    const dy = origin.y + origin.height / 2 - screen.height / 2;
    const p = current.progress;
    const enter = {
      overflow: "hidden" as const,
      opacity: p.interpolate({
        inputRange: [0, 0.25, 1],
        outputRange: [0, 1, 1],
      }),
      borderRadius: p.interpolate({
        inputRange: [0, 1],
        outputRange: [16 / scale, 0],
      }),
      transform: [
        {
          translateX: p.interpolate({
            inputRange: [0, 1],
            outputRange: [dx, 0],
          }),
        },
        {
          translateY: p.interpolate({
            inputRange: [0, 1],
            outputRange: [dy, 0],
          }),
        },
        {
          scale: p.interpolate({ inputRange: [0, 1], outputRange: [scale, 1] }),
        },
      ],
    };
    if (!next) return { cardStyle: enter };
    // Coberta por outra tela: some aos poucos (o shared axis da próxima cuida do resto).
    const exitOpacity = next.progress.interpolate({
      inputRange: [0, 0.35, 1],
      outputRange: [1, 0, 0],
    });
    return {
      cardStyle: {
        ...enter,
        opacity: RNAnimated.multiply(enter.opacity, exitOpacity),
      },
    };
  };
}

const spec = (duration: number, easing: (t: number) => number) =>
  ({ animation: "timing", config: { duration, easing } }) as const;

const emphasized = RNEasing.bezier(0.2, 0, 0, 1);

/** Tempos do M3: abrir com a curva "emphasized" (500ms no container, 300ms no eixo), voltar mais rápido. */
export const sharedAxisOptions: StackNavigationOptions = {
  cardStyleInterpolator: sharedAxisX,
  transitionSpec: {
    open: spec(M3.medium2, emphasized),
    close: spec(M3.medium2, emphasized),
  },
};

export function containerTransformOptions(origin: Rect): StackNavigationOptions {
  return {
    cardStyleInterpolator: containerTransform(origin),
    transitionSpec: {
      open: spec(M3.long2, RNEasing.bezier(0.05, 0.7, 0.1, 1)),
      close: spec(M3.medium4, emphasized),
    },
  };
}

// Origem da próxima tela aberta por `useNav` (o card tocado), ligada à rota quando ela aparece.
let pending: { rect: Rect; at: number } | null = null;
const origins = new Map<string, Rect | null>();

export function setNextOrigin(rect: Rect | null) {
  pending = rect ? { rect, at: Date.now() } : null;
}

/** Origem da rota `key`: a primeira vez que a rota aparece, pega a pendente (se for recente). */
export function originForRoute(key: string): Rect | null {
  if (!origins.has(key)) {
    origins.set(key, pending && Date.now() - pending.at < 2000 ? pending.rect : null);
    pending = null;
  }
  return origins.get(key) ?? null;
}

/** Entrada de uma aba (fade through): aparece crescendo de 92% a 100%. */
function FadeThrough({ focused, children }: { focused: boolean; children: ReactNode }) {
  const progress = useSharedValue(0);
  useEffect(() => {
    progress.set(focused ? withTiming(1, { duration: M3.medium2, easing: M3.emphasizedDecelerate }) : 0);
  }, [focused, progress]);
  const style = useAnimatedStyle(() => ({
    opacity: progress.value,
    transform: [{ scale: 0.92 + 0.08 * progress.value }],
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
