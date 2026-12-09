import {
  type AudioPlaylist,
  type AudioPlaylistStatus,
  type AudioSource,
  createAudioPlaylist,
  requestNotificationPermissionsAsync,
  setAudioModeAsync,
} from "expo-audio";

import type { Track } from "@/api/types";
import { cachedCoverUri, loadCover } from "@/lib/covers";
import { moved, shuffled } from "@/lib/shuffle";
import { createStore, useStore } from "@/lib/store";
import { currentApi, sessionStore } from "@/state/session";
import { showMessage } from "@/ui/chrome";

export type RepeatMode = "off" | "all" | "one";

export type PlayerState = {
  queue: Track[];
  /** Posição na fila da faixa atual (-1 sem fila). */
  index: number;
  playing: boolean;
  buffering: boolean;
  /** Segundos; vem do player quando carrega, ou da faixa até lá. */
  duration: number;
  shuffle: boolean;
  repeat: RepeatMode;
  /** Ordem antes de ligar o aleatório, para voltar a ela. */
  original: Track[] | null;
};

const EMPTY: PlayerState = {
  queue: [],
  index: -1,
  playing: false,
  buffering: false,
  duration: 0,
  shuffle: false,
  repeat: "off",
  original: null,
};

export const playerStore = createStore<PlayerState>(EMPTY);

/**
 * Posição em segundos, num store à parte: muda 4 vezes por segundo, e só quem mostra a posição
 * (barra de progresso, letra) deve re-renderizar com ela.
 */
export const positionStore = createStore(0);

let playlist: AudioPlaylist | null = null;
let modeSet = false;

function source(track: Track): AudioSource {
  const api = currentApi();
  if (!api) return null;
  // O AudioPlaylist do Android ignora `headers` (o ExoPlayer da fila usa uma fonte HTTP sem eles),
  // então o token vai também na URL; o servidor aceita `?token=` só no stream.
  const uri = api.token ? `${api.streamUrl(track.id)}?token=${encodeURIComponent(api.token)}` : api.streamUrl(track.id);
  return { uri, headers: api.authHeaders, name: track.title };
}

function ensurePlaylist(): AudioPlaylist {
  if (playlist) return playlist;
  const p = createAudioPlaylist({ updateInterval: 250 });
  p.addListener("playlistStatusUpdate", onStatus);
  p.addListener("trackChanged", ({ currentIndex }) => onTrackChanged(currentIndex));
  playlist = p;
  return p;
}

async function ensureAudioMode() {
  if (modeSet) return;
  modeSet = true;
  await setAudioModeAsync({
    shouldPlayInBackground: true,
    playsInSilentMode: true,
    interruptionMode: "doNotMix",
  }).catch(() => {});
  // Android 13+: sem a permissão de notificação, os controles não aparecem na barra.
  requestNotificationPermissionsAsync().catch(() => {});
}

/**
 * Um erro deixa o ExoPlayer parado (estado IDLE) até um novo `prepare()`, que a API JS não expõe:
 * cada fila nova usa um player novo, e o erro aparece num aviso.
 */
function resetPlaylist() {
  const p = playlist;
  playlist = null;
  if (!p) return;
  try {
    p.clearLockScreenControls();
    p.destroy();
  } catch {
    // Já liberado.
  }
}

let lastError = "";

function onStatus(status: AudioPlaylistStatus) {
  const error = (status as { error?: { message?: string } | string | null }).error;
  if (error) {
    const text = typeof error === "string" ? error : (error.message ?? "erro desconhecido");
    if (text !== lastError) {
      lastError = text;
      showMessage(`Não foi possível tocar: ${text}`);
    }
  }
  positionStore.set(status.currentTime);
  playerStore.set((s) => {
    const index = s.queue.length ? Math.min(Math.max(status.currentIndex, 0), s.queue.length - 1) : -1;
    const duration = status.duration > 0 ? status.duration : (s.queue[index]?.duration ?? 0);
    if (
      s.index === index &&
      s.playing === status.playing &&
      s.buffering === status.isBuffering &&
      s.duration === duration
    ) {
      return s;
    }
    return { ...s, index, playing: status.playing, buffering: status.isBuffering, duration };
  });
}

