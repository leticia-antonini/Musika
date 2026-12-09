import { LazyColumn } from "@expo/ui/jetpack-compose";
import { useLocalSearchParams } from "expo-router";

import { formatDuration, plural } from "@/lib/format";
import { useLoadable } from "@/lib/useLoadable";
import { play } from "@/player/player";
import { useApi } from "@/state/session";
import { LoadState } from "@/ui/components";
import { CollectionHeader, DetailScreen } from "@/ui/Detail";
import { useNav } from "@/ui/nav";
import { TrackRow } from "@/ui/TrackRow";

export default function AlbumScreen() {
  const id = Number(useLocalSearchParams<{ id: string }>().id);
  const api = useApi();
  const nav = useNav();
  const { state, reload } = useLoadable(() => api.album(id), [api, id]);
  const title = state.status === "ready" ? state.value.title : "Álbum";
  return (
    <DetailScreen title={title}>
      <LoadState state={state} reload={reload}>
        {(album) => (
          <>
            <CollectionHeader
              coverId={album.coverId}
              title={album.title}
              subtitle={album.artistName}
              onSubtitle={() => nav.artist(album.artistId)}
              details={[album.year, plural(album.trackCount, "música", "músicas"), formatDuration(album.duration)]
                .filter(Boolean)
                .join(" · ")}
              tracks={album.tracks}
            />
            <LazyColumn.Items data={album.tracks} keyExtractor={(t) => String(t.id)} estimatedItemSize={72}>
              {({ item, index }) => <TrackRow track={item} showTrackNo onPress={() => play(album.tracks, index)} />}
            </LazyColumn.Items>
          </>
        )}
      </LoadState>
    </DetailScreen>
  );
}
