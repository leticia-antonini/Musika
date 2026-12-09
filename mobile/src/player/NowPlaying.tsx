import {
  Box,
  Column,
  FilledIconButton,
  FilledTonalIconButton,
  Icon,
  IconButton,
  ModalBottomSheet,
  Row,
  Slider,
  Spacer,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import {
  clickable,
  fillMaxHeight,
  fillMaxWidth,
  height,
  padding,
  size,
  weight,
} from "@expo/ui/jetpack-compose/modifiers";
import { useState } from "react";
import { useWindowDimensions } from "react-native";
import { useSafeAreaInsets } from "react-native-safe-area-context";

import { audioInfo, formatDuration } from "@/lib/format";
import { LyricsView } from "@/player/Lyrics";
import {
  cycleRepeat,
  next,
  previous,
  seekTo,
  toggleShuffle,
  togglePlay,
  useCurrentTrack,
  usePlayer,
  usePosition,
} from "@/player/player";
import { QueueView } from "@/player/Queue";
import { toggleFavorite, useIsFavorite } from "@/state/favorites";
import { closeNowPlaying } from "@/ui/chrome";
import { Cover } from "@/ui/components";
import { Icons } from "@/ui/icons";
import { useNav } from "@/ui/nav";

type Mode = "cover" | "lyrics" | "queue";

/** Slider e tempos: o único trecho que re-renderiza 4 vezes por segundo. */
function SeekBar({ info }: { info: string | null }) {
  const position = usePosition();
  const duration = usePlayer((s) => s.duration);
  const colors = useMaterialColors();
  const [dragging, setDragging] = useState<number | null>(null);
  const shown = dragging ?? position;
  return (
    <Column modifiers={[fillMaxWidth(), padding(24, 0, 24, 0)]}>
      <Slider
        value={duration > 0 ? Math.min(shown, duration) : 0}
        min={0}
        max={Math.max(duration, 1)}
        onValueChange={setDragging}
        onValueChangeFinished={() => {
          if (dragging !== null) seekTo(dragging);
          setDragging(null);
        }}
        modifiers={[fillMaxWidth()]}
      />
      <Row modifiers={[fillMaxWidth()]} verticalAlignment="center">
        <Text style={{ typography: "labelMedium" }} color={colors.onSurfaceVariant}>
          {formatDuration(shown)}
        </Text>
        <Spacer modifiers={[weight(1)]} />
        {info ? (
          <Text style={{ typography: "labelMedium" }} color={colors.onSurfaceVariant}>
            {info}
          </Text>
        ) : null}
        <Spacer modifiers={[weight(1)]} />
        <Text style={{ typography: "labelMedium" }} color={colors.onSurfaceVariant}>
          {formatDuration(duration)}
        </Text>
      </Row>
    </Column>
  );
}

function Controls() {
  const playing = usePlayer((s) => s.playing);
  const shuffle = usePlayer((s) => s.shuffle);
  const repeat = usePlayer((s) => s.repeat);
  const colors = useMaterialColors();
  const on = colors.primary;
  const off = colors.onSurfaceVariant;
  return (
    <Row
      verticalAlignment="center"
      horizontalArrangement="spaceEvenly"
      modifiers={[fillMaxWidth(), padding(12, 8, 12, 8)]}
    >
      <IconButton onClick={toggleShuffle}>
        <Icon source={Icons.shuffle} size={24} tint={shuffle ? on : off} contentDescription="Aleatório" />
      </IconButton>
      <FilledTonalIconButton onClick={previous} modifiers={[size(64, 64)]}>
        <Icon source={Icons.skipPreviousFill} size={32} contentDescription="Anterior" />
      </FilledTonalIconButton>
      <FilledIconButton onClick={togglePlay} modifiers={[size(88, 88)]}>
        <Icon
          source={playing ? Icons.pauseFill : Icons.playArrowFill}
          size={44}
          contentDescription={playing ? "Pausar" : "Tocar"}
        />
      </FilledIconButton>
      <FilledTonalIconButton onClick={next} modifiers={[size(64, 64)]}>
        <Icon source={Icons.skipNextFill} size={32} contentDescription="Próxima" />
      </FilledTonalIconButton>
      <IconButton onClick={cycleRepeat}>
        <Icon
          source={repeat === "one" ? Icons.repeatOne : Icons.repeat}
          size={24}
          tint={repeat === "off" ? off : on}
          contentDescription={repeat === "off" ? "Repetir" : repeat === "all" ? "Repetir a fila" : "Repetir a música"}
        />
      </IconButton>
    </Row>
  );
}

function NowPlayingContent() {
  const track = useCurrentTrack();
  const colors = useMaterialColors();
  const favorite = useIsFavorite(track?.id);
  const insets = useSafeAreaInsets();
  const { width } = useWindowDimensions();
  const nav = useNav();
  const [mode, setMode] = useState<Mode>("cover");
  if (!track) return null;

  const goTo = (fn: () => void) => () => {
    closeNowPlaying();
    fn();
  };
  const toggleMode = (m: Mode) => () => setMode((cur) => (cur === m ? "cover" : m));
  const coverSize = Math.min(width - 48, 420);

  return (
    <Column modifiers={[fillMaxWidth(), fillMaxHeight(), padding(0, insets.top, 0, insets.bottom + 8)]}>
      <Row verticalAlignment="center" modifiers={[fillMaxWidth(), padding(8, 4, 8, 4)]}>
        <IconButton onClick={closeNowPlaying}>
          <Icon source={Icons.keyboardArrowDown} size={28} contentDescription="Fechar" />
        </IconButton>
        <Column horizontalAlignment="center" modifiers={[weight(1)]}>
          <Text style={{ typography: "labelMedium" }} color={colors.onSurfaceVariant}>
            Tocando agora
          </Text>
          <Text
            style={{ typography: "titleSmall" }}
            maxLines={1}
            overflow="ellipsis"
            modifiers={[clickable(goTo(() => nav.album(track.albumId)))]}
          >
            {track.albumTitle}
          </Text>
        </Column>
        <IconButton onClick={toggleMode("lyrics")}>
          <Icon
            source={Icons.lyrics}
            size={24}
            tint={mode === "lyrics" ? colors.primary : undefined}
            contentDescription="Letra"
          />
        </IconButton>
        <IconButton onClick={toggleMode("queue")}>
          <Icon
            source={mode === "queue" ? Icons.queueMusicFill : Icons.queueMusic}
            size={24}
            tint={mode === "queue" ? colors.primary : undefined}
            contentDescription="Fila"
          />
        </IconButton>
      </Row>

      <Box contentAlignment="center" modifiers={[fillMaxWidth(), weight(1)]}>
        {mode === "cover" ? (
          <Cover coverId={track.coverId} size={coverSize} radius={28} />
        ) : mode === "lyrics" ? (
          <LyricsView trackId={track.id} />
        ) : (
          <QueueView />
        )}
      </Box>

      <Row verticalAlignment="center" modifiers={[fillMaxWidth(), padding(24, 16, 12, 4)]}>
        <Column modifiers={[weight(1)]}>
          <Text style={{ typography: "headlineSmall", fontWeight: "600" }} maxLines={1} overflow="ellipsis">
            {track.title}
          </Text>
          <Text
            style={{ typography: "titleMedium" }}
            color={colors.onSurfaceVariant}
            maxLines={1}
            overflow="ellipsis"
            modifiers={[clickable(goTo(() => nav.artist(track.artistId)))]}
          >
            {track.artistName}
          </Text>
        </Column>
        <IconButton onClick={() => void toggleFavorite(track.id)}>
          <Icon
            source={favorite ? Icons.favoriteFill : Icons.favorite}
            size={28}
            tint={favorite ? colors.primary : colors.onSurfaceVariant}
            contentDescription={favorite ? "Tirar das favoritas" : "Favoritar"}
          />
        </IconButton>
      </Row>
      <SeekBar info={audioInfo(track)} />
      <Controls />
      <Spacer modifiers={[height(8)]} />
    </Column>
  );
}

/** "Tocando agora": folha em tela cheia; arrastar para baixo ou voltar fecha. */
export function NowPlayingSheet() {
  const colors = useMaterialColors();
  return (
    <ModalBottomSheet
      onDismissRequest={closeNowPlaying}
      skipPartiallyExpanded
      initialFullyExpanded
      showDragHandle={false}
      containerColor={colors.surface}
      contentWindowInsets={{ top: 0, bottom: 0, start: 0, end: 0 }}
    >
      <NowPlayingContent />
    </ModalBottomSheet>
  );
}
