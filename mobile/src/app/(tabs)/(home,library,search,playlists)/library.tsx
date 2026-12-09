import {
  Button,
  Icon,
  LazyColumn,
  ListItem,
  Row,
  SegmentedButton,
  SingleChoiceSegmentedButtonRow,
  Text,
} from "@expo/ui/jetpack-compose";
import { clickable, fillMaxSize, fillMaxWidth, padding, weight } from "@expo/ui/jetpack-compose/modifiers";
import { useMemo, useState } from "react";
import { useWindowDimensions } from "react-native";

import type { Album, Artist, Track } from "@/api/types";
import { plural } from "@/lib/format";
import { chunk, fetchAll } from "@/lib/paging";
import { filterByQuery, SEARCH_MIN_ITEMS } from "@/lib/search";
import { createStore, useStore } from "@/lib/store";
import { useLoadable } from "@/lib/useLoadable";
import { play } from "@/player/player";
import { useApi } from "@/state/session";
import { AlbumCard } from "@/ui/AlbumCard";
import { ARTIST_SHAPE, Cover, LoadState, MessageBlock, ScreenHeader } from "@/ui/components";
import { FilterField } from "@/ui/FilterField";
import { FolderContent } from "@/ui/FolderContent";
import { Icons } from "@/ui/icons";
import { useNav } from "@/ui/nav";
import { Screen, useListPadding } from "@/ui/Screen";
import { TrackRow } from "@/ui/TrackRow";

type LibraryTab = "albums" | "artists" | "tracks" | "folders";
const TABS: { id: LibraryTab; label: string }[] = [
  { id: "albums", label: "Álbuns" },
  { id: "artists", label: "Artistas" },
  { id: "tracks", label: "Músicas" },
  { id: "folders", label: "Pastas" },
];

/** A aba escolhida sobrevive a sair e voltar para a Biblioteca. */
const tabStore = createStore<LibraryTab>("albums");

function useFilter<T>(items: readonly T[], fields: (item: T) => (string | null | undefined)[]) {
  const [query, setQuery] = useState("");
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const filtered = useMemo(() => filterByQuery(items, query, fields), [items, query]);
  return { query, setQuery, filtered, show: items.length >= SEARCH_MIN_ITEMS };
}

function AlbumsGrid({ albums }: { albums: Album[] }) {
  const nav = useNav();
  const { width } = useWindowDimensions();
  const columns = width >= 600 ? 3 : 2;
  const cardSize = Math.floor((width - 32 - 12 * (columns - 1)) / columns);
  const { query, setQuery, filtered, show } = useFilter(albums, (a) => [a.title, a.artistName]);
  const rows = useMemo(() => chunk(filtered, columns), [filtered, columns]);
  return (
    <>
      {show ? <FilterField placeholder="Filtrar álbuns" onChange={setQuery} /> : null}
      {filtered.length === 0 ? <MessageBlock text={query ? "Nada encontrado." : "Nenhum álbum."} /> : null}
      <LazyColumn.Items data={rows} keyExtractor={(r) => r.map((a) => a.id).join("-")} estimatedItemSize={cardSize + 56}>
        {({ item }) => (
          <Row horizontalArrangement={{ spacedBy: 12 }} modifiers={[fillMaxWidth(), padding(16, 6, 16, 6)]}>
            {item.map((a) => (
              <AlbumCard
                key={a.id}
                title={a.title}
                subtitle={a.year ? `${a.artistName} · ${a.year}` : a.artistName}
                coverId={a.coverId}
                size={cardSize}
                onPress={() => nav.album(a.id)}
              />
            ))}
          </Row>
        )}
      </LazyColumn.Items>
    </>
  );
}

