import {
  AnimatedVisibility,
  Box,
  Card,
  EnterTransition,
  ExitTransition,
  Column,
  FilledIconButton,
  Icon,
  IconButton,
  LinearWavyProgressIndicator,
  Row,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import {
  clickable,
  fillMaxWidth,
  height,
  onGloballyPositioned,
  padding,
  weight,
} from "@expo/ui/jetpack-compose/modifiers";

import { useState } from "react";

import type { Track } from "@/api/types";

import { next, previous, togglePlay, useCurrentTrack, usePlayer, usePosition } from "@/player/player";
import { useStore } from "@/lib/store";
import { nowPlayingStore, openNowPlaying } from "@/ui/chrome";
import { Cover } from "@/ui/components";
import { Icons } from "@/ui/icons";
import { miniCoverStore } from "@/ui/motion";

/** Só a barrinha re-renderiza com a posição, não o mini player inteiro. */
function MiniProgress() {
  const position = usePosition();
  const duration = usePlayer((s) => s.duration);
  const playing = usePlayer((s) => s.playing);
  const colors = useMaterialColors();
  // Material 3 Expressive: barra ondulada enquanto toca (conteúdo ao vivo), reta quando pausa.
  return (
    <LinearWavyProgressIndicator
      progress={duration > 0 ? Math.min(position / duration, 1) : 0}
      amplitude={playing ? 1 : 0}
      wavelength={20}
      color={colors.primary}
      trackColor={colors.surfaceContainerHighest}
      stopSize={0}
      modifiers={[fillMaxWidth(), height(10), padding(12, 0, 12, 4)]}
    />
  );
}

const enter = EnterTransition.fadeIn()
  .plus(EnterTransition.expandVertically())
  .plus(EnterTransition.scaleIn({ initialScale: 0.9 }));
const exit = ExitTransition.fadeOut()
  .plus(ExitTransition.shrinkVertically())
  .plus(ExitTransition.scaleOut({ targetScale: 0.9 }));

/**
 * Cartão flutuante acima da barra de navegação. Entra e sai com "enter/exit" do Material 3, e
 * tocar abre "Tocando agora" crescendo a partir da capa.
 */
export function MiniPlayer() {
  const current = useCurrentTrack();
  // Última faixa mostrada, para o cartão continuar desenhado enquanto a animação de saída roda.
  const [lastShown, setLastShown] = useState<Track | undefined>(current);
  if (current && current !== lastShown) setLastShown(current);
  const track = current ?? lastShown;
  const playing = usePlayer((s) => s.playing);
  // Com "Tocando agora" aberto, a capa daqui é a que voa: esconde a original.
  const playerOpen = useStore(nowPlayingStore, (s) => s.phase !== "closed");
  const colors = useMaterialColors();
  return (
    <AnimatedVisibility visible={!!current} enterTransition={enter} exitTransition={exit}>
      {track ? (
        <Card
          colors={{ containerColor: colors.surfaceContainerHigh }}
          elevation={3}
          modifiers={[fillMaxWidth(), padding(12, 0, 12, 8), clickable(() => openNowPlaying(miniCoverStore.get()))]}
        >
          <Row verticalAlignment="center" modifiers={[fillMaxWidth(), padding(8, 8, 4, 8)]}>
            <Box modifiers={[onGloballyPositioned((l) => miniCoverStore.set(l))]}>
              <Cover coverId={track.coverId} size={48} radius={12} hidden={playerOpen} />
            </Box>
            <Column modifiers={[weight(1), padding(12, 0, 4, 0)]}>
              <Text style={{ typography: "titleSmall" }} maxLines={1} overflow="ellipsis">
                {track.title}
              </Text>
              <Text
                style={{ typography: "bodySmall" }}
                color={colors.onSurfaceVariant}
                maxLines={1}
                overflow="ellipsis"
              >
                {track.artistName}
              </Text>
            </Column>
            <IconButton onClick={previous}>
              <Icon source={Icons.skipPreviousFill} size={24} contentDescription="Anterior" />
            </IconButton>
            <FilledIconButton onClick={togglePlay}>
              <Icon
                source={playing ? Icons.pauseFill : Icons.playArrowFill}
                size={24}
                contentDescription={playing ? "Pausar" : "Tocar"}
              />
            </FilledIconButton>
            <IconButton onClick={next}>
              <Icon source={Icons.skipNextFill} size={24} contentDescription="Próxima" />
            </IconButton>
          </Row>
          <MiniProgress />
        </Card>
      ) : null}
    </AnimatedVisibility>
  );
}
