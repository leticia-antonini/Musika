import type { ConfigContext, ExpoConfig } from "expo/config";

/**
 * Projeto do EAS Update (expo.dev). Sem ele o app funciona, só não recebe atualizações OTA.
 * Não são segredos: o token de publicação fica no secret EXPO_TOKEN do GitHub.
 */
const EAS_PROJECT_ID = process.env.EAS_PROJECT_ID ?? "bec044d2-d54c-4f5f-bc28-b55dc612c419";
const EAS_OWNER = process.env.EAS_OWNER ?? "lucassimaog6";

/** Canal do EAS Update que o APK de release acompanha; o ota.yml publica nele a cada push na main. */
export const UPDATE_CHANNEL = "production";

export default ({ config }: ConfigContext): ExpoConfig => ({
  ...config,
  name: "Musika",
  slug: "musika",
  ...(EAS_OWNER ? { owner: EAS_OWNER } : {}),
  // O release.yml confere que a tag (vX.Y.Z) bate com esta versão.
  version: "0.9.0",
  orientation: "portrait",
  icon: "./assets/icon.png",
  scheme: "musika",
  userInterfaceStyle: "automatic",
  android: {
    // Mesmo applicationId e mesma chave do app Kotlin: o APK novo instala por cima do antigo.
    package: "dev.musika.app",
    // Precisa sempre subir junto com a versão (o Kotlin parou em 16).
    versionCode: 17,
    adaptiveIcon: {
      backgroundColor: "#1D1B20",
      foregroundImage: "./assets/android-icon-foreground.png",
      monochromeImage: "./assets/android-icon-monochrome.png",
    },
    predictiveBackGestureEnabled: true,
    permissions: ["android.permission.REQUEST_INSTALL_PACKAGES"],
  },
  runtimeVersion: { policy: "fingerprint" },
  updates: EAS_PROJECT_ID
    ? {
        url: `https://u.expo.dev/${EAS_PROJECT_ID}`,
        requestHeaders: { "expo-channel-name": UPDATE_CHANNEL },
        checkAutomatically: "ON_LOAD",
        fallbackToCacheTimeout: 0,
      }
    : { enabled: false },
  extra: {
    ...(EAS_PROJECT_ID ? { eas: { projectId: EAS_PROJECT_ID } } : {}),
    githubRepo: "leticia-antonini/Musika",
  },
  plugins: [
    "expo-router",
    "expo-secure-store",
    ["expo-audio", { enableBackgroundPlayback: true, recordAudioAndroid: false, microphonePermission: false }],
    [
      "expo-build-properties",
      {
        // Servidores self-hosted costumam rodar em HTTP na rede local (ex.: http://192.168.0.10:4533).
        android: { usesCleartextTraffic: true },
      },
    ],
    "./plugins/withReleaseSigning",
  ],
});
