import { useEffect } from "react";
import { Dimensions, Image, StyleSheet } from "react-native";
import Animated, { useAnimatedStyle, useSharedValue, withTiming } from "react-native-reanimated";
import { initialWindowMetrics } from "react-native-safe-area-context";
import { scheduleOnRN } from "react-native-worklets";

import { useCover } from "@/lib/covers";
import { createStore, useStore } from "@/lib/store";
import { M3, type Rect } from "@/ui/motion";

/*
 * Elemento compartilhado (o "container transform" do Material 3 aplicado só à capa): ao abrir um
 * álbum, uma cópia da capa voa do card até o cabeçalho da página nova, que só aparece por baixo
 * com fade; ao voltar, voa do cabeçalho até o card. Durante o voo, as capas de origem e destino
 * ficam escondidas (`hide`) para não aparecerem duas.
 */

export type Flight = {
  id: number;
  coverId: string | null | undefined;
  from: Rect;
  to: Rect;
  round: boolean;
  /** Chave das capas escondidas durante o voo (`card:<coverId>` ou `header:<coverId>`). */
  hide: string;
  /** Outra capa escondida (na volta, a do cabeçalho, de onde a cópia sai). */
  alsoHide?: string;
  /** Ida: espera o cabeçalho aparecer (os dados do álbum podem demorar) antes de sumir. */
  waitHeader: boolean;
  landed: boolean;
};

export const flightStore = createStore<Flight | null>(null);

let flightId = 0;
let holdTimer: ReturnType<typeof setTimeout> | null = null;

function startFlight(f: Omit<Flight, "id" | "landed">) {
  if (holdTimer) clearTimeout(holdTimer);
  flightStore.set({ ...f, id: ++flightId, landed: false });
  // Se o destino nunca aparecer (erro ao carregar), a cópia some.
  holdTimer = setTimeout(endFlight, 4000);
}

function endFlight() {
  if (holdTimer) clearTimeout(holdTimer);
  holdTimer = null;
  flightStore.set(null);
}

function onLanded(id: number) {
  const f = flightStore.get();
  if (!f || f.id !== id) return;
  if (f.waitHeader) flightStore.set({ ...f, landed: true });
  else endFlight();
}

/** A capa com esta chave está escondida porque uma cópia está voando para (ou de) ela. */
export function useHiddenByFlight(key: string): boolean {
  return useStore(flightStore, (f) => !!f && (f.hide === key || f.alsoHide === key));
}

export const cardKey = (coverId: string | null | undefined) => `card:${coverId ?? ""}`;
export const headerKey = (coverId: string | null | undefined) => `header:${coverId ?? ""}`;

/** Onde fica a capa do cabeçalho de álbum (`CollectionHeader`): abaixo da barra de 64dp. */
export function headerCoverRect(): Rect {
  const { width } = Dimensions.get("window");
  const top = initialWindowMetrics?.insets.top ?? 0;
  const size = Math.min(width * 0.62, 280);
  return { x: (width - size) / 2, y: top + 64 + 8, width: size, height: size };
}

// Card tocado, à espera da página nova pegar a origem (para o voo de volta).
let pendingOrigin: { coverId: string | null | undefined; rect: Rect; round: boolean; at: number } | null = null;

/** Ida: card em `from` → cabeçalho da página que vai abrir. */
export function flyToHeader(coverId: string | null | undefined, from: Rect, round: boolean) {
  pendingOrigin = { coverId, rect: from, round, at: Date.now() };
  startFlight({ coverId, from, to: headerCoverRect(), round, hide: headerKey(coverId), waitHeader: true });
}

/** A página nova pega a origem do voo de ida (se foi aberta por um card agora há pouco). */
export function takeOrigin(coverId: string | null | undefined): { rect: Rect; round: boolean } | null {
  const p = pendingOrigin;
  if (!p || p.coverId !== coverId || Date.now() - p.at > 8000) return null;
  pendingOrigin = null;
  return { rect: p.rect, round: p.round };
}

// Última posição conhecida da capa de cada cabeçalho aberto (para o voo de volta).
const headerRects = new Map<string, Rect>();

export function lastHeaderRect(coverId: string | null | undefined): Rect | null {
  return headerRects.get(coverId ?? "") ?? null;
}

/** O cabeçalho apareceu em `rect`: a cópia termina o voo ali e some quando chegar. */
export function headerReady(coverId: string | null | undefined, rect: Rect) {
  headerRects.set(coverId ?? "", rect);
  const f = flightStore.get();
  if (!f || f.hide !== headerKey(coverId)) return;
  const moved = Math.abs(f.to.x - rect.x) + Math.abs(f.to.y - rect.y) + Math.abs(f.to.width - rect.width) > 1;
  if (f.landed) endFlight();
  else if (moved || f.waitHeader) flightStore.set({ ...f, to: rect, waitHeader: false });
}

/** Volta: cabeçalho em `from` → card de onde a página saiu. */
export function flyBackToCard(coverId: string | null | undefined, from: Rect, to: Rect, round: boolean) {
  startFlight({ coverId, from, to, round, hide: cardKey(coverId), alsoHide: headerKey(coverId), waitHeader: false });
}

function lerp(a: number, b: number, t: number) {
  "worklet";
  return a + (b - a) * t;
}

function FlyingCover({ flight }: { flight: Flight }) {
  const uri = useCover(flight.coverId);
  const progress = useSharedValue(0);
  const { id, from, to, round } = flight;

  useEffect(() => {
    progress.set(
      withTiming(1, { duration: M3.long2, easing: M3.emphasizedDecelerate }, (done) => {
        if (done) scheduleOnRN(onLanded, id);
      }),
    );
  }, [id, progress]);

  // Desenhada no tamanho final; translate + scale levam da origem até ela.
  const style = useAnimatedStyle(() => {
    const t = progress.value;
    const s = lerp(from.width / to.width, 1, t);
    const dx = lerp(from.x + from.width / 2, to.x + to.width / 2, t) - (to.x + to.width / 2);
    const dy = lerp(from.y + from.height / 2, to.y + to.height / 2, t) - (to.y + to.height / 2);
    const radius = round ? to.width / 2 : lerp(20, 28, t) / s;
    return { borderRadius: radius, transform: [{ translateX: dx }, { translateY: dy }, { scale: s }] };
  });

  return (
    <Animated.View
      pointerEvents="none"
      style={[styles.cover, { left: to.x, top: to.y, width: to.width, height: to.height }, style]}
    >
      {uri ? <Image source={{ uri }} style={StyleSheet.absoluteFill} resizeMode="cover" /> : null}
    </Animated.View>
  );
}

/** Camada por cima das abas onde a capa voa. */
export function SharedCoverLayer() {
  const flight = useStore(flightStore);
  if (!flight) return null;
  return <FlyingCover key={flight.id} flight={flight} />;
}

const styles = StyleSheet.create({
  cover: { position: "absolute", overflow: "hidden", backgroundColor: "#8884" },
});
