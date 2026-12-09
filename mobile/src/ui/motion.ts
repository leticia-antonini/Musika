import { Easing } from "react-native-reanimated";

import { createStore } from "@/lib/store";

/**
 * Tokens de movimento do Material 3 (m3.material.io/styles/motion): curvas "emphasized" para
 * transições que mudam o contexto e "standard" para o resto.
 */
export const M3 = {
  emphasizedDecelerate: Easing.bezier(0.05, 0.7, 0.1, 1),
  emphasizedAccelerate: Easing.bezier(0.3, 0, 0.8, 0.15),
  standard: Easing.bezier(0.2, 0, 0, 1),
  /** "Emphasized" do M3 é uma curva composta; esta cúbica é a aproximação usada pelo Android. */
  emphasized: Easing.bezier(0.2, 0, 0, 1),
  long2: 500,
  medium4: 400,
  medium2: 300,
  short4: 200,
  short3: 150,
  short2: 100,
} as const;

/** Retângulo na tela, em dp (as mesmas coordenadas do React Native e do `onGloballyPositioned`). */
export type Rect = { x: number; y: number; width: number; height: number };

/**
 * Último toque na tela. Os cliques acontecem dentro do Compose, que não diz onde foi o toque; a raiz
 * do app (React Native) vê o toque antes e guarda aqui, para as transições saírem de onde o dedo
 * tocou.
 */
export const lastTouch = { x: 0, y: 0, at: 0 };

export function recordTouch(x: number, y: number) {
  lastTouch.x = x;
  lastTouch.y = y;
  lastTouch.at = Date.now();
}

/** Quadrado de `size` centrado no último toque, se ele foi há pouco (senão, `null`). */
export function touchOrigin(size: number, maxAgeMs = 1500): Rect | null {
  if (Date.now() - lastTouch.at > maxAgeMs) return null;
  return {
    x: lastTouch.x - size / 2,
    y: lastTouch.y - size / 2,
    width: size,
    height: size,
  };
}

/** Onde está a capa do mini player (para "Tocando agora" abrir e fechar nela). */
export const miniCoverStore = createStore<Rect | null>(null);
