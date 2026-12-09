import { ApiClient } from "./client";
import type {
  Album,
  AlbumDetail,
  Artist,
  ArtistDetail,
  FolderListing,
  LoginResponse,
  Lyrics,
  Playlist,
  PlaylistDetail,
  SearchResult,
  ServerInfo,
  Track,
  User,
} from "./types";

/** Contrato da API do servidor (server/src/api/routes.ts), montada em /api/v1/. */
export class MusikaApi extends ApiClient {
  server = () => this.get<ServerInfo>("server");

  login = (username: string, password: string, deviceName?: string) =>
    this.request<LoginResponse>("POST", "auth/login", { body: { username, password, deviceName } });

  logout = () => this.request<void>("POST", "auth/logout");

  me = () => this.get<User>("me");

  changePassword = (currentPassword: string, newPassword: string) =>
    this.request<{ token: string }>("PUT", "me/password", { body: { currentPassword, newPassword } });

  tracks = (q: { limit?: number; offset?: number; albumId?: number; artistId?: number } = {}) =>
    this.get<Track[]>("tracks", { limit: 100, offset: 0, ...q });

  randomTracks = (limit = 50) => this.get<Track[]>("tracks/random", { limit });

  /** 404 quando a música não tem .lrc. */
  lyrics = (id: number, signal?: AbortSignal) => this.get<Lyrics>(`tracks/${id}/lyrics`, undefined, signal);

  albums = (limit = 100, offset = 0) => this.get<Album[]>("albums", { limit, offset });
  recentAlbums = (limit = 20) => this.get<Album[]>("albums/recent", { limit });
  album = (id: number) => this.get<AlbumDetail>(`albums/${id}`);

  artists = (limit = 100, offset = 0) => this.get<Artist[]>("artists", { limit, offset });
  artist = (id: number) => this.get<ArtistDetail>(`artists/${id}`);

  search = (q: string, limit = 20, signal?: AbortSignal) => this.get<SearchResult>("search", { q, limit }, signal);

  folder = (path: string) => this.get<FolderListing>("folders", { path });

  playlists = () => this.get<Playlist[]>("playlists");
  createPlaylist = (name: string, trackIds: number[] = []) =>
    this.request<PlaylistDetail>("POST", "playlists", { body: { name, trackIds } });
  playlist = (id: number) => this.get<PlaylistDetail>(`playlists/${id}`);
  updatePlaylist = (id: number, body: { name?: string; trackIds?: number[] }) =>
    this.request<PlaylistDetail>("PATCH", `playlists/${id}`, { body });
  addToPlaylist = (id: number, trackIds: number[]) =>
    this.request<PlaylistDetail>("POST", `playlists/${id}/tracks`, { body: { trackIds } });
  deletePlaylist = (id: number) => this.request<void>("DELETE", `playlists/${id}`);

  favorites = () => this.get<Track[]>("favorites");
  favoriteIds = () => this.get<number[]>("favorites/ids");
  addFavorite = (trackId: number) => this.request<void>("PUT", `favorites/${trackId}`);
  removeFavorite = (trackId: number) => this.request<void>("DELETE", `favorites/${trackId}`);

  recordPlay = (trackId: number) => this.request<void>("POST", "plays", { body: { trackId } });
  recentlyPlayed = (limit = 20) => this.get<Track[]>("plays/recent", { limit });
  mostPlayed = (limit = 20) => this.get<Track[]>("plays/top", { limit });

  /** Endereço do áudio (com suporte a Range). Precisa de `authHeaders` ou de `?token=`. */
  streamUrl = (trackId: number) => this.url(`tracks/${trackId}/stream`);

  /** Endereço de uma capa. Precisa de `authHeaders`. */
  coverUrl = (coverId: string) => this.url(`covers/${encodeURIComponent(coverId)}`);
}