function onTrackChanged(currentIndex: number) {
  const s = playerStore.get();
  const track = s.queue[currentIndex];
  if (!track) return;
  playerStore.set({ ...s, index: currentIndex, duration: track.duration });
  positionStore.set(0);
  announce(track);
}

let lastAnnounced: { id: number; at: number } | null = null;

/** Registra o play (Mais tocadas / Tocadas recentemente) e atualiza a notificação. */
function announce(track: Track) {
  // `play()` anuncia na hora e o player nativo ainda emite "trackChanged" ao pular para a faixa
  // inicial: a mesma faixa em menos de 3 s conta uma vez só.
  const now = Date.now();
  if (lastAnnounced && lastAnnounced.id === track.id && now - lastAnnounced.at < 3000) return;
  lastAnnounced = { id: track.id, at: now };
  currentApi()
    ?.recordPlay(track.id)
    .catch(() => {});
  updateLockScreen(track);
}

function metadata(track: Track) {
  return {
    title: track.title,
    artist: track.artistName,
    albumTitle: track.albumTitle,
    artworkUrl: cachedCoverUri(track.coverId) ?? undefined,
  };
}

function updateLockScreen(track: Track) {
  const p = playlist;
  if (!p) return;
  p.updateLockScreenMetadata(metadata(track));
  if (!cachedCoverUri(track.coverId)) {
    loadCover(track.coverId).then((uri) => {
      if (uri && currentTrack()?.id === track.id) p.updateLockScreenMetadata(metadata(track));
    });
  }
}

export function currentTrack(): Track | undefined {
  const s = playerStore.get();
  return s.queue[s.index];
}

/** Troca a fila inteira e começa a tocar em `startIndex`. */
export function play(tracks: readonly Track[], startIndex = 0, shuffle = false): void {
  if (tracks.length === 0) return;
  void ensureAudioMode();
  resetPlaylist();
  lastError = "";
  const p = ensurePlaylist();
  const start = Math.min(Math.max(startIndex, 0), tracks.length - 1);
  let queue = tracks.slice();
  let index = start;
  let original: Track[] | null = null;
  if (shuffle) {
    original = queue;
    const first = queue[start] as Track;
    queue = [first, ...shuffled(queue.filter((_, i) => i !== start))];
    index = 0;
    // "Aleatório" sem faixa escolhida: começa de qualquer uma.
    if (startIndex === 0) queue = shuffled(tracks);
  }
  for (const t of queue) p.add(source(t));
  p.skipTo(index);
  p.play();
  const track = queue[index] as Track;
  playerStore.set((s) => ({
    ...s,
    queue,
    index,
    original,
    shuffle,
    playing: true,
    buffering: true,
    duration: track.duration,
  }));
  positionStore.set(0);
  p.setActiveForLockScreen(true, metadata(track), { showNextTrack: true, showPreviousTrack: true });
  announce(track);
}

export function togglePlay(): void {
  const p = playlist;
  if (!p || playerStore.get().queue.length === 0) return;
  if (playerStore.get().playing) p.pause();
  else p.play();
  playerStore.set((s) => ({ ...s, playing: !s.playing }));
}

export function next(): void {
  playlist?.next();
}

/** Volta ao começo da faixa se já passou de 3 s; senão, vai para a anterior. */
export function previous(): void {
  const p = playlist;
  if (!p) return;
  if (positionStore.get() > 3 || playerStore.get().index <= 0) void p.seekTo(0);
  else p.previous();
}

export function seekTo(seconds: number): void {
  positionStore.set(seconds);
  void playlist?.seekTo(seconds);
}

export function skipToQueueItem(index: number): void {
  playlist?.skipTo(index);
  playlist?.play();
}

/** Põe a faixa logo depois da atual. */
export function playNext(track: Track): void {
  const s = playerStore.get();
  if (s.queue.length === 0) return play([track]);
  const at = s.index + 1;
  ensurePlaylist().insert(source(track), at);
  playerStore.set({
    ...s,
    queue: [...s.queue.slice(0, at), track, ...s.queue.slice(at)],
    original: s.original ? [...s.original, track] : null,
  });
}

