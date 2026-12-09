import { File, Paths } from "expo-file-system";

import { createStore, useStore } from "@/lib/store";

export type ThemeMode = "system" | "light" | "dark";

/** Preferências do app (independentes da conta): sobrevivem ao logout. */
export type AppSettings = {
  themeMode: ThemeMode;
  /** Cores do papel de parede (Material You). Desligado, usa a cor fixa do Musika. */
  dynamicColor: boolean;
};

const DEFAULTS: AppSettings = { themeMode: "system", dynamicColor: true };

/** Cor-semente do Musika quando as cores dinâmicas estão desligadas (o roxo do ícone). */
export const BRAND_SEED = "#B69DF8";

export const settingsStore = createStore<AppSettings>(DEFAULTS);

const file = () => new File(Paths.document, "settings.json");

export function loadSettings(): void {
  try {
    const f = file();
    if (f.exists) settingsStore.set({ ...DEFAULTS, ...(JSON.parse(f.textSync()) as Partial<AppSettings>) });
  } catch {
    // arquivo corrompido: fica o padrão
  }
}

export function updateSettings(patch: Partial<AppSettings>): void {
  settingsStore.set((s) => ({ ...s, ...patch }));
  try {
    const f = file();
    if (!f.exists) f.create();
    f.write(JSON.stringify(settingsStore.get()));
  } catch {
    // sem disco: vale só nesta sessão
  }
}

export function useSettings(): AppSettings {
  return useStore(settingsStore);
}
