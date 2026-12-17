import { splitCommaAlbumArtists, splitExistingArtists } from "../library/catalog.ts";
import { snapshotPlays } from "../listening/schema.ts";
import type { DB } from "./index.ts";

/**
 * Migrações em ordem. Nunca edite uma migração já publicada: adicione uma nova no fim.
 * A versão aplicada fica em PRAGMA user_version. Uma migração é SQL ou uma função que recebe o banco.
 */
export const migrations: (string | ((db: DB) => void))[] = [
  `
  CREATE TABLE users (
    id INTEGER PRIMARY KEY,
    username TEXT NOT NULL UNIQUE COLLATE NOCASE,
    password_hash TEXT NOT NULL,
    role TEXT NOT NULL CHECK (role IN ('admin', 'user')),
    created_at INTEGER NOT NULL
  );

  CREATE TABLE sessions (
    token_hash TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK (kind IN ('api', 'admin')),
    device_name TEXT,
    created_at INTEGER NOT NULL,
    last_used_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL
  );
  CREATE INDEX sessions_user ON sessions(user_id);

  CREATE TABLE artists (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL UNIQUE COLLATE NOCASE
  );

  CREATE TABLE albums (
    id INTEGER PRIMARY KEY,
    title TEXT NOT NULL COLLATE NOCASE,
    artist_id INTEGER NOT NULL REFERENCES artists(id),
    year INTEGER,
    cover_id TEXT,
    UNIQUE (title, artist_id)
  );

  CREATE TABLE tracks (
    id INTEGER PRIMARY KEY,
    path TEXT NOT NULL UNIQUE,
    folder TEXT NOT NULL,
    title TEXT NOT NULL,
    artist_id INTEGER NOT NULL REFERENCES artists(id),
    album_id INTEGER NOT NULL REFERENCES albums(id),
    track_no INTEGER,
    disc_no INTEGER,
    year INTEGER,
    genre TEXT,
    duration REAL NOT NULL DEFAULT 0,
    bitrate INTEGER,
    mime TEXT NOT NULL,
    size INTEGER NOT NULL,
    mtime INTEGER NOT NULL,
    cover_id TEXT,
    metadata_locked INTEGER NOT NULL DEFAULT 0,
    added_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
  );
  CREATE INDEX tracks_album ON tracks(album_id);
  CREATE INDEX tracks_artist ON tracks(artist_id);
  CREATE INDEX tracks_folder ON tracks(folder);

  CREATE TABLE playlists (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
  );
  CREATE INDEX playlists_user ON playlists(user_id);

  CREATE TABLE playlist_tracks (
    playlist_id INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    PRIMARY KEY (playlist_id, position)
  );

  CREATE TABLE favorites (
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (user_id, track_id)
  );

  CREATE TABLE plays (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    played_at INTEGER NOT NULL
  );
  CREATE INDEX plays_user_time ON plays(user_id, played_at DESC);
  `,
  // Vários artistas por faixa. `tracks.artist_id` continua sendo o principal (o primeiro da lista).
  `
  CREATE TABLE track_artists (
    track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    artist_id INTEGER NOT NULL REFERENCES artists(id),
    position INTEGER NOT NULL,
    PRIMARY KEY (track_id, position)
  );
  CREATE INDEX track_artists_artist ON track_artists(artist_id, track_id);
  INSERT INTO track_artists (track_id, artist_id, position) SELECT id, artist_id, 0 FROM tracks;
  -- Força a releitura das tags na próxima varredura: arquivos com vários valores de ARTIST
  -- só tinham o primeiro guardado.
  UPDATE tracks SET mtime = 0 WHERE metadata_locked = 0;
  `,
  // Separa artistas que foram criados com o nome junto ("A/B", "A; B"), inclusive em faixas travadas.
  splitExistingArtists,
  // Álbuns com o artista "A, B" (como o deemix grava o artista do álbum quando há mais de um).
  splitCommaAlbumArtists,
  // Bitrate (kbps) do arquivo de onde um .opus foi convertido; NULL quando não se sabe (convertido antes
  // desta versão). "Baixar de novo em 320" usa para achar os Opus feitos a partir de MP3 128.
  "ALTER TABLE tracks ADD COLUMN source_bitrate INTEGER",
  // Escutas com retrato da faixa (sobrevivem à faixa sair da biblioteca) e importação do Last.fm.
  snapshotPlays,
  // Análise de áudio (serviço analyzer/, Essentia): humores, BPM, gêneros e o embedding do som.
  // Uma linha com `error` é uma análise que falhou (não é refeita sozinha, só pelo botão do painel).
  `
  CREATE TABLE track_features (
    track_id INTEGER PRIMARY KEY REFERENCES tracks(id) ON DELETE CASCADE,
    version INTEGER NOT NULL,
    bpm REAL,
    musical_key TEXT,
    loudness REAL,
    happy REAL,
    sad REAL,
    relaxed REAL,
    aggressive REAL,
    party REAL,
    acoustic REAL,
    electronic REAL,
    danceability REAL,
    instrumental REAL,
    genres TEXT,
    embedding BLOB,
    error TEXT,
    analyzed_at INTEGER NOT NULL
  );
  `,
  // Músicas puladas no começo (menos de 30 s tocando): o rádio, os humores e o Descobrir evitam.
  `
  CREATE TABLE skips (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    track_id INTEGER NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    skipped_at INTEGER NOT NULL,
    position_ms INTEGER NOT NULL DEFAULT 0
  );
  CREATE UNIQUE INDEX skips_unique ON skips(user_id, track_id, skipped_at);
  CREATE INDEX skips_user_time ON skips(user_id, skipped_at);
  `,
  // Descobrir: músicas novas do Deezer baixadas em Descobertas/ (catalog.ts esconde a pasta). "Gostei"
  // baixa o álbum; sem resposta, somem depois de 30 dias. `smart_state` guarda a última execução de
  // cada tarefa agendada (smart/scheduler.ts), para sobreviver a reinícios.
  `
  CREATE TABLE discoveries (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    deezer_track_id TEXT NOT NULL,
    deezer_album_id TEXT,
    track_id INTEGER REFERENCES tracks(id) ON DELETE SET NULL,
    title TEXT NOT NULL,
    artist TEXT NOT NULL,
    album TEXT,
    cover_url TEXT,
    reason TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('pending', 'ready', 'keeping', 'kept', 'rejected', 'expired', 'failed')),
    error TEXT,
    created_at INTEGER NOT NULL,
    expires_at INTEGER
  );
  CREATE UNIQUE INDEX discoveries_unique ON discoveries(user_id, deezer_track_id);
  CREATE INDEX discoveries_user_status ON discoveries(user_id, status);
  CREATE TABLE smart_state (key TEXT PRIMARY KEY, value INTEGER NOT NULL);
  `,
  // Lançamentos dos artistas que a conta mais ouve (smart/releases.ts), achados no Deezer.
  `
  CREATE TABLE releases (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    deezer_album_id TEXT NOT NULL,
    artist TEXT NOT NULL,
    title TEXT NOT NULL,
    cover_url TEXT,
    record_type TEXT NOT NULL,
    release_date TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('new', 'downloading', 'downloaded', 'dismissed')),
    found_at INTEGER NOT NULL
  );
  CREATE UNIQUE INDEX releases_unique ON releases(user_id, deezer_album_id);
  `,
];
