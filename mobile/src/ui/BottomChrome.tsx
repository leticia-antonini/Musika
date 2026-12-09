import {
  Column,
  Icon,
  NavigationBar,
  NavigationBarItem,
  SnackbarHost,
  type SnackbarHostRef,
  Text,
} from "@expo/ui/jetpack-compose";
import { fillMaxWidth } from "@expo/ui/jetpack-compose/modifiers";
import { useTabTrigger } from "expo-router/ui";
import { useEffect, useRef } from "react";
import { View } from "react-native";

import { useStore } from "@/lib/store";
import { MiniPlayer } from "@/player/MiniPlayer";
import { NowPlayingSheet } from "@/player/NowPlaying";
import { AddToPlaylistHost } from "@/ui/AddToPlaylistDialog";
import { chromeStore, nowPlayingStore, snackbarStore } from "@/ui/chrome";
import { type IconName, Icons } from "@/ui/icons";
import type { TabGroup } from "@/ui/nav";
import { ThemedHost } from "@/ui/theme";

const TAB_ITEMS: { name: TabGroup; label: string; icon: IconName; selected: IconName }[] = [
  { name: "(home)", label: "Início", icon: "home", selected: "homeFill" },
  { name: "(library)", label: "Biblioteca", icon: "libraryMusic", selected: "libraryMusicFill" },
  { name: "(search)", label: "Buscar", icon: "search", selected: "searchFill" },
  { name: "(playlists)", label: "Playlists", icon: "queueMusic", selected: "queueMusicFill" },
];

function TabBar() {
  // Qualquer nome serve para obter switchTab/getTrigger das abas registradas no TabList.
  const { switchTab, getTrigger } = useTabTrigger({ name: "(home)" });
  return (
    <NavigationBar modifiers={[fillMaxWidth()]}>
      {TAB_ITEMS.map((tab) => {
        const focused = getTrigger(tab.name)?.isFocused ?? false;
        return (
          <NavigationBarItem
            key={tab.name}
            selected={focused}
            // Tocar na aba atual volta para o começo dela.
            onClick={() => switchTab(tab.name, { resetOnFocus: focused })}
          >
            <NavigationBarItem.Icon>
              <Icon source={Icons[tab.icon]} size={24} />
            </NavigationBarItem.Icon>
            <NavigationBarItem.SelectedIcon>
              <Icon source={Icons[tab.selected]} size={24} />
            </NavigationBarItem.SelectedIcon>
            <NavigationBarItem.Label>
              <Text>{tab.label}</Text>
            </NavigationBarItem.Label>
          </NavigationBarItem>
        );
      })}
    </NavigationBar>
  );
}

function Snackbars() {
  const ref = useRef<SnackbarHostRef>(null);
  const message = useStore(snackbarStore);
  useEffect(() => {
    if (message) void ref.current?.showSnackbar({ message: message.text, duration: "short" });
  }, [message]);
  return <SnackbarHost ref={ref} modifiers={[fillMaxWidth()]} />;
}

/**
 * Rodapé flutuante das abas: avisos, mini player e barra de navegação, num `Host` só. Também
 * monta "Tocando agora" e o diálogo de playlist, que abrem em janelas próprias.
 */
export function BottomChrome() {
  const sheetOpen = useStore(nowPlayingStore);
  return (
    <View pointerEvents="box-none" style={{ position: "absolute", left: 0, right: 0, bottom: 0 }}>
      <ThemedHost
        matchContents={{ vertical: true }}
        onLayoutContent={(e) => chromeStore.set(e.nativeEvent.height)}
        style={{ width: "100%" }}
      >
        <Column modifiers={[fillMaxWidth()]}>
          <Snackbars />
          <MiniPlayer />
          <TabBar />
          {sheetOpen ? <NowPlayingSheet /> : null}
          <AddToPlaylistHost />
        </Column>
      </ThemedHost>
    </View>
  );
}