function ArtistsList({ artists }: { artists: Artist[] }) {
  const nav = useNav();
  const { query, setQuery, filtered, show } = useFilter(artists, (a) => [a.name]);
  return (
    <>
      {show ? <FilterField placeholder="Filtrar artistas" onChange={setQuery} /> : null}
      {filtered.length === 0 ? <MessageBlock text={query ? "Nada encontrado." : "Nenhum artista."} /> : null}
      <LazyColumn.Items data={filtered} keyExtractor={(a) => String(a.id)} estimatedItemSize={72}>
        {({ item }) => (
          <ListItem colors={{ containerColor: "transparent" }} modifiers={[clickable(() => nav.artist(item.id))]}>
            <ListItem.LeadingContent>
              <Cover coverId={item.coverId} size={52} shape={ARTIST_SHAPE} placeholderIcon="person" />
            </ListItem.LeadingContent>
            <ListItem.HeadlineContent>
              <Text maxLines={1} overflow="ellipsis">
                {item.name}
              </Text>
            </ListItem.HeadlineContent>
            <ListItem.SupportingContent>
              <Text>{`${plural(item.albumCount, "álbum", "álbuns")} · ${plural(item.trackCount, "música", "músicas")}`}</Text>
            </ListItem.SupportingContent>
          </ListItem>
        )}
      </LazyColumn.Items>
    </>
  );
}

function TracksList({ tracks }: { tracks: Track[] }) {
  const { query, setQuery, filtered, show } = useFilter(tracks, (t) => [t.title, t.artistName, t.albumTitle]);
  return (
    <>
      <Row modifiers={[fillMaxWidth(), padding(16, 4, 16, 4)]} verticalAlignment="center">
        <Text style={{ typography: "titleMedium" }} modifiers={[weight(1)]}>
          {plural(tracks.length, "música", "músicas")}
        </Text>
        <Button onClick={() => play(filtered, 0, true)} enabled={filtered.length > 0}>
          <Icon source={Icons.shuffle} size={20} />
          <Text modifiers={[padding(8, 0, 0, 0)]}>Aleatório</Text>
        </Button>
      </Row>
      {show ? <FilterField placeholder="Filtrar músicas" onChange={setQuery} /> : null}
      {filtered.length === 0 ? <MessageBlock text={query ? "Nada encontrado." : "Nenhuma música."} /> : null}
      <LazyColumn.Items data={filtered} keyExtractor={(t) => String(t.id)} estimatedItemSize={72}>
        {({ item, index }) => <TrackRow track={item} onPress={() => play(filtered, index)} />}
      </LazyColumn.Items>
    </>
  );
}

function Loaded<T>({ load, children }: { load: () => Promise<T>; children: (v: T) => React.ReactNode }) {
  const api = useApi();
  const { state, reload } = useLoadable(load, [api]);
  return (
    <LoadState state={state} reload={reload}>
      {children}
    </LoadState>
  );
}

export default function LibraryScreen() {
  const api = useApi();
  const tab = useStore(tabStore);
  const listPadding = useListPadding();
  return (
    <Screen>
      <LazyColumn modifiers={[fillMaxSize()]} contentPadding={listPadding}>
        <ScreenHeader title="Biblioteca" />
        <SingleChoiceSegmentedButtonRow modifiers={[fillMaxWidth(), padding(16, 4, 16, 8)]}>
          {TABS.map((t) => (
            <SegmentedButton key={t.id} selected={tab === t.id} onClick={() => tabStore.set(t.id)}>
              <SegmentedButton.Label>
                <Text maxLines={1}>{t.label}</Text>
              </SegmentedButton.Label>
            </SegmentedButton>
          ))}
        </SingleChoiceSegmentedButtonRow>
        {tab === "albums" ? (
          <Loaded key="albums" load={() => fetchAll((l, o) => api.albums(l, o))}>
            {(albums) => <AlbumsGrid albums={albums} />}
          </Loaded>
        ) : tab === "artists" ? (
          <Loaded key="artists" load={() => fetchAll((l, o) => api.artists(l, o))}>
            {(artists) => <ArtistsList artists={artists} />}
          </Loaded>
        ) : tab === "tracks" ? (
          <Loaded key="tracks" load={() => fetchAll((limit, offset) => api.tracks({ limit, offset }))}>
            {(tracks) => <TracksList tracks={tracks} />}
          </Loaded>
        ) : (
          <FolderContent key="folders" path="" />
        )}
      </LazyColumn>
    </Screen>
  );
}
