import * as Device from "expo-device";
import * as SecureStore from "expo-secure-store";

import { ApiError, normalizeServerUrl } from "@/api/client";
import { MusikaApi } from "@/api/musika";
import type { User } from "@/api/types";
import { createStore, useStore } from "@/lib/store";

type SavedSession = { serverUrl: string; token: string; user: User };

export type SessionState =
  | { status: "loading" }
  | { status: "signedOut"; lastServerUrl?: string; message?: string }
  | ({ status: "signedIn"; api: MusikaApi } & SavedSession);

const KEY = "musika.session";
const LAST_SERVER_KEY = "musika.lastServer";

export const sessionStore = createStore<SessionState>({ status: "loading" });

function signedIn(saved: SavedSession): SessionState {
  const api = new MusikaApi(saved.serverUrl, saved.token, () =>
    signOutLocally("Sua sessão expirou. Entre de novo."),
  );
  return { status: "signedIn", api, ...saved };
}

/** Lê a sessão salva (servidor + token + usuário) no início do app. */
export async function restoreSession(): Promise<void> {
  try {
    const raw = await SecureStore.getItemAsync(KEY);
    const lastServerUrl = (await SecureStore.getItemAsync(LAST_SERVER_KEY)) ?? undefined;
    sessionStore.set(raw ? signedIn(JSON.parse(raw) as SavedSession) : { status: "signedOut", lastServerUrl });
  } catch {
    sessionStore.set({ status: "signedOut" });
  }
}

/** Confere o servidor e entra. Lança `ApiError`/`NetworkError` com mensagem em português. */
export async function login(serverInput: string, username: string, password: string): Promise<void> {
  const serverUrl = normalizeServerUrl(serverInput);
  const anon = new MusikaApi(serverUrl, null);
  const info = await anon.server().catch((e: unknown) => {
    throw e instanceof ApiError ? new Error("Esse endereço não parece um servidor Musika.") : e;
  });
  if (info.name !== "Musika") throw new Error("Esse endereço não parece um servidor Musika.");
  const deviceName = [Device.manufacturer, Device.modelName].filter(Boolean).join(" ") || "Android";
  const res = await anon.login(username.trim(), password, deviceName);
  const saved: SavedSession = { serverUrl, token: res.token, user: res.user };
  await SecureStore.setItemAsync(KEY, JSON.stringify(saved));
  await SecureStore.setItemAsync(LAST_SERVER_KEY, serverUrl);
  sessionStore.set(signedIn(saved));
}

/** Troca o token (depois de trocar a senha o servidor derruba as outras sessões). */
export async function replaceToken(token: string): Promise<void> {
  const s = sessionStore.get();
  if (s.status !== "signedIn") return;
  const saved: SavedSession = { serverUrl: s.serverUrl, token, user: s.user };
  await SecureStore.setItemAsync(KEY, JSON.stringify(saved));
  sessionStore.set(signedIn(saved));
}

function signOutLocally(message?: string) {
  const s = sessionStore.get();
  if (s.status !== "signedIn") return;
  SecureStore.deleteItemAsync(KEY).catch(() => {});
  sessionStore.set({ status: "signedOut", lastServerUrl: s.serverUrl, message });
}

/** Sai: avisa o servidor (sem esperar dar certo) e apaga o token. */
export async function logout(): Promise<void> {
  const s = sessionStore.get();
  if (s.status !== "signedIn") return;
  s.api.logout().catch(() => {});
  signOutLocally();
}

export function useSession(): SessionState {
  return useStore(sessionStore);
}

/** API da conta atual. Só use em telas que existem com a sessão aberta. */
export function useApi(): MusikaApi {
  const s = useSession();
  if (s.status !== "signedIn") throw new Error("Sem sessão");
  return s.api;
}

export function currentApi(): MusikaApi | null {
  const s = sessionStore.get();
  return s.status === "signedIn" ? s.api : null;
}
