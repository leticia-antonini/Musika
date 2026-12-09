import { Stack } from "expo-router";
import { StatusBar } from "expo-status-bar";
import { useEffect } from "react";
import { View } from "react-native";
import { GestureHandlerRootView } from "react-native-gesture-handler";
import { SafeAreaProvider } from "react-native-safe-area-context";

import { refreshFavorites } from "@/state/favorites";
import { restoreSession, useSession } from "@/state/session";
import { loadSettings } from "@/state/settings";
import { recordTouch } from "@/ui/motion";
import { useAppColors, useThemeOptions } from "@/ui/theme";

loadSettings();
void restoreSession();

export default function RootLayout() {
  const session = useSession();
  const colors = useAppColors();
  const { colorScheme } = useThemeOptions();
  const signedIn = session.status === "signedIn";
  const token = signedIn ? session.token : null;

  useEffect(() => {
    if (token) void refreshFavorites();
  }, [token]);

  return (
    <GestureHandlerRootView
      style={{ flex: 1 }}
      // Guarda onde o dedo tocou (sem roubar o toque): as transições saem desse ponto.
      onStartShouldSetResponderCapture={(e) => {
        recordTouch(e.nativeEvent.pageX, e.nativeEvent.pageY);
        return false;
      }}
    >
      <SafeAreaProvider>
        <StatusBar style={colorScheme === "dark" ? "light" : "dark"} />
        {session.status === "loading" ? (
          <View style={{ flex: 1, backgroundColor: colors.surface }} />
        ) : (
          <Stack
            screenOptions={{
              headerShown: false,
              contentStyle: { backgroundColor: colors.surface },
            }}
          >
            <Stack.Protected guard={signedIn}>
              <Stack.Screen name="(tabs)" />
            </Stack.Protected>
            <Stack.Protected guard={!signedIn}>
              <Stack.Screen name="login" />
            </Stack.Protected>
          </Stack>
        )}
      </SafeAreaProvider>
    </GestureHandlerRootView>
  );
}
