import {
  Card,
  Column,
  FilledIconButton,
  Icon,
  IconButton,
  LinearProgressIndicator,
  Row,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import { clickable, fillMaxWidth, height, padding, weight } from "@expo/ui/jetpack-compose/modifiers";

import { next, previous, togglePlay, useCurrentTrack, usePlayer, usePosition } from "@/player/player";
import { openNowPlaying } from "@/ui/chrome";
import { Cover } from "@/ui/components";
import { Icons } from "@/ui/icons";

/** Só a barrinha re-renderiza com a posição, não o mini player inteiro. */
function MiniProgress() {
  const position = usePosition();
  const duration = usePlayer((s) => s.duration);
  const colors = useMaterialColors();
  return (
    <LinearProgressIndicator
      progress={duration > 0 ? Math.min(position / duration, 1) : 0}
      color={colors.primary}
      trackColor={colors.surfaceContainerHighest}
      drawStopIndicator={{ stopSize: 0 }}
      gapSize={0}
      modifiers={[fillMaxWidth(), height(3)]}
    />
  );
}

/** Cartão flutuante acima da barra de navegação. Tocar abre "Tocando agora". */
export function MiniPlayer() {
  const track = useCurrentTrack();
  const playing = usePlayer((s) => s.playing);
  const colors = useMaterialColors();
  if (!track) return null;
  return (
    <Card
      colors={{ containerColor: colors.surfaceContainerHigh }}
      elevation={3}
      modifiers={[fillMaxWidth(), padding(12, 0, 12, 8), clickable(openNowPlaying)]}
    >
      <Row verticalAlignment="center" modifiers={[fillMaxWidth(), padding(8, 8, 4, 8)]}>
        <Cover coverId={track.coverId} size={48} radius={12} />
        <Column modifiers={[weight(1), padding(12, 0, 4, 0)]}>
          <Text style={{ typography: "titleSmall" }} maxLines={1} overflow="ellipsis">
            {track.title}
          </Text>
          <Text style={{ typography: "bodySmall" }} color={colors.onSurfaceVariant} maxLines={1} overflow="ellipsis">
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
  );
}
