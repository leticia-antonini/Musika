import { LazyColumn, LazyRow } from "@expo/ui/jetpack-compose";
import { useLocalSearchParams } from "expo-router";

import { plural } from "@/lib/format";
import { useLoadable } from "@/lib/useLoadable";
import { play } from "@/player/player";
import { useApi } from "@/state/session";
import { AlbumCard } from "@/ui/AlbumCard";
import { LoadState, SectionTitle } from "@/ui/components";
import { CollectionHeader, DetailScreen } from "@/ui/Detail";
import { useNav } from "@/ui/nav";
import { TrackRow } from "@/ui/TrackRow";

export default function ArtistScreen() {
  const id = Number(useLocalSearchParams<{ id: string }>().id);
  const api = useApi();
  const nav = useNav();
  const { state, reload } = useLoadable(() => api.artist(id), [api, id]);
  const title = state.status === "ready" ? state.value.name : "Artista";
  return (
    <DetailScreen title={title}>
      <LoadState state={state} reload={reload}>
        {(artist) => (
          <>
            <CollectionHeader
              coverId={artist.coverId}
              title={artist.name}
              details={`${plural(artist.albumCount, "álbum", "álbuns")} · ${plural(artist.trackCount, "música", "músicas")}`}
              tracks={artist.tracks}
              round
            />
            {artist.albums.length ? <SectionTitle>Álbuns</SectionTitle> : null}
            {artist.albums.length ? (
              <LazyRow horizontalArrangement={{ spacedBy: 12 }} contentPadding={{ start: 16, end: 16 }}>
                <LazyRow.Items data={artist.albums} keyExtractor={(a) => String(a.id)} estimatedItemSize={140}>
                  {({ item }) => (
                    <AlbumCard
                      title={item.title}
                      subtitle={item.year ? String(item.year) : undefined}
                      coverId={item.coverId}
                      size={140}
                      onPress={() => nav.album(item.id)}
                    />
                  )}
                </LazyRow.Items>
              </LazyRow>
            ) : null}
            {artist.tracks.length ? <SectionTitle>Músicas</SectionTitle> : null}
            <LazyColumn.Items data={artist.tracks} keyExtractor={(t) => String(t.id)} estimatedItemSize={72}>
              {({ item, index }) => <TrackRow track={item} onPress={() => play(artist.tracks, index)} />}
            </LazyColumn.Items>
          </>
        )}
      </LoadState>
    </DetailScreen>
  );
}
