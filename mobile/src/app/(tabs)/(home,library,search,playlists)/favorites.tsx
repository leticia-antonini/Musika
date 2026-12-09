import { LazyColumn } from "@expo/ui/jetpack-compose";
import { useFocusEffect } from "expo-router";
import { useCallback } from "react";

import { useLoadable } from "@/lib/useLoadable";
import { play } from "@/player/player";
import { useApi } from "@/state/session";
import { LoadState, MessageBlock } from "@/ui/components";
import { CollectionHeader, DetailScreen } from "@/ui/Detail";
import { TrackRow } from "@/ui/TrackRow";

export default function FavoritesScreen() {
  const api = useApi();
  const { state, reload } = useLoadable(() => api.favorites(), [api]);
  // Voltou para a tela: pode ter favoritado algo em outro lugar.
  useFocusEffect(useCallback(() => reload(true), [reload]));
  return (
    <DetailScreen title="Favoritas">
      <LoadState state={state} reload={reload}>
        {(tracks) =>
          tracks.length === 0 ? (
            <MessageBlock text="Toque no coração de uma música para ela aparecer aqui." />
          ) : (
            <>
              <CollectionHeader title="Favoritas" tracks={tracks} />
              <LazyColumn.Items data={tracks} keyExtractor={(t) => String(t.id)} estimatedItemSize={72}>
                {({ item, index }) => <TrackRow track={item} onPress={() => play(tracks, index)} />}
              </LazyColumn.Items>
            </>
          )
        }
      </LoadState>
    </DetailScreen>
  );
}