export function addToQueue(track: Track): void {
  const s = playerStore.get();
  if (s.queue.length === 0) return play([track]);
  ensurePlaylist().add(source(track));
  playerStore.set({
    ...s,
    queue: [...s.queue, track],
    original: s.original ? [...s.original, track] : null,
  });
}

/** Tira um item da fila (não a faixa atual). */
export function removeFromQueue(index: number): void {
  const s = playerStore.get();
  if (index === s.index || !s.queue[index]) return;
  playlist?.remove(index);
  const removed = s.queue[index];
  playerStore.set({
    ...s,
    queue: s.queue.filter((_, i) => i !== index),
    index: index < s.index ? s.index - 1 : s.index,
    original: s.original ? withoutFirst(s.original, removed) : null,
  });
}

function withoutFirst(list: Track[], item: Track | undefined): Track[] {
  const i = item ? list.indexOf(item) : -1;
  return i < 0 ? list : list.filter((_, j) => j !== i);
}

/** Move um item da fila (não a faixa atual), removendo e inserindo no player nativo. */
export function moveInQueue(from: number, to: number): void {
  const s = playerStore.get();
  const item = s.queue[from];
  if (!item || from === to || from === s.index || to < 0 || to >= s.queue.length) return;
  const p = ensurePlaylist();
  p.remove(from);
  p.insert(source(item), to);
  const queue = moved(s.queue, from, to);
  playerStore.set({ ...s, queue, index: queue.indexOf(s.queue[s.index] as Track) });
}

/**
 * Reordena a fila mantendo a faixa atual tocando: tira todas as outras do player nativo e põe de
 * volta na ordem nova, sem interromper o áudio.
 */
function reorder(queue: Track[], index: number) {
  const p = ensurePlaylist();
  const s = playerStore.get();
  for (let i = s.queue.length - 1; i >= 0; i--) if (i !== s.index) p.remove(i);
  for (let i = 0; i < index; i++) p.insert(source(queue[i] as Track), i);
  for (let i = index + 1; i < queue.length; i++) p.add(source(queue[i] as Track));
  return { queue, index };
}

export function toggleShuffle(): void {
  const s = playerStore.get();
  const current = s.queue[s.index];
  if (!current) {
    playerStore.set({ ...s, shuffle: !s.shuffle });
    return;
  }
  if (!s.shuffle) {
    const rest = shuffled(s.queue.filter((_, i) => i !== s.index));
    const r = reorder([current, ...rest], 0);
    playerStore.set({ ...playerStore.get(), ...r, shuffle: true, original: s.queue });
  } else {
    const original = s.original ?? s.queue;
    const at = Math.max(original.indexOf(current), 0);
    const r = reorder(original.includes(current) ? original : [current, ...original], at);
    playerStore.set({ ...playerStore.get(), ...r, shuffle: false, original: null });
  }
}

export function cycleRepeat(): void {
  const s = playerStore.get();
  const repeat: RepeatMode = s.repeat === "off" ? "all" : s.repeat === "all" ? "one" : "off";
  if (playlist) playlist.loop = repeat === "off" ? "none" : repeat === "all" ? "all" : "single";
  playerStore.set({ ...s, repeat });
}

export function stop(): void {
  const p = playlist;
  if (p) {
    p.clearLockScreenControls();
    p.clear();
  }
  playerStore.set({ ...EMPTY, repeat: playerStore.get().repeat });
  positionStore.set(0);
}

export function usePlayer<S>(selector: (s: PlayerState) => S): S {
  return useStore(playerStore, selector);
}

export function useCurrentTrack(): Track | undefined {
  return useStore(playerStore, (s) => s.queue[s.index]);
}

export function usePosition(): number {
  return useStore(positionStore);
}

// Saiu da conta: para de tocar (o token do áudio não vale mais).
sessionStore.subscribe(() => {
  if (sessionStore.get().status === "signedOut" && playerStore.get().queue.length) stop();
});
