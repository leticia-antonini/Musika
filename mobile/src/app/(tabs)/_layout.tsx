import { TabList, Tabs, TabSlot, TabTrigger } from "expo-router/ui";

import { NowPlayingOverlay } from "@/player/NowPlaying";
import { BottomChrome } from "@/ui/BottomChrome";
import { SharedCoverLayer } from "@/ui/sharedCover";
import { fadeThroughTabs } from "@/ui/transitions";

/**
 * Abas com uma pilha cada (grupos do Expo Router). A barra é do Expo UI (Compose) e fica junto do
 * mini player em `BottomChrome`; o `TabList` invisível só registra as abas. Trocar de aba usa o
 * "fade through" do Material 3. Por cima de tudo ficam a capa que voa entre páginas e "Tocando agora".
 */
export default function TabsLayout() {
  return (
    <Tabs style={{ flex: 1 }}>
      <TabSlot style={{ flex: 1 }} renderFn={fadeThroughTabs} />
      <BottomChrome />
      <SharedCoverLayer />
      <NowPlayingOverlay />
      <TabList style={{ display: "none" }}>
        <TabTrigger name="(home)" href="/(tabs)/(home)" />
        <TabTrigger name="(library)" href="/(tabs)/(library)/library" />
        <TabTrigger name="(search)" href="/(tabs)/(search)/search" />
        <TabTrigger name="(playlists)" href="/(tabs)/(playlists)/playlists" />
      </TabList>
    </Tabs>
  );
}
