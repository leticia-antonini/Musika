import * as Application from "expo-application";
import Constants from "expo-constants";
import { Directory, File, Paths } from "expo-file-system";
import * as IntentLauncher from "expo-intent-launcher";
import * as Updates from "expo-updates";

import { createStore, useStore } from "@/lib/store";
import { isNewer } from "@/lib/version";

/**
 * "Buscar atualizações" das Configurações. Duas fontes:
 * - APK novo na última release do GitHub (muda o código nativo): baixa e abre o instalador.
 * - Update OTA do EAS (só o JavaScript, publicado a cada push na main): baixa e reinicia o app.
 */
export type UpdateState =
  | { kind: "idle" }
  | { kind: "checking" }
  | { kind: "upToDate" }
  | { kind: "otaReady" }
  | { kind: "downloading"; version: string; progress: number | null }
  | { kind: "apkReady"; version: string; uri: string }
  | { kind: "failed"; message: string };

export const updateStore = createStore<UpdateState>({ kind: "idle" });

const REPO = (Constants.expoConfig?.extra?.githubRepo as string | undefined) ?? "leticia-antonini/Musika";

/** Versão do APK instalado (a do app.config.ts no build). */
export const installedVersion = Application.nativeApplicationVersion ?? "0.0.0";

/** Descreve o código JS em uso: embutido no APK ou um update OTA, com a data. */
export function bundleDescription(): string {
  if (!Updates.isEnabled) return "Atualizações OTA desligadas neste build";
  if (Updates.isEmbeddedLaunch || !Updates.createdAt) return "Código embutido no APK";
  return `Update OTA de ${Updates.createdAt.toLocaleString("pt-BR")}`;
}

type GithubAsset = { name: string; browser_download_url: string; size: number };
type GithubRelease = { tag_name: string; assets: GithubAsset[] };

/** O release.yml anexa `musika-vX.Y.Z.apk`; qualquer .apk serve como reserva. */
export function pickApk(release: GithubRelease): GithubAsset | undefined {
  const exact = `musika-${release.tag_name}.apk`.toLowerCase();
  return (
    release.assets.find((a) => a.name.toLowerCase() === exact) ??
    release.assets.find((a) => a.name.toLowerCase().endsWith(".apk"))
  );
}

async function latestRelease(): Promise<GithubRelease | null> {
  const res = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`, {
    headers: { Accept: "application/vnd.github+json" },
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new Error(`O GitHub respondeu ${res.status}.`);
  return (await res.json()) as GithubRelease;
}

async function downloadApk(version: string, asset: GithubAsset) {
  updateStore.set({ kind: "downloading", version, progress: 0 });
  const dir = new Directory(Paths.cache, "apk");
  if (dir.exists) dir.delete();
  dir.create({ intermediates: true });
  const file = await File.downloadFileAsync(asset.browser_download_url, new File(dir, asset.name), {
    onProgress: ({ bytesWritten, totalBytes }) => {
      const total = totalBytes > 0 ? totalBytes : asset.size;
      updateStore.set({ kind: "downloading", version, progress: total > 0 ? bytesWritten / total : null });
    },
  });
  updateStore.set({ kind: "apkReady", version, uri: file.uri });
}

export async function checkForUpdates(): Promise<void> {
  const s = updateStore.get();
  if (s.kind === "checking" || s.kind === "downloading") return;
  updateStore.set({ kind: "checking" });
  try {
    const release = await latestRelease();
    if (release && isNewer(release.tag_name, installedVersion)) {
      const asset = pickApk(release);
      if (!asset) throw new Error(`A versão ${release.tag_name} ainda não tem APK.`);
      await downloadApk(release.tag_name, asset);
      return;
    }
    if (Updates.isEnabled) {
      const check = await Updates.checkForUpdateAsync();
      if (check.isAvailable) {
        const fetched = await Updates.fetchUpdateAsync();
        if (fetched.isNew) {
          updateStore.set({ kind: "otaReady" });
          return;
        }
      }
    }
    updateStore.set({ kind: "upToDate" });
  } catch (e) {
    updateStore.set({ kind: "failed", message: e instanceof Error ? e.message : "Erro desconhecido." });
  }
}

/** Abre o instalador do Android (ele sempre pede confirmação). */
export async function installApk(uri: string): Promise<void> {
  const file = new File(uri);
  await IntentLauncher.startActivityAsync("android.intent.action.VIEW", {
    data: file.contentUri,
    type: "application/vnd.android.package-archive",
    flags: 1, // FLAG_GRANT_READ_URI_PERMISSION
  });
}

export function restartWithUpdate(): Promise<void> {
  return Updates.reloadAsync();
}

export function useUpdateState(): UpdateState {
  return useStore(updateStore);
}
