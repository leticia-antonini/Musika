import { TabList, Tabs, TabSlot, TabTrigger } from "expo-router/ui";

import { BottomChrome } from "@/ui/BottomChrome";

/**
 * Abas com uma pilha cada (grupos do Expo Router). A barra é do Expo UI (Compose) e fica junto do
 * mini player em `BottomChrome`; o `TabList` invisível só registra as abas.
 */
export default function TabsLayout() {
  return (
    <Tabs style={{ flex: 1 }}>
      <TabSlot style={{ flex: 1 }} />
      <BottomChrome />
      <TabList style={{ display: "none" }}>
        <TabTrigger name="(home)" href="/(tabs)/(home)" />
        <TabTrigger name="(library)" href="/(tabs)/(library)/library" />
        <TabTrigger name="(search)" href="/(tabs)/(search)/search" />
        <TabTrigger name="(playlists)" href="/(tabs)/(playlists)/playlists" />
      </TabList>
    </Tabs>
  );
}
