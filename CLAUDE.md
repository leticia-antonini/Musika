# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Visão geral

Musika é um servidor de músicas self-hosted em duas partes, no mesmo repositório:

- `server/`: backend em **Bun + TypeScript** (Hono, `bun:sqlite`, `music-metadata`). Serve a API REST do app em `/api/v1` e o painel admin renderizado no servidor em `/admin`.
- `android/`: app Android nativo em **Kotlin + Jetpack Compose** (Material 3, Media3/ExoPlayer, Retrofit, Coil, Navigation 3).

Os textos voltados ao usuário (painel, mensagens de erro da API, app) são em português.

## Comandos

### Servidor (`cd server`)

```sh
bun install
MUSIKA_ADMIN_PASSWORD=senha-forte bun run dev   # hot reload; cria a conta admin no 1º boot
bun test                                        # todos os testes
bun test test/api.test.ts                       # um arquivo
bun test -t "playlists de uma conta"            # testes cujo nome casa com o padrão
bun run typecheck                               # tsc --noEmit
bun run lint                                    # biome check (bun run format corrige)
```

Configuração por variáveis de ambiente, todas em `server/.env.example` (pasta das músicas, pasta de dados, porta etc.). `server/docker-compose.yml` sobe a imagem publicada (`ghcr.io/leticia-antonini/musika-server`); instruções de deploy no `README.md`.

### App Android (`cd android`)

```sh
./gradlew assembleDebug                 # APK de debug
./gradlew testDebugUnitTest             # testes JVM
./gradlew testDebugUnitTest --tests 'dev.musika.app.data.ApiContractTest'
```

Precisa de JDK 17 e Android SDK com a plataforma 37.1 (Android Studio ou `ANDROID_HOME`). O build usa AGP 9 com Kotlin embutido (sem o plugin `kotlin-android`). Não há CI em PRs nem na `main`: o workflow principal (`.github/workflows/release.yml`) roda ao publicar uma release no GitHub. Ele testa o servidor, confere que o `versionName` bate com a tag, anexa o APK de release (assinado com a keystore dos secrets `ANDROID_*`, para instalar por cima; veja "Assinatura do APK" no README) à release e publica a imagem no GHCR com as tags da versão e `latest`. `gradle-cache.yml` só roda à mão, na `main`, para salvar o cache do Gradle que as releases restauram (cache de uma tag não serve para outra). Rode os testes localmente antes de abrir PRs.

## Arquitetura do servidor

- **Pastas no disco são a fonte dos arquivos; o SQLite guarda metadados e o caminho relativo.** `src/library/library.ts` (`Library`) varre `MUSIKA_LIBRARY_DIR`, lê tags com `music-metadata` e faz upsert de artistas/álbuns/faixas. A varredura completa roda no boot, a cada `MUSIKA_SCAN_INTERVAL_MINUTES` e pelo painel. Uma faixa só é relida se o tamanho ou o mtime mudou.
- **Caminhos** sempre relativos à raiz, com `/`, normalizados por `src/library/paths.ts` (`normalizeRel`/`toAbsolute` impedem sair da biblioteca). Use essas funções em qualquer código novo que receba um caminho.
- **Mover/renomear/apagar** passa por `src/library/files.ts`, que reescreve `tracks.path` no banco em vez de reindexar, preservando os ids das faixas (playlists, favoritos e histórico apontam para esses ids). Uma operação de arquivo que não passe por lá faz a próxima varredura apagar e recriar as faixas com ids novos.
- **Edição de metadados** (`Library.updateMetadata`) grava as tags no arquivo com `updateFile` do `music-metadata` quando o formato permite e marca `metadata_locked = 1`; faixas travadas têm só os campos técnicos atualizados nas varreduras.
- **Capas** são extraídas (embutidas ou `cover/folder.jpg` na pasta) para `MUSIKA_DATA_DIR/covers/<sha1>.<ext>` e referenciadas por `cover_id`.
- **Contas**: `users.role` é `admin` ou `user`. O catálogo é compartilhado; playlists, favoritos e histórico são por conta (`src/userdata.ts`, toda query filtra por `userId`). Sessões em `sessions` guardam só o SHA-256 do token; `kind = 'api'` (Bearer, app) e `kind = 'admin'` (cookie `musika_admin`, painel). O painel só aceita contas admin e usa o middleware `csrf` do Hono (checagem de Origin).
- **Banco**: `src/db/migrations.ts` é uma lista ordenada aplicada via `PRAGMA user_version`. Nunca edite uma migração existente; acrescente uma nova. `bun:sqlite` roda com `strict: true`, então os parâmetros são `$nome` no SQL e `{ nome }` no objeto.
- **Letras** (`src/library/lyrics.ts`): `.lrc` ao lado da música, com o mesmo nome (extensão sem diferenciar maiúsculas). É lido sob demanda em `GET /tracks/:id/lyrics`, sem passar pelo banco nem pela varredura. `files.ts` move e apaga o `.lrc` junto com a música, e o upload aceita `.lrc`.
- **Streaming** (`src/api/stream.ts`) responde `206` para `Range`, o que o ExoPlayer usa para seek.
- **Testes** usam `test/helpers.ts`: `setup()` cria pastas temporárias, banco `:memory:` e o app Hono, e testa via `app.request()` sem abrir porta. `makeTaggedWav()` gera WAVs com tags para servir de fixture.
- Arquivos `.tsx` do painel começam com `/** @jsxImportSource hono/jsx */` para funcionarem mesmo quando o servidor é iniciado fora de `server/`.

