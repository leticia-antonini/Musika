import { defaultTabsSlotRender, type TabSlotProps } from "expo-router/ui";
import type { StackCardStyleInterpolator, StackNavigationOptions } from "expo-router/js-stack";
import { type ReactNode, useEffect } from "react";
import { Animated as RNAnimated, Easing as RNEasing } from "react-native";
import Animated, { useAnimatedStyle, useSharedValue, withTiming } from "react-native-reanimated";

import { M3 } from "@/ui/motion";

/*
 * Padrões de transição do Material 3 (m3.material.io/styles/motion/transitions/transition-patterns):
 * - "shared axis X" para ir e voltar dentro de uma aba;
 * - "container transform" só na capa (`sharedCover`) ao abrir um álbum pelo card, com a página em fade;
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
 * Página aberta por um card: só a capa se move (ela voa à parte, em `sharedCover`), e a página
 * aparece e some com fade, sem se deslocar.
 */
export const fadeOnly: StackCardStyleInterpolator = ({ current, next }) => {
  const enter = current.progress.interpolate({ inputRange: [0, 0.3, 1], outputRange: [0, 0, 1] });
  if (!next) return { cardStyle: { opacity: enter } };
  const exit = next.progress.interpolate({ inputRange: [0, 0.35, 1], outputRange: [1, 0, 0] });
  return { cardStyle: { opacity: RNAnimated.multiply(enter, exit) } };
};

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

export const fadeOptions: StackNavigationOptions = {
  cardStyleInterpolator: fadeOnly,
  transitionSpec: { open: spec(M3.medium4, emphasized), close: spec(M3.medium2, emphasized) },
};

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
