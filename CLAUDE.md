# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Visão geral

Musika é um servidor de músicas self-hosted em duas partes, no mesmo repositório:

- `server/`: backend em **Bun + TypeScript** (Hono, `bun:sqlite`, `music-metadata`). Serve a API REST do app em `/api/v1` e o painel admin renderizado no servidor em `/admin`.
- `mobile/`: app Android em **React Native + Expo** (SDK 58, Expo Router, telas em Jetpack Compose pelo Expo UI, `expo-audio`, OTA pelo EAS Update). Plano da reescrita em `mobile/PLANO.md`.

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

### App (`cd mobile`)

```sh
npm install
npm run lint && npm run typecheck && npm test
npx expo export -p android --output-dir /tmp/export   # confere que o bundle JS monta (sem Android SDK)
npx expo run:android                                   # build nativo, precisa do Android SDK
```

Instale dependências com `npx expo install <pacote>` (versões do SDK); no ambiente de nuvem use `EXPO_OFFLINE=1`, porque a API do Expo é bloqueada. `android/` e `ios/` dentro de `mobile/` são gerados pelo `expo prebuild` e ficam fora do git: configure o nativo em `app.config.ts` e em plugins (`plugins/`).

### CI

Não há CI em PRs. O workflow principal (`.github/workflows/release.yml`) roda ao publicar uma release no GitHub: testa o servidor, confere que a `version` de `mobile/app.config.ts` bate com a tag, testa o app, gera o APK com `expo prebuild` + Gradle (assinado com a keystore dos secrets `ANDROID_*` pelo plugin `mobile/plugins/withReleaseSigning.js`, para instalar por cima; veja "Assinatura do APK" no README), anexa à release e publica a imagem no GHCR com as tags da versão e `latest`. Na `main`, só o `ota.yml` roda (push que mexe em `mobile/`): checa o app e publica o JS no EAS Update, canal `production`. `mobile-apk.yml` só roda à mão: APK de teste como artefato e cache do Gradle na `main` para as releases. Release: suba `version` e `android.versionCode` em `mobile/app.config.ts` (e `server/package.json`). Rode os testes localmente antes de subir.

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

## Arquitetura do app (`mobile/`)

- **Rotas** (Expo Router, `src/app/`): `_layout.tsx` restaura a sessão e usa `Stack.Protected` para escolher entre `login` e `(tabs)`. `(tabs)/_layout.tsx` usa as abas headless de `expo-router/ui` (o `TabList` é invisível); a barra é o `NavigationBar` do Compose em `ui/BottomChrome.tsx`, junto com o mini player, os avisos, "Tocando agora" e o diálogo de playlist. Cada aba é um grupo com pilha própria, e as telas internas são compartilhadas: `(tabs)/(home,library,search,playlists)/` com `unstable_settings` dizendo a tela inicial de cada grupo. Navegue com `useNav()` (`ui/nav.ts`), que abre na pilha da aba atual com hrefs qualificados (`/(tabs)/(library)/album/1`).
- **UI**: cada tela é um `Host` do Expo UI (`ThemedHost`/`Screen` em `ui/theme.tsx` e `ui/Screen.tsx`, com tema claro/escuro/sistema e Material You ou a cor fixa `BRAND_SEED`) com uma `Surface` e uma `LazyColumn`. Listas usam `LazyColumn.Items` (reciclado; estado local de um item precisa ser ligado ao id, como o menu de `TrackRow`). Diálogos vão fora da `LazyColumn` (prop `overlay` de `DetailScreen`), porque ela só compõe itens visíveis. Ícones são Material Symbols arredondados em XML (`assets/icons/`, mapa em `ui/icons.ts`); baixe novos com `node node_modules/@expo/material-symbols/bin/add-material-symbols.mjs -s rounded [--fill] -o assets/icons <nome>` e acrescente no mapa. O padding de baixo das listas vem de `useChromeHeight()` (altura medida do rodapé).
- **Movimento expressivo** (M3): tudo que anima em React Native usa as molas de `Springs` em `ui/motion.ts` (valores do `MotionScheme.expressive()`; "spatial" para posição/escala, "effects" para opacidade), nunca duração + curva. Os componentes Compose já vêm expressivos (o `Host` do Expo UI usa `MaterialExpressiveTheme`). Formas: artistas sempre `ARTIST_SHAPE` (`Shapes.Material.Cookie9Sided`), álbuns e playlists quadrados arredondados; sem divisórias (espaço ou tom de superfície).
- **Transições** (Material 3): as pilhas das abas são a pilha nativa, com a animação padrão do Android (roda fora do JS; a pilha JS com interpoladores próprios engasgava) e `fade` quando a página foi aberta por um card de álbum (`isSharedRoute` em `ui/transitions.tsx`). O "container transform" move só a capa, nunca a página: `ui/sharedCover.tsx` desenha uma cópia que voa do card (`AlbumCard` mede a capa no clique com `onGloballyPositioned`) até o cabeçalho (`CollectionHeader`) e volta no `transitionStart` de fechar, escondendo as originais com `Cover hidden`. Trocar de aba usa fade through só de opacidade (`renderFn` do `TabSlot`); evite escalar telas inteiras, que faz o Compose redesenhar a cada quadro. "Tocando agora" (`player/NowPlaying.tsx`) é uma camada React Native por cima das abas (Reanimated + gesture-handler), montada sempre que há música (invisível quando fechada, para abrir sem criar Hosts do Compose no meio da animação): a capa voa da origem (mini player ou linha tocada, via `touchOrigin()`) e o resto aparece com fade.
- **Estado**: stores pequenos (`lib/store.ts`, `useSyncExternalStore`) legíveis fora do React: sessão (`state/session.ts`, token no `expo-secure-store`; 401 volta ao login), preferências (`state/settings.ts`, JSON em `Paths.document`), favoritos, player. Telas carregam dados com `useLoadable` + `LoadState`.
- **Capas**: o `Image` do Compose e a notificação não mandam cabeçalho, então `lib/covers.ts` baixa cada capa com o token para `Paths.cache/covers/<coverId>` e devolve o `file://` (`useCover`).
- **Player** (`player/player.ts`): um `AudioPlaylist` do `expo-audio` com a fila espelhada em `playerStore`; a posição fica num store à parte (`positionStore`, 4x/s) para só a barra e a letra re-renderizarem. Aleatório e mover reordenam removendo/inserindo no player nativo sem parar a faixa atual. Cada troca de faixa registra `POST /plays` e atualiza a tela de bloqueio.
- **Atualizações** (`lib/updates.ts`): APK novo da última release do GitHub (baixa e abre o instalador) ou update OTA do EAS. `runtimeVersion` é fingerprint, ignorando a versão (`fingerprint.config.js`).
- A aba Baixar (downloader do Deezer) do app Kotlin antigo (removido em 2026-12-09) não existe no app.

## Contrato da API

`server/src/api/routes.ts` e `mobile/src/api/` (`types.ts`, `musika.ts`) precisam andar juntos: uma mudança de endpoint ou de DTO altera os dois lados no mesmo PR, ou vira uma nova versão (`/api/v2`). Os DTOs do servidor são camelCase e planos (ex.: `artistName`, `albumTitle` dentro da faixa). `mobile/src/__tests__/contract.test.ts` usa exemplos do JSON real do servidor.