## Arquitetura do app

- `MusikaApplication` monta um `AppContainer` manual (sem framework de DI): `SessionStore` (DataStore com servidor + token), um único `OkHttpClient` com `AuthInterceptor`, e `MusikaRepository`. Acesse com `context.musika`.
- **O mesmo `OkHttpClient` serve API, áudio e capas**: o Retrofit, o `OkHttpDataSource` do ExoPlayer e o Coil (`SingletonImageLoader.Factory`) passam pelo interceptor que injeta `Authorization: Bearer`. Um 401 do servidor limpa a sessão e o app volta para a tela de login.
- **Reprodução**: `PlaybackService` (Media3 `MediaSessionService`) tem o ExoPlayer e cuida da notificação, da tela de bloqueio e do foco de áudio, e registra cada faixa tocada em `POST /plays`. A UI fala com ele por `PlayerConnection` (um `MediaController` exposto como `StateFlow<PlayerUiState>`), conectado em `MainActivity.onStart` e liberado em `onStop`. A posição é publicada a cada 250 ms num fluxo à parte (`PlayerConnection.position`), o que a letra sincronizada (`ui/player/LyricsView.kt`) usa para destacar a linha atual; leia-a só onde ela é mostrada (lambda de progresso, `SeekBar`, `derivedStateOf`) para não recompor telas inteiras 4 vezes por segundo.
- **UI**: Compose + Material 3 Expressive (`MaterialExpressiveTheme` com `MotionScheme.expressive()`, em `ui/theme/Theme.kt`) com cores dinâmicas. Prefira os componentes expressivos estáveis (`ButtonGroup`/`ToggleButton` conectados, `shapes = ButtonDefaults.shapes()`/`IconButtonDefaults.shapes()`, indicadores `Wavy`) e evite APIs `@ExperimentalMaterial3ExpressiveApi` (ex.: `LoadingIndicator`); rotas `@Serializable` que implementam `NavKey` (Navigation 3) em `ui/MainActivity.kt`, com uma pilha por aba da barra inferior (`ui/navigation/NavigationState.kt` e `Navigator.kt`). Listas de faixas criam um `rememberTrackListState()` por tela e o passam a cada `TrackRow`, em vez de cada linha assinar os fluxos do player e dos favoritos. Repositório, player e ações globais (adicionar à playlist, snackbar) chegam às telas via `LocalAppActions`. As telas carregam dados com `rememberLoadable { ... }` + `LoadableContent` (`ui/components/Common.kt`). As abas abrem com `ScreenHeader` (título grande + botões redondos `HeaderAction`); o mini player e a barra de navegação são cartões flutuantes (`BottomChrome` em `MainActivity`; a barra é um `Row` próprio, `BottomBar`/`BottomBarItem`, porque o `ShortNavigationBar` mostrava só o Início em alguns aparelhos) sobre um degradê, então o conteúdo rola por baixo e as listas usam o `contentPadding` recebido. O mini player e "Tocando agora" usam `ArtworkTheme` (`ui/theme/ArtworkTheme.kt`): as cores de destaque saem da capa da faixa atual (cor dominante, em cache por URI) e animam na troca de faixa.
- **Movimento**: as transições do `NavDisplay` ficam em `NavTransitions` (`ui/components/Motion.kt`): eixo X dentro de uma aba, "fade through" entre abas (o `Navigator` marca `lastWasTabSwitch`) e voltar preditivo em que a tela encolhe. A capa do álbum é um shared element (`Modifier.sharedCover`, `CoverTransition` na `AlbumRoute`); a chave inclui a tela de origem para capas iguais em abas diferentes não casarem. "Tocando agora" é uma folha (`ui/player/PlayerSheet.kt`) dirigida pelo dedo: arrastar para baixo fecha, puxar o mini player abre, e o voltar preditivo a encolhe. Listas que mudam usam `Modifier.animateItem()`; para itens que podem repetir (fila, playlist) use `stableKeys`.

## Contrato da API

`server/src/api/routes.ts` e `android/app/src/main/java/dev/musika/app/data/api/` (`Models.kt`, `MusikaApi.kt`) precisam andar juntos: uma mudança de endpoint ou de DTO altera os dois lados no mesmo PR, ou vira uma nova versão (`/api/v2`). Os DTOs do servidor são camelCase e planos (ex.: `artistName`, `albumTitle` dentro da faixa). `ApiContractTest` no app decodifica exemplos do JSON real do servidor.
