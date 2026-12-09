import { AlertDialog, Icon, IconButton, LazyColumn, Text, TextButton } from "@expo/ui/jetpack-compose";
import { useLocalSearchParams } from "expo-router";
import { useMemo, useState } from "react";

import { errorText } from "@/api/client";
import type { PlaylistDetail } from "@/api/types";
import { formatDuration, plural } from "@/lib/format";
import { stableKeys } from "@/lib/search";
import { moved } from "@/lib/shuffle";
import { useLoadable } from "@/lib/useLoadable";
import { play } from "@/player/player";
import { useApi } from "@/state/session";
import { NameDialog } from "@/ui/AddToPlaylistDialog";
import { showMessage } from "@/ui/chrome";
import { LoadState, MessageBlock } from "@/ui/components";
import { CollectionHeader, DetailScreen } from "@/ui/Detail";
import { Icons } from "@/ui/icons";
import { useNav } from "@/ui/nav";
import { TrackRow } from "@/ui/TrackRow";

function PlaylistBody({ playlist, save }: { playlist: PlaylistDetail; save: (trackIds: number[]) => void }) {
  const tracks = playlist.tracks;
  const keys = useMemo(() => stableKeys(tracks, (t) => t.id), [tracks]);
  const items = useMemo(() => tracks.map((track, index) => ({ track, index, key: keys[index] as string })), [tracks, keys]);
  const ids = tracks.map((t) => t.id);
  return (
    <>
      <CollectionHeader
        coverId={playlist.coverId}
        title={playlist.name}
        details={`${plural(playlist.trackCount, "música", "músicas")} · ${formatDuration(playlist.duration)}`}
        tracks={tracks}
      />
      {tracks.length === 0 ? <MessageBlock text="Adicione músicas pelo menu ⋮ de qualquer música." /> : null}
      <LazyColumn.Items data={items} keyExtractor={(i) => i.key} estimatedItemSize={72}>
        {({ item }) => (
          <TrackRow
            track={item.track}
            onPress={() => play(tracks, item.index)}
            extraMenu={[
              ...(item.index > 0
                ? [{ label: "Subir", icon: "arrowUpward" as const, onClick: () => save(moved(ids, item.index, item.index - 1)) }]
                : []),
              ...(item.index < tracks.length - 1
                ? [{ label: "Descer", icon: "arrowDownward" as const, onClick: () => save(moved(ids, item.index, item.index + 1)) }]
                : []),
              {
                label: "Remover da playlist",
                icon: "delete" as const,
                onClick: () => save(ids.filter((_, i) => i !== item.index)),
              },
            ]}
          />
        )}
      </LazyColumn.Items>
    </>
  );
}

export default function PlaylistScreen() {
  const id = Number(useLocalSearchParams<{ id: string }>().id);
  const api = useApi();
  const nav = useNav();
  const { state, reload, setValue } = useLoadable(() => api.playlist(id), [api, id]);
  const [dialog, setDialog] = useState<"rename" | "delete" | null>(null);
  const playlist = state.status === "ready" ? state.value : null;

  const update = async (body: { name?: string; trackIds?: number[] }) => {
    try {
      setValue(await api.updatePlaylist(id, body));
    } catch (e) {
      showMessage(errorText(e));
    }
  };

  const remove = async () => {
    setDialog(null);
    try {
      await api.deletePlaylist(id);
      showMessage("Playlist apagada.");
      nav.back();
    } catch (e) {
      showMessage(errorText(e));
    }
  };

  return (
    <DetailScreen
      title={playlist?.name ?? "Playlist"}
      actions={
        playlist ? (
          <>
            <IconButton onClick={() => setDialog("rename")}>
              <Icon source={Icons.edit} size={24} contentDescription="Renomear" />
            </IconButton>
            <IconButton onClick={() => setDialog("delete")}>
              <Icon source={Icons.delete} size={24} contentDescription="Apagar" />
            </IconButton>
          </>
        ) : undefined
      }
      overlay={
        <>
      {dialog === "rename" && playlist ? (
        <NameDialog
          title="Renomear playlist"
          initial={playlist.name}
          onDismiss={() => setDialog(null)}
          onConfirm={(name) => {
            setDialog(null);
            void update({ name });
          }}
        />
      ) : null}
      {dialog === "delete" && playlist ? (
        <AlertDialog onDismissRequest={() => setDialog(null)}>
          <AlertDialog.Title>
            <Text>{`Apagar "${playlist.name}"?`}</Text>
          </AlertDialog.Title>
          <AlertDialog.Text>
            <Text>As músicas continuam na biblioteca.</Text>
          </AlertDialog.Text>
          <AlertDialog.ConfirmButton>
            <TextButton onClick={() => void remove()}>
              <Text>Apagar</Text>
            </TextButton>
          </AlertDialog.ConfirmButton>
          <AlertDialog.DismissButton>
            <TextButton onClick={() => setDialog(null)}>
              <Text>Cancelar</Text>
            </TextButton>
          </AlertDialog.DismissButton>
        </AlertDialog>
      ) : null}
        </>
      }
    >
      <LoadState state={state} reload={reload}>
        {(p) => <PlaylistBody playlist={p} save={(trackIds) => void update({ trackIds })} />}
      </LoadState>
    </DetailScreen>
  );
}
