import {
  Column,
  FilledIconButton,
  FilledTonalIconButton,
  Icon,
  IconButton,
  IconToggleButton,
  Row,
  Shape,
  Slider,
  Spacer,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import { clickable, fillMaxWidth, height, padding, size, weight } from "@expo/ui/jetpack-compose/modifiers";
import { useEffect, useRef, useState } from "react";
import { BackHandler, Image, StyleSheet, useWindowDimensions, View } from "react-native";
import { GestureDetector, usePanGesture } from "react-native-gesture-handler";
import Animated, { interpolate, useAnimatedStyle, useSharedValue, withSpring } from "react-native-reanimated";
import { useSafeAreaInsets } from "react-native-safe-area-context";
import { scheduleOnRN } from "react-native-worklets";

import type { Track } from "@/api/types";
import { useCover } from "@/lib/covers";
import { useStore } from "@/lib/store";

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
import { closeNowPlaying, finishCloseNowPlaying, nowPlayingStore } from "@/ui/chrome";
import { Icons } from "@/ui/icons";
import { type Rect, Springs } from "@/ui/motion";
import { useNav } from "@/ui/nav";
import { ThemedHost, useAppColors } from "@/ui/theme";

type Mode = "cover" | "lyrics" | "queue";

/** Slider e tempos: o único trecho que re-renderiza 4 vezes por segundo. */
function SeekBar({ info }: { info: string | null }) {
  const position = usePosition();
  const duration = usePlayer((s) => s.duration);
  const colors = useMaterialColors();
  const [dragging, setDragging] = useState<number | null>(null);
  // Num toque, o Compose chama onValueChange e onValueChangeFinished seguidos, antes de o React
  // re-renderizar: o valor vai por uma ref, não pelo estado (que ainda estaria velho).
  const pending = useRef<number | null>(null);
  const shown = dragging ?? position;
  return (
    <Column modifiers={[fillMaxWidth(), padding(24, 0, 24, 0)]}>
      <Slider
        value={duration > 0 ? Math.min(shown, duration) : 0}
        min={0}
        max={Math.max(duration, 1)}
        onValueChange={(v) => {
          pending.current = v;
          setDragging(v);
        }}
        onValueChangeFinished={() => {
          if (pending.current !== null) seekTo(pending.current);
          pending.current = null;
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

const PLAYING_CORNERS = { topStart: 28, topEnd: 28, bottomStart: 28, bottomEnd: 28 };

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
      <IconToggleButton checked={shuffle} onCheckedChange={toggleShuffle}>
        <Icon source={Icons.shuffle} size={24} tint={shuffle ? on : off} contentDescription="Aleatório" />
      </IconToggleButton>
      <FilledTonalIconButton onClick={previous} modifiers={[size(64, 64)]}>
        <Icon source={Icons.skipPreviousFill} size={32} contentDescription="Anterior" />
      </FilledTonalIconButton>
      {/* Expressive: o botão muda de forma (círculo pausado, quadrado arredondado tocando). */}
      <FilledIconButton
        onClick={togglePlay}
        shape={playing ? Shape.RoundedCorner({ cornerRadii: PLAYING_CORNERS }) : Shape.Circle({})}
        modifiers={[size(88, 88)]}
      >
        <Icon
          source={playing ? Icons.pauseFill : Icons.playArrowFill}
          size={44}
          contentDescription={playing ? "Pausar" : "Tocar"}
        />
      </FilledIconButton>
      <FilledTonalIconButton onClick={next} modifiers={[size(64, 64)]}>
        <Icon source={Icons.skipNextFill} size={32} contentDescription="Próxima" />
      </FilledTonalIconButton>
      <IconToggleButton checked={repeat !== "off"} onCheckedChange={cycleRepeat}>
        <Icon
          source={repeat === "one" ? Icons.repeatOne : Icons.repeat}
          size={24}
          tint={repeat === "off" ? off : on}
          contentDescription={repeat === "off" ? "Repetir" : repeat === "all" ? "Repetir a fila" : "Repetir a música"}
        />
      </IconToggleButton>
    </Row>
  );
}

type HeaderProps = {
  track: Track;
  mode: Mode;
  setMode: (m: Mode) => void;
  topInset: number;
};

function Header({ track, mode, setMode, topInset }: HeaderProps) {
  const colors = useMaterialColors();
  const nav = useNav();
  const toggleMode = (m: Mode) => () => setMode(mode === m ? "cover" : m);
  return (
    <Row verticalAlignment="center" modifiers={[fillMaxWidth(), padding(8, topInset + 4, 8, 4)]}>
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
  );
}

/** Fecha "Tocando agora" e navega (para o álbum ou o artista). */
function goTo(fn: () => void) {
  return () => {
    closeNowPlaying();
    fn();
  };
}

function Footer({ track, bottomInset }: { track: Track; bottomInset: number }) {
  const colors = useMaterialColors();
  const favorite = useIsFavorite(track.id);
  const nav = useNav();
  return (
    <Column modifiers={[fillMaxWidth(), padding(0, 0, 0, bottomInset + 8)]}>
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

function lerp(a: number, b: number, t: number) {
  "worklet";
  return a + (b - a) * t;
}

/**
 * "Tocando agora": só a capa se move. Ela voa de `origin` (a capa do mini player ou da linha
 * tocada) até o lugar dela, enquanto o resto da tela aparece com fade; ao fechar, volta voando
 * até o mini player. Arrastar a capa ou o topo para baixo leva a capa junto com o dedo; soltar
 * além de um trecho (ou rápido) fecha, senão volta.
 */
type Phase = "closed" | "open" | "closing";

function NowPlayingScreen({ track, phase, origin }: { track: Track; phase: Phase; origin: Rect | null }) {
  const closing = phase === "closing";
  const active = phase !== "closed";
  const { width: W, height: H } = useWindowDimensions();
  const insets = useSafeAreaInsets();
  const colors = useAppColors();
  const uri = useCover(track.coverId);
  const [mode, setMode] = useState<Mode>("cover");
  // Área entre o topo e os controles; a capa fica centrada nela.
  const [middle, setMiddle] = useState<{ y: number; height: number } | null>(null);
  const progress = useSharedValue(0);
  const releaseVelocity = useSharedValue(0);

  const from: Rect = origin ?? {
    x: W / 2 - 28,
    y: H - 160,
    width: 56,
    height: 56,
  };
  const coverSize = middle ? Math.max(0, Math.min(W - 48, 420, middle.height - 24)) : 0;
  const target: Rect | null = middle
    ? {
        x: (W - coverSize) / 2,
        y: middle.y + (middle.height - coverSize) / 2,
        width: coverSize,
        height: coverSize,
      }
    : null;
  const measured = middle !== null;

  // Abre quando já se sabe onde a capa vai parar.
  const opening = measured && phase === "open";
  useEffect(() => {
    if (opening) progress.set(withSpring(1, Springs.spatialDefault));
  }, [opening, progress]);

  // Fecha a partir de onde estiver (inclusive no meio de um arrasto).
  useEffect(() => {
    if (!closing) return;
    // Sai com a velocidade do dedo, se veio de um arrasto.
    const velocity = releaseVelocity.get();
    releaseVelocity.set(0);
    progress.set(
      withSpring(0, { ...Springs.spatialDefault, velocity }, (done) => {
        if (done) scheduleOnRN(finishCloseNowPlaying);
      }),
    );
  }, [closing, progress, releaseVelocity]);

  useEffect(() => {
    if (phase !== "open") return;
    const sub = BackHandler.addEventListener("hardwareBackPress", () => {
      closeNowPlaying();
      return true;
    });
    return () => sub.remove();
  }, [phase]);

  const pan = usePanGesture({
    activeOffsetY: 12,
    failOffsetX: [-24, 24],
    onUpdate: (e) => {
      "worklet";
      progress.set(Math.min(1, Math.max(0, 1 - e.translationY / (H * 0.6))));
    },
    onDeactivate: (e) => {
      "worklet";
      // Velocidade do dedo convertida para a escala do progresso (0 a 1).
      const velocity = -e.velocityY / (H * 0.6);
      if (e.translationY > H * 0.15 || e.velocityY > 900) {
        releaseVelocity.set(velocity);
        scheduleOnRN(closeNowPlaying);
      } else {
        progress.set(withSpring(1, { ...Springs.spatialFast, velocity }));
      }
    },
  });

  // Fundo: só aparece (fade); quem se move é a capa.
  const backgroundStyle = useAnimatedStyle(() => ({
    opacity: interpolate(progress.value, [0, 0.5], [0, 1], "clamp"),
  }));

  // Conteúdo entra depois que a capa já andou um pouco.
  const contentStyle = useAnimatedStyle(() => {
    const t = progress.value;
    return {
      opacity: interpolate(t, [0.35, 1], [0, 1], "clamp"),
      transform: [{ translateY: (1 - t) * 64 }],
    };
  });

  // Capa voando da origem até o lugar dela (sem mudar o tamanho do layout: só translate + scale).
  const coverStyle = useAnimatedStyle(() => {
    if (!active || !target || target.width === 0) return { opacity: 0 };
    const t = progress.value;
    const s = lerp(from.width / target.width, 1, t);
    const dx = lerp(from.x + from.width / 2, target.x + target.width / 2, t) - (target.x + target.width / 2);
    const dy = lerp(from.y + from.height / 2, target.y + target.height / 2, t) - (target.y + target.height / 2);
    return {
      opacity: 1,
      borderRadius: lerp(12, 28, t) / s,
      transform: [{ translateX: dx }, { translateY: dy }, { scale: s }],
    };
  });

  // Com a letra ou a fila na tela, a capa só aparece para voltar ao mini player.
  const showCover = mode === "cover" || closing;

  return (
    <View style={StyleSheet.absoluteFill} pointerEvents={phase === "open" ? "box-none" : "none"}>
      <Animated.View style={[StyleSheet.absoluteFill, { backgroundColor: colors.surface }, backgroundStyle]} />
      <Animated.View style={[StyleSheet.absoluteFill, contentStyle]}>
        <GestureDetector gesture={pan}>
          <View>
            <ThemedHost matchContents={{ vertical: true }} style={{ width: "100%" }}>
              <Header track={track} mode={mode} setMode={setMode} topInset={insets.top} />
            </ThemedHost>
          </View>
        </GestureDetector>
        {mode === "cover" ? (
          <GestureDetector gesture={pan}>
            <View
              style={{ flex: 1 }}
              onLayout={(e) =>
                setMiddle({
                  y: e.nativeEvent.layout.y,
                  height: e.nativeEvent.layout.height,
                })
              }
            />
          </GestureDetector>
        ) : active ? (
          <ThemedHost style={{ flex: 1 }}>
            {mode === "lyrics" ? <LyricsView trackId={track.id} /> : <QueueView />}
          </ThemedHost>
        ) : (
          <View style={{ flex: 1 }} />
        )}
        <ThemedHost matchContents={{ vertical: true }} style={{ width: "100%" }}>
          <Footer track={track} bottomInset={insets.bottom} />
        </ThemedHost>
      </Animated.View>
      {showCover && target ? (
        <Animated.View
          pointerEvents="none"
          style={[
            styles.cover,
            {
              left: target.x,
              top: target.y,
              width: target.width,
              height: target.height,
            },
            { backgroundColor: colors.surfaceContainerHighest },
            coverStyle,
          ]}
        >
          {uri ? <Image source={{ uri }} style={StyleSheet.absoluteFill} resizeMode="cover" fadeDuration={0} /> : null}
        </Animated.View>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  cover: { position: "absolute", overflow: "hidden" },
});

/**
 * "Tocando agora" fica montado (invisível e sem tocar em nada) enquanto houver música: abrir vira
 * só animação, sem criar as telas do Compose no meio dela, que era o que engasgava.
 */
export function NowPlayingOverlay() {
  const state = useStore(nowPlayingStore);
  const track = useCurrentTrack();
  // A fila acabou com a tela aberta: some sem animação.
  useEffect(() => {
    if (state.phase !== "closed" && !track) finishCloseNowPlaying();
  }, [state.phase, track]);
  if (!track) return null;
  return <NowPlayingScreen track={track} phase={state.phase} origin={state.origin} />;
}
