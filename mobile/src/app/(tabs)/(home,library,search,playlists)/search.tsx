import { DockedSearchBar, Icon, LazyColumn, LazyRow, ListItem, Text } from "@expo/ui/jetpack-compose";
import { clickable, fillMaxSize, fillMaxWidth, padding } from "@expo/ui/jetpack-compose/modifiers";
import { useEffect, useState } from "react";

import { errorText } from "@/api/client";
import type { SearchResult } from "@/api/types";
import { plural } from "@/lib/format";
import { play } from "@/player/player";
import { useApi } from "@/state/session";
import { AlbumCard } from "@/ui/AlbumCard";
import { ARTIST_SHAPE, Cover, LoadingBlock, MessageBlock, ScreenHeader, SectionTitle } from "@/ui/components";
import { Icons } from "@/ui/icons";
import { useNav } from "@/ui/nav";
import { Screen, useListPadding } from "@/ui/Screen";
import { TrackRow } from "@/ui/TrackRow";

type State =
  | { status: "idle" }
  | { status: "loading" }
  | { status: "ready"; result: SearchResult }
  | { status: "error"; message: string };

/** Busca no servidor enquanto digita (espera 300 ms parado), cancelando a anterior. */
function useSearch(query: string) {
  const api = useApi();
  const [attempt, setAttempt] = useState(0);
  const [done, setDone] = useState<{ key: string; state: State } | null>(null);
  const q = query.trim();
  const key = `${attempt}:${q}`;
  useEffect(() => {
    if (!q) return;
    const ctrl = new AbortController();
    const timer = setTimeout(() => {
      api.search(q, 20, ctrl.signal).then(
        (result) => setDone({ key, state: { status: "ready", result } }),
        (e: unknown) => ctrl.signal.aborted || setDone({ key, state: { status: "error", message: errorText(e) } }),
      );
    }, 300);
    return () => {
      clearTimeout(timer);
      ctrl.abort();
    };
  }, [api, q, key]);
  const state: State = !q ? { status: "idle" } : done?.key === key ? done.state : { status: "loading" };
  return { state, retry: () => setAttempt((n) => n + 1) };
}

function Results({ result }: { result: SearchResult }) {
  const nav = useNav();
  if (!result.tracks.length && !result.albums.length && !result.artists.length) {
    return <MessageBlock text="Nada encontrado." />;
  }
  return (
    <>
      {result.artists.length ? <SectionTitle>Artistas</SectionTitle> : null}
      {result.artists.map((a) => (
        <ListItem key={`a${a.id}`} colors={{ containerColor: "transparent" }} modifiers={[clickable(() => nav.artist(a.id))]}>
          <ListItem.LeadingContent>
            <Cover coverId={a.coverId} size={52} shape={ARTIST_SHAPE} placeholderIcon="person" />
          </ListItem.LeadingContent>
          <ListItem.HeadlineContent>
            <Text maxLines={1} overflow="ellipsis">
              {a.name}
            </Text>
          </ListItem.HeadlineContent>
          <ListItem.SupportingContent>
            <Text>{plural(a.trackCount, "música", "músicas")}</Text>
          </ListItem.SupportingContent>
        </ListItem>
      ))}
      {result.albums.length ? <SectionTitle>Álbuns</SectionTitle> : null}
      {result.albums.length ? (
        <LazyRow horizontalArrangement={{ spacedBy: 12 }} contentPadding={{ start: 16, end: 16 }}>
          <LazyRow.Items data={result.albums} keyExtractor={(a) => String(a.id)} estimatedItemSize={140}>
            {({ item }) => (
              <AlbumCard
                title={item.title}
                subtitle={item.artistName}
                coverId={item.coverId}
                size={140}
                onPress={() => nav.album(item.id)}
              />
            )}
          </LazyRow.Items>
        </LazyRow>
      ) : null}
      {result.tracks.length ? <SectionTitle>Músicas</SectionTitle> : null}
      {result.tracks.map((t, i) => (
        <TrackRow key={`t${t.id}`} track={t} onPress={() => play(result.tracks, i)} />
      ))}
    </>
  );
}

export default function SearchScreen() {
  const [query, setQuery] = useState("");
  const { state, retry } = useSearch(query);
  const listPadding = useListPadding();
  return (
    <Screen>
      <LazyColumn modifiers={[fillMaxSize()]} contentPadding={listPadding}>
        <ScreenHeader title="Buscar" />
        <DockedSearchBar onQueryChange={setQuery} modifiers={[fillMaxWidth(), padding(16, 0, 16, 8)]}>
          <DockedSearchBar.LeadingIcon>
            <Icon source={Icons.search} size={24} />
          </DockedSearchBar.LeadingIcon>
          <DockedSearchBar.Placeholder>
            <Text>Músicas, álbuns e artistas</Text>
          </DockedSearchBar.Placeholder>
        </DockedSearchBar>
        {state.status === "idle" ? (
          <MessageBlock text="Digite para buscar na sua biblioteca." />
        ) : state.status === "loading" ? (
          <LoadingBlock />
        ) : state.status === "error" ? (
          <MessageBlock text={state.message} action="Tentar novamente" onAction={retry} />
        ) : (
          <Results result={state.result} />
        )}
      </LazyColumn>
    </Screen>
  );
}
