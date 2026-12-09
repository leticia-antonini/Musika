// Espelham os DTOs de server/src/library/catalog.ts e server/src/userdata.ts (e os do app Kotlin,
// android/.../data/api/Models.kt). Mudou um lado, mude o outro no mesmo commit.

export type User = { id: number; username: string; role: "admin" | "user" | (string & {}); createdAt: number };

export type ServerInfo = { name: string; apiVersion: number };

export type LoginRequest = { username: string; password: string; deviceName?: string };
export type LoginResponse = { token: string; user: User };

export type Track = {
  id: number;
  title: string;
  artistId: number;
  artistName: string;
  albumId: number;
  albumTitle: string;
  albumArtistName: string;
  trackNo?: number | null;
  discNo?: number | null;
  year?: number | null;
  genre?: string | null;
  /** Segundos. */
  duration: number;
  bitrate?: number | null;
  mime: string;
  size: number;
  coverId?: string | null;
  path: string;
  folder: string;
  metadataLocked?: boolean;
};

export type Album = {
  id: number;
  title: string;
  artistId: number;
  artistName: string;
  year?: number | null;
  coverId?: string | null;
  trackCount: number;
  duration: number;
};

export type AlbumDetail = Album & { tracks: Track[] };

export type Artist = {
  id: number;
  name: string;
  albumCount: number;
  trackCount: number;
  coverId?: string | null;
};

export type ArtistDetail = Artist & { albums: Album[]; tracks: Track[] };

export type SearchResult = { tracks: Track[]; albums: Album[]; artists: Artist[] };

export type FolderRef = { name: string; path: string };
export type FolderListing = { path: string; folders: FolderRef[]; tracks: Track[] };

export type Playlist = {
  id: number;
  name: string;
  trackCount: number;
  duration: number;
  coverId?: string | null;
  createdAt: number;
  updatedAt: number;
};

export type PlaylistDetail = Playlist & { tracks: Track[] };

export type LyricLine = { timeMs: number; text: string };
/** Letra vinda de um .lrc ao lado da música (server/src/library/lyrics.ts). */
export type Lyrics = { synced: boolean; lines: LyricLine[] };
