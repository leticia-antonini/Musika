import {
  Box,
  Card,
  Column,
  FilledIconButton,
  Icon,
  LazyColumn,
  LazyRow,
  Row,
  Text,
  useMaterialColors,
} from "@expo/ui/jetpack-compose";
import {
  fillMaxSize,
  fillMaxWidth,
  offset,
  padding,
  Shapes,
  size,
  weight,
} from "@expo/ui/jetpack-compose/modifiers";
import { useCallback } from "react";

import { errorText } from "@/api/client";
import type { Album, Track } from "@/api/types";
import { useLoadable } from "@/lib/useLoadable";
import { play } from "@/player/player";
import { useApi, useSession } from "@/state/session";
import { AlbumCard } from "@/ui/AlbumCard";
import { showMessage } from "@/ui/chrome";
import { Cover, HeaderAction, LoadState, MessageBlock, ScreenHeader, SectionTitle } from "@/ui/components";
import { Icons } from "@/ui/icons";
import { useNav } from "@/ui/nav";
import { Screen, useListPadding } from "@/ui/Screen";
import { TrackRow } from "@/ui/TrackRow";

const COLLAGE_SHAPES = [Shapes.Material.Cookie9Sided, Shapes.Material.Clover4Leaf, Shapes.Material.SoftBurst];

/** Destaque "Seu mix": músicas aleatórias da biblioteca, com uma colagem de capas. */
function MixHero({ covers, onPlay }: { covers: (string | null | undefined)[]; onPlay: () => void }) {
  const colors = useMaterialColors();
  return (
    <Card colors={{ containerColor: colors.primaryContainer }} modifiers={[fillMaxWidth(), padding(16, 8, 16, 8)]}>
      <Row verticalAlignment="center" modifiers={[fillMaxWidth(), padding(20, 20, 12, 20)]}>
        <Column modifiers={[weight(1)]}>
          <Text style={{ typography: "displaySmall", fontWeight: "700" }} color={colors.onPrimaryContainer}>
            Seu mix
          </Text>
          <Text style={{ typography: "bodyMedium" }} color={colors.onPrimaryContainer}>
            Músicas aleatórias da sua biblioteca
          </Text>
          <Box modifiers={[padding(0, 16, 0, 0)]}>
            <FilledIconButton onClick={onPlay} modifiers={[size(72, 72)]}>
              <Icon source={Icons.playArrowFill} size={40} contentDescription="Tocar o mix" />
            </FilledIconButton>
          </Box>
        </Column>
        <Box modifiers={[size(132, 132)]}>
          {COLLAGE_SHAPES.map((shape, i) => (
            <Box key={i} modifiers={[offset([0, 52, 20][i] ?? 0, [0, 24, 64][i] ?? 0)]}>
              <Cover coverId={covers[i]} size={[80, 76, 68][i] ?? 64} shape={shape} />
            </Box>
          ))}
        </Box>
      </Row>
    </Card>
  );
}

type HomeData = { albums: Album[]; recent: Track[]; top: Track[] };

export default function HomeScreen() {
  const api = useApi();
  const session = useSession();
  const nav = useNav();
  const listPadding = useListPadding();
  const username = session.status === "signedIn" ? session.user.username : "";
  const { state, reload } = useLoadable<HomeData>(async () => {
    const [albums, recent, top] = await Promise.all([api.recentAlbums(), api.recentlyPlayed(), api.mostPlayed()]);
    return { albums, recent, top };
  }, [api]);

  const playMix = useCallback(() => {
    api.randomTracks().then(
      (tracks) => (tracks.length ? play(tracks) : showMessage("A biblioteca está vazia.")),
      (e: unknown) => showMessage(`Não foi possível montar o mix. ${errorText(e)}`),
    );
  }, [api]);

  const covers = state.status === "ready" ? state.value.albums.slice(0, 3).map((a) => a.coverId) : [];

  return (
    <Screen>
      <LazyColumn modifiers={[fillMaxSize()]} contentPadding={listPadding}>
        <ScreenHeader title={`Olá, ${username}`} subtitle="O que vamos ouvir hoje?">
          <HeaderAction icon="favorite" label="Favoritas" onClick={nav.favorites} />
          <HeaderAction icon="settings" label="Configurações" onClick={nav.settings} />
        </ScreenHeader>
        <MixHero covers={covers} onPlay={playMix} />
        <LoadState state={state} reload={reload}>
          {(home) => (
            <Column modifiers={[fillMaxWidth()]}>
              {home.albums.length ? (
                <>
                  <SectionTitle>Adicionados recentemente</SectionTitle>
                  <LazyRow horizontalArrangement={{ spacedBy: 12 }} contentPadding={{ start: 16, end: 16 }}>
                    <LazyRow.Items data={home.albums} keyExtractor={(a) => String(a.id)} estimatedItemSize={148}>
                      {({ item }) => (
                        <AlbumCard
                          title={item.title}
                          subtitle={item.artistName}
                          coverId={item.coverId}
                          size={148}
                          onPress={() => nav.album(item.id)}
                        />
                      )}
                    </LazyRow.Items>
                  </LazyRow>
                </>
              ) : (
                <MessageBlock text="Sua biblioteca está vazia. Adicione músicas pelo painel admin do servidor." />
              )}
              {home.recent.length ? <SectionTitle>Tocadas recentemente</SectionTitle> : null}
              {home.recent.slice(0, 8).map((t, i) => (
                <TrackRow key={`r${t.id}-${i}`} track={t} onPress={() => play(home.recent, i)} />
              ))}
              {home.top.length ? <SectionTitle>Mais tocadas</SectionTitle> : null}
              {home.top.slice(0, 8).map((t, i) => (
                <TrackRow key={`t${t.id}-${i}`} track={t} onPress={() => play(home.top, i)} />
              ))}
            </Column>
          )}
        </LoadState>
      </LazyColumn>
    </Screen>
  );
}
