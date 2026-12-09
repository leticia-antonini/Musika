import { createStore } from "@/lib/store";

/**
 * Molas do esquema de movimento expressivo do Material 3 (m3.material.io/styles/motion/overview,
 * os mesmos valores do `MotionScheme.expressive()` do Compose, que o Expo UI já usa nos
 * componentes). "Spatial" move, escala e gira (pode passar um pouco do ponto e voltar);
 * "effects" muda cor e opacidade (sem passar do ponto). Fast para coisas pequenas, slow para a
 * tela inteira.
 */
export type Spring = { mass: number; stiffness: number; damping: number };

/** Converte (razão de amortecimento, rigidez) do M3 para a física das libs (massa 1). */
function spring(dampingRatio: number, stiffness: number): Spring {
  return { mass: 1, stiffness, damping: 2 * dampingRatio * Math.sqrt(stiffness) };
}

export const Springs = {
  spatialFast: spring(0.6, 800),
  spatialDefault: spring(0.8, 380),
  spatialSlow: spring(0.8, 200),
  effectsFast: spring(1, 3800),
  effectsDefault: spring(1, 1600),
  effectsSlow: spring(1, 800),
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
