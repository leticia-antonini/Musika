import { type HostProps, Host, useMaterialColors } from "@expo/ui/jetpack-compose";
import type { ReactNode } from "react";
import { type StyleProp, useColorScheme, type ViewStyle } from "react-native";

import { BRAND_SEED, useSettings } from "@/state/settings";

/** Esquema de cores e semente que valem para todo `Host` do app, conforme as Configurações. */
export function useThemeOptions(seedOverride?: string | null): {
  colorScheme: "light" | "dark";
  seedColor?: string;
} {
  const { themeMode, dynamicColor } = useSettings();
  const system = useColorScheme();
  const colorScheme = themeMode === "system" ? (system === "light" ? "light" : "dark") : themeMode;
  const seedColor = seedOverride ?? (dynamicColor ? undefined : BRAND_SEED);
  return seedColor ? { colorScheme, seedColor } : { colorScheme };
}

/** Paleta Material 3 do app, para pintar o que é React Native (fundo, barra de status). */
export function useAppColors(seedOverride?: string | null) {
  return useMaterialColors(useThemeOptions(seedOverride));
}

type ThemedHostProps = Omit<HostProps, "colorScheme" | "seedColor" | "children"> & {
  children: ReactNode;
  style?: StyleProp<ViewStyle>;
  /** Cor-semente específica (ex.: a cor da capa em "Tocando agora"). */
  seed?: string | null;
};

/** `Host` do Expo UI com o tema do app. Toda árvore Compose do app começa aqui. */
export function ThemedHost({ seed, children, ...props }: ThemedHostProps) {
  const theme = useThemeOptions(seed);
  return (
    <Host {...props} {...theme}>
      {children}
    </Host>
  );
}
