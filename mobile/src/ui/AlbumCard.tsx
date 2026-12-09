import { Box, Column, Text, useMaterialColors } from "@expo/ui/jetpack-compose";
import { clickable, onGloballyPositioned, padding, width } from "@expo/ui/jetpack-compose/modifiers";
import { memo, useState } from "react";

import { ARTIST_SHAPE, Cover } from "@/ui/components";
import type { Rect } from "@/ui/motion";
import { cardKey, flyToHeader, useHiddenByFlight } from "@/ui/sharedCover";

type Props = {
  title: string;
  subtitle?: string;
  coverId?: string | null;
  size: number;
  onPress: () => void;
  /** Capa redonda (artistas). */
  round?: boolean;
};

// Clique à espera da posição da capa (o Compose não diz onde o card está; medimos só no clique).
let pendingClick: { key: string; go: (rect: Rect | null) => void } | null = null;

/**
 * Capa grande com título e subtítulo, para grades e carrosséis de álbuns e artistas. Ao tocar, a
 * capa voa até o cabeçalho da página que abre (`sharedCover`).
 */
export const AlbumCard = memo(function AlbumCard({ title, subtitle, coverId, size, onPress, round }: Props) {
  const colors = useMaterialColors();
  const key = `${coverId ?? ""}|${title}`;
  // Cards são reciclados: a medição pendente vale só para o card em que foi pedida.
  const [measuringFor, setMeasuringFor] = useState<string | null>(null);
  const measuring = measuringFor === key;
  const hidden = useHiddenByFlight(cardKey(coverId));

  const click = () => {
    let done = false;
    const go = (rect: Rect | null) => {
      if (done) return;
      done = true;
      pendingClick = null;
      setMeasuringFor(null);
      // A cópia que voa é um quadrado arredondado: artistas (forma "cookie") só abrem com fade.
      if (rect && !round) flyToHeader(coverId, rect, false);
      onPress();
    };
    pendingClick = { key, go };
    setMeasuringFor(key);
    setTimeout(() => go(null), 150);
  };

  return (
    <Column modifiers={[width(size), clickable(click)]}>
      <Box
        modifiers={
          measuring
            ? [
                onGloballyPositioned((rect) => {
                  if (pendingClick?.key === key) pendingClick.go(rect);
                }),
              ]
            : []
        }
      >
        <Cover
          coverId={coverId}
          size={size}
          radius={20}
          shape={round ? ARTIST_SHAPE : undefined}
          placeholderIcon={round ? "person" : "album"}
          hidden={hidden}
        />
      </Box>
      <Text style={{ typography: "titleSmall" }} maxLines={1} overflow="ellipsis" modifiers={[padding(4, 8, 4, 0)]}>
        {title}
      </Text>
      {subtitle ? (
        <Text
          style={{ typography: "bodySmall" }}
          color={colors.onSurfaceVariant}
          maxLines={1}
          overflow="ellipsis"
          modifiers={[padding(4, 0, 4, 0)]}
        >
          {subtitle}
        </Text>
      ) : null}
    </Column>
  );
});
