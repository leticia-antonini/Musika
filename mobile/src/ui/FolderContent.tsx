import { LazyColumn, ListItem, Text } from "@expo/ui/jetpack-compose";
import { clickable } from "@expo/ui/jetpack-compose/modifiers";
import { useMemo, useState } from "react";

import type { FolderListing, FolderRef, Track } from "@/api/types";
import { filterByQuery, SEARCH_MIN_ITEMS } from "@/lib/search";
import { useLoadable } from "@/lib/useLoadable";
import { play } from "@/player/player";
import { useApi } from "@/state/session";
import { AppIcon, LoadState, MessageBlock } from "@/ui/components";
import { FilterField } from "@/ui/FilterField";
import { useNav } from "@/ui/nav";
import { TrackRow } from "@/ui/TrackRow";

type Row = { kind: "folder"; folder: FolderRef } | { kind: "track"; track: Track; index: number };

function Listing({ listing }: { listing: FolderListing }) {
  const nav = useNav();
  const [query, setQuery] = useState("");
  const rows = useMemo<Row[]>(() => {
    const folders = filterByQuery(listing.folders, query, (f) => [f.name]);
    const tracks = filterByQuery(listing.tracks, query, (t) => [t.title, t.artistName, t.albumTitle]);
    return [
      ...folders.map((folder): Row => ({ kind: "folder", folder })),
      ...tracks.map((track): Row => ({ kind: "track", track, index: listing.tracks.indexOf(track) })),
    ];
  }, [listing, query]);
  const showFilter = listing.folders.length + listing.tracks.length >= SEARCH_MIN_ITEMS;

  return (
    <>
      {showFilter ? <FilterField placeholder="Filtrar esta pasta" onChange={setQuery} /> : null}
      {rows.length === 0 ? <MessageBlock text={query ? "Nada encontrado." : "Pasta vazia."} /> : null}
      <LazyColumn.Items
        data={rows}
        keyExtractor={(r) => (r.kind === "folder" ? `f:${r.folder.path}` : `t:${r.track.id}`)}
        estimatedItemSize={72}
      >
        {({ item }) =>
          item.kind === "folder" ? (
            <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(() => nav.folder(item.folder.path))]}>
              <ListItem.LeadingContent>
                <AppIcon name="folder" />
              </ListItem.LeadingContent>
              <ListItem.HeadlineContent>
                <Text maxLines={1} overflow="ellipsis">
                  {item.folder.name}
                </Text>
              </ListItem.HeadlineContent>
            </ListItem>
          ) : (
            <TrackRow track={item.track} onPress={() => play(listing.tracks, item.index)} />
          )
        }
      </LazyColumn.Items>
    </>
  );
}

/** Pastas e músicas de um caminho da biblioteca. Vai dentro de uma `LazyColumn`. */
export function FolderContent({ path }: { path: string }) {
  const api = useApi();
  const { state, reload } = useLoadable(() => api.folder(path), [api, path]);
  return (
    <LoadState state={state} reload={reload}>
      {(listing) => <Listing listing={listing} />}
    </LoadState>
  );
}
