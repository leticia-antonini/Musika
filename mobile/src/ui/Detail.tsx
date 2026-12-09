import {
  Box,
  Button,
  Column,
  FilledTonalButton,
  Icon,
  LazyColumn,
  Row,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import {
  clickable,
  fillMaxSize,
  fillMaxWidth,
  onGloballyPositioned,
  padding,
  weight,
} from "@expo/ui/jetpack-compose/modifiers";
import { useNavigation } from "expo-router";
import { type ReactNode, useEffect, useState } from "react";
import { useWindowDimensions } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import type { Track } from "@/api/types";
import { play } from "@/player/player";
import { useChromeHeight } from "@/ui/chrome";
import { ARTIST_SHAPE, BackBar, Cover } from "@/ui/components";
import { Icons } from "@/ui/icons";
import { useNav } from "@/ui/nav";
import { flyBackToCard, headerKey, headerReady, lastHeaderRect, takeOrigin, useHiddenByFlight } from "@/ui/sharedCover";
import { Screen } from "@/ui/Screen";

/** Tela interna: barra com voltar fixa em cima e uma lista que rola por baixo do rodapé. */
export function DetailScreen({
  title,
  actions,
  overlay,
  children,
}: {
  title: string;
  actions?: ReactNode;
  /** Diálogos: ficam fora da lista, que só compõe os itens visíveis. */
  overlay?: ReactNode;
  children: ReactNode;
}) {
  const insets = useSafeAreaInsets();
  const chrome = useChromeHeight();
  const nav = useNav();
  return (
    <Screen>
      <Column modifiers={[fillMaxSize(), padding(0, insets.top, 0, 0)]}>
        <BackBar title={title} onBack={nav.back} actions={actions} />
        <LazyColumn modifiers={[fillMaxWidth(), weight(1)]} contentPadding={{ bottom: chrome + 16 }}>
          {children}
        </LazyColumn>
      </Column>
      {overlay}
    </Screen>
  );
}

/** Cabeçalho de álbum/artista/playlist: capa grande, título, detalhes, Tocar e Aleatório. */
export function CollectionHeader({
  coverId,
  title,
  subtitle,
  onSubtitle,
  details,
  tracks,
  round,
}: {
  coverId?: string | null;
  title: string;
  subtitle?: string;
  onSubtitle?: () => void;
  details?: string;
  tracks: Track[];
  round?: boolean;
}) {
  const colors = useMaterialColors();
  const { width, height } = useWindowDimensions();
  const coverSize = Math.min(width * 0.62, 280);
  const hidden = useHiddenByFlight(headerKey(coverId));
  // Aberta por um card: guarda de onde veio, para a capa voltar voando até ele.
  const [origin] = useState(() => takeOrigin(coverId));
  const navigation = useNavigation();

  useEffect(() => {
    if (!origin) return;
    return navigation.addListener(
      "transitionStart" as never,
      ((e: { data?: { closing?: boolean } }) => {
        const r = lastHeaderRect(coverId);
        // Só voa se a capa ainda está na tela (a lista pode ter rolado).
        if (e.data?.closing && r && r.y + r.height > 0 && r.y < height) {
          flyBackToCard(coverId, r, origin.rect, origin.round);
        }
      }) as never,
    );
  }, [navigation, origin, coverId, height]);

  return (
    <Column horizontalAlignment="center" modifiers={[fillMaxWidth(), padding(24, 8, 24, 8)]}>
      <Box modifiers={[onGloballyPositioned((r) => headerReady(coverId, r))]}>
        <Cover
          coverId={coverId}
          size={coverSize}
          radius={28}
          shape={round ? ARTIST_SHAPE : undefined}
          placeholderIcon={round ? "person" : "album"}
          hidden={hidden}
        />
      </Box>
      <Text
        style={{ typography: "headlineMedium", fontWeight: "700", textAlign: "center" }}
        maxLines={2}
        overflow="ellipsis"
        modifiers={[padding(0, 16, 0, 0)]}
      >
        {title}
      </Text>
      {subtitle ? (
        <Text
          style={{ typography: "titleMedium", textAlign: "center" }}
          color={onSubtitle ? colors.primary : colors.onSurfaceVariant}
          maxLines={1}
          overflow="ellipsis"
          modifiers={onSubtitle ? [clickable(onSubtitle)] : []}
        >
          {subtitle}
        </Text>
      ) : null}
      {details ? (
        <Text style={{ typography: "bodyMedium", textAlign: "center" }} color={colors.onSurfaceVariant}>
          {details}
        </Text>
      ) : null}
      <Row horizontalArrangement={{ spacedBy: 12 }} modifiers={[fillMaxWidth(), padding(0, 16, 0, 8)]}>
        <Button onClick={() => play(tracks)} enabled={tracks.length > 0} modifiers={[weight(1)]}>
          <Icon source={Icons.playArrowFill} size={20} />
          <Text modifiers={[padding(8, 0, 0, 0)]}>Tocar</Text>
        </Button>
        <FilledTonalButton onClick={() => play(tracks, 0, true)} enabled={tracks.length > 0} modifiers={[weight(1)]}>
          <Icon source={Icons.shuffle} size={20} />
          <Text modifiers={[padding(8, 0, 0, 0)]}>Aleatório</Text>
        </FilledTonalButton>
      </Row>
    </Column>
  );
}
