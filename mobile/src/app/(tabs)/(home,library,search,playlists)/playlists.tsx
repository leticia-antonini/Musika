import { LazyColumn, ListItem, Text } from "@expo/ui/jetpack-compose";
import { clickable, fillMaxSize } from "@expo/ui/jetpack-compose/modifiers";
import { useFocusEffect } from "expo-router";
import { useCallback, useState } from "react";

import { errorText } from "@/api/client";
import { formatDuration, plural } from "@/lib/format";
import { useLoadable } from "@/lib/useLoadable";
import { useApi } from "@/state/session";
import { NameDialog } from "@/ui/AddToPlaylistDialog";
import { showMessage } from "@/ui/chrome";
import { Cover, HeaderAction, LoadState, MessageBlock, ScreenHeader } from "@/ui/components";
import { useNav } from "@/ui/nav";
import { Screen, useListPadding } from "@/ui/Screen";

export default function PlaylistsScreen() {
  const api = useApi();
  const nav = useNav();
  const listPadding = useListPadding();
  const [creating, setCreating] = useState(false);
  const { state, reload } = useLoadable(() => api.playlists(), [api]);
  useFocusEffect(useCallback(() => reload(true), [reload]));

  const create = async (name: string) => {
    setCreating(false);
    try {
      const p = await api.createPlaylist(name);
      nav.playlist(p.id);
    } catch (e) {
      showMessage(errorText(e));
    }
  };

  return (
    <Screen>
      <LazyColumn modifiers={[fillMaxSize()]} contentPadding={listPadding}>
        <ScreenHeader title="Playlists">
          <HeaderAction icon="add" label="Nova playlist" onClick={() => setCreating(true)} />
        </ScreenHeader>
        <LoadState state={state} reload={reload}>
          {(playlists) =>
            playlists.length === 0 ? (
              <MessageBlock text="Nenhuma playlist ainda." action="Criar playlist" onAction={() => setCreating(true)} />
            ) : (
              <LazyColumn.Items data={playlists} keyExtractor={(p) => String(p.id)} estimatedItemSize={80}>
                {({ item }) => (
                  <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(() => nav.playlist(item.id))]}>
                    <ListItem.LeadingContent>
                      <Cover coverId={item.coverId} size={56} radius={14} placeholderIcon="queueMusic" />
                    </ListItem.LeadingContent>
                    <ListItem.HeadlineContent>
                      <Text maxLines={1} overflow="ellipsis">
                        {item.name}
                      </Text>
                    </ListItem.HeadlineContent>
                    <ListItem.SupportingContent>
                      <Text>{`${plural(item.trackCount, "música", "músicas")} · ${formatDuration(item.duration)}`}</Text>
                    </ListItem.SupportingContent>
                  </ListItem>
                )}
              </LazyColumn.Items>
            )
          }
        </LoadState>
      </LazyColumn>
      {creating ? <NameDialog title="Nova playlist" initial="" onDismiss={() => setCreating(false)} onConfirm={create} /> : null}
    </Screen>
  );
}
