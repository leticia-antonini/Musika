import { Column, Text, useMaterialColors } from "@expo/ui/jetpack-compose";
import {
  animateContentSize,
  clickable,
  fillMaxSize,
  fillMaxWidth,
  padding,
  verticalScroll,
} from "@expo/ui/jetpack-compose/modifiers";
import { useMemo } from "react";

import { ApiError } from "@/api/client";
import type { Lyrics } from "@/api/types";
import { currentLineIndex } from "@/lib/lyrics";
import { useLoadable } from "@/lib/useLoadable";
import { seekTo, usePosition } from "@/player/player";
import { useApi } from "@/state/session";
import { LoadingBlock, MessageBlock } from "@/ui/components";

/** Linhas antes e depois da atual na letra sincronizada. */
const BEFORE = 3;
const AFTER = 7;

function SyncedLyrics({ lyrics }: { lyrics: Lyrics }) {
  const colors = useMaterialColors();
  const position = usePosition();
  const lines = lyrics.lines;
  const current = currentLineIndex(lines, position * 1000);
  // Janela em volta da linha atual: a letra "rola" sozinha conforme a música anda.
  const start = Math.max(0, current - BEFORE);
  const visible = useMemo(
    () => lines.slice(start, Math.max(start + BEFORE + AFTER + 1, current + AFTER + 1)),
    [lines, start, current],
  );
  return (
    // Mola "spatial default" do esquema expressivo do M3 (ui/motion.ts).
    <Column modifiers={[fillMaxWidth(), animateContentSize(0.8, 380), padding(24, 8, 24, 8)]} verticalArrangement={{ spacedBy: 14 }}>
      {visible.map((line, i) => {
        const index = start + i;
        const active = index === current;
        return (
          <Text
            key={`${index}-${line.timeMs}`}
            style={{ typography: active ? "headlineSmall" : "titleLarge", fontWeight: active ? "700" : "500" }}
            color={active ? colors.primary : index < current ? colors.outline : colors.onSurfaceVariant}
            modifiers={[fillMaxWidth(), clickable(() => seekTo(line.timeMs / 1000))]}
          >
            {line.text || "♪"}
          </Text>
        );
      })}
    </Column>
  );
}

function PlainLyrics({ lyrics }: { lyrics: Lyrics }) {
  const colors = useMaterialColors();
  return (
    <Column modifiers={[fillMaxSize(), verticalScroll(), padding(24, 8, 24, 24)]} verticalArrangement={{ spacedBy: 8 }}>
      {lyrics.lines.map((line, i) => (
        <Text key={i} style={{ typography: "titleMedium" }} color={colors.onSurface}>
          {line.text}
        </Text>
      ))}
    </Column>
  );
}

/** Letra do .lrc ao lado da música; tocar numa linha sincronizada pula para ela. */
export function LyricsView({ trackId }: { trackId: number }) {
  const api = useApi();
  const { state, reload } = useLoadable(
    () =>
      api.lyrics(trackId).catch((e: unknown) => {
        if (e instanceof ApiError && e.status === 404) return null;
        throw e;
      }),
    [api, trackId],
  );
  if (state.status === "loading") return <LoadingBlock />;
  if (state.status === "error") return <MessageBlock text={state.message} action="Tentar de novo" onAction={reload} />;
  const lyrics = state.value;
  if (!lyrics || lyrics.lines.length === 0) return <MessageBlock text="Esta música não tem letra." />;
  return lyrics.synced ? <SyncedLyrics lyrics={lyrics} /> : <PlainLyrics lyrics={lyrics} />;
}
