# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Visão geral

Musika é um servidor de músicas self-hosted em duas partes (mais um serviço opcional), no mesmo repositório:

- `server/`: backend em **Bun + TypeScript** (Hono, `bun:sqlite`, `music-metadata`). Serve a API REST do app em `/api/v1` e o painel admin renderizado no servidor em `/admin`.
- `analyzer/`: serviço opcional em **Python + Essentia** (TensorFlow) que analisa o áudio: humores, BPM, tom, estilos do Discogs e o embedding do som (Discogs-EffNet, 1280 floats). Recebe o arquivo inteiro em `POST /analyze` (roda em qualquer computador) e responde JSON. Modelos baixados no build por `download-models.sh`; imagem só x86_64, publicada por `.github/workflows/analyzer.yml`.
- `android/`: app Android nativo em **Kotlin + Jetpack Compose** com Material 3 Expressive (Media3 para tocar, Retrofit/OkHttp para a API, Coil para capas, Room para o offline). Substitui o antigo app React Native (`mobile/`, removido em 2026-12-10).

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

### App (`cd android`)

```sh
./gradlew testDebugUnitTest      # testes JVM (contrato da API, fila, letra)
./gradlew lintDebug
./gradlew assembleDebug          # APK em app/build/outputs/apk/debug/
./gradlew installDebug           # instala no emulador/aparelho ligado
```

Precisa do JDK 17 e do Android SDK (`local.properties` com `sdk.dir`, fora do git). Para testar contra o servidor de dev no emulador, use `http://10.0.2.2:4533`; no Android 17 conceda `adb shell pm grant dev.musika.app android.permission.ACCESS_LOCAL_NETWORK`, senão as requisições para a rede local ficam paradas.

### CI

Não há CI em PRs. Servidor e app têm workflows separados, que rodam ao mesmo tempo numa release:

- `.github/workflows/server.yml` testa o servidor e publica a imagem no GHCR a cada push na `main` que mexe em `server/` (tags `main` e `sha-<commit>`) e a cada release (tags da versão e `latest`).
- `.github/workflows/release.yml` roda ao publicar uma release no GitHub: confere que o `versionName` de `android/app/build.gradle.kts` bate com a tag, testa e compila o APK de release com Gradle (assinado com a keystore dos secrets `ANDROID_*`, passados ao Gradle como `MUSIKA_KEYSTORE_*`; veja "Assinatura do APK" no README) e anexa à release. `android-apk.yml` só roda à mão: APK de teste como artefato e cache do Gradle na `main` para as releases. Release: suba `versionName` e `versionCode` em `android/app/build.gradle.kts` (e `server/package.json`). Rode os testes localmente antes de subir.

## Arquitetura do servidor

- **Pastas no disco são a fonte dos arquivos; o SQLite guarda metadados e o caminho relativo.** `src/library/library.ts` (`Library`) varre `MUSIKA_LIBRARY_DIR`, lê tags com `music-metadata` e faz upsert de artistas/álbuns/faixas. A varredura completa roda no boot, a cada `MUSIKA_SCAN_INTERVAL_MINUTES` e pelo painel. Uma faixa só é relida se o tamanho ou o mtime mudou.
- **Caminhos** sempre relativos à raiz, com `/`, normalizados por `src/library/paths.ts` (`normalizeRel`/`toAbsolute` impedem sair da biblioteca). Use essas funções em qualquer código novo que receba um caminho.
- **Mover/renomear/apagar** passa por `src/library/files.ts`, que reescreve `tracks.path` no banco em vez de reindexar, preservando os ids das faixas (playlists, favoritos e histórico apontam para esses ids). Uma operação de arquivo que não passe por lá faz a próxima varredura apagar e recriar as faixas com ids novos.
- **Organizar pastas** (`src/library/organize.ts`) move tudo para `Artista/Álbum/NN - Título.ext` (o mesmo formato configurado no deemix em `downloader.ts`) via `movePath`, dentro de `Library.withScanLock`: uma varredura completa no meio apagaria do banco as faixas que estão sendo movidas.
- **Baixar de novo em 320** (`src/library/upgrade.ts`) acha no Deezer (ISRC ou busca) as faixas abaixo de 300 kbps e os Opus com `tracks.source_bitrate` nulo ou baixo (a coluna guarda o bitrate do original de cada conversão), baixa em MP3 320 por `Downloader.openSession` numa pasta oculta `.musika-upgrade/` da biblioteca e troca o arquivo dentro de `Library.withScanLock`. Só o áudio muda: a capa do arquivo antigo vai no `encode` e as tags do banco (título, artistas, álbum, número) são gravadas no Opus novo, porque a versão achada pode ser de outro lançamento.
- **Pastas que só mudam nas maiúsculas** (`src/library/casefold.ts`, `mergeCaseFolders`): o deemix cria a pasta com o nome do Deezer, que varia nas maiúsculas ("Of"/"of"), e o disco do servidor diferencia. Cada download junta as pastas de artista que tocou, e o "Reagrupar álbuns" junta a biblioteca toda; fica a pasta com mais músicas, via `movePath`.
- **Reagrupar álbuns** (`src/library/regroup.ts`, só no painel) primeiro junta essas pastas e depois conserta o que o 320 fazia antes disso: numa pasta `Artista/Álbum`, as faixas (não travadas) com tags de outro álbum voltam para o álbum do nome da pasta, com o número do nome do arquivo e a capa do álbum gravados no arquivo. A lista `regroups` vai no WebSocket, mas fora de `adminTasks`, porque o enum de tipos do app não a conhece.
- **Edição de metadados** (`Library.updateMetadata`) grava as tags no arquivo com `updateFile` do `music-metadata` quando o formato permite e marca `metadata_locked = 1`; faixas travadas têm só os campos técnicos atualizados nas varreduras.
- **Capas** são extraídas (embutidas ou `cover/folder.jpg` na pasta) para `MUSIKA_DATA_DIR/covers/<sha1>.<ext>` e referenciadas por `cover_id`. A conversão para Opus embute a capa via ffmetadata (`METADATA_BLOCK_PICTURE`), porque o muxer Ogg do ffmpeg não aceita a imagem como stream. `src/library/covers.ts` ("Corrigir capas") troca pela do Deezer a capa de álbuns sem capa ou que dividem a capa com outro álbum.
- **Contas**: `users.role` é `admin` ou `user`. O catálogo é compartilhado; playlists, favoritos e histórico são por conta (`src/userdata.ts`, toda query filtra por `userId`). Sessões em `sessions` guardam só o SHA-256 do token; `kind = 'api'` (Bearer, app) e `kind = 'admin'` (cookie `musika_admin`, painel). O painel só aceita contas admin e usa o middleware `csrf` do Hono (checagem de Origin).
- **Banco**: `src/db/migrations.ts` é uma lista ordenada aplicada via `PRAGMA user_version`. Nunca edite uma migração existente; acrescente uma nova. `bun:sqlite` roda com `strict: true`, então os parâmetros são `$nome` no SQL e `{ nome }` no objeto.
- **Letras** (`src/library/lyrics.ts`): `.lrc` ao lado da música, com o mesmo nome (extensão sem diferenciar maiúsculas). `src/library/lrclib.ts` busca as que faltam no LRCLIB (fila de tarefas, como a conversão para Opus) depois de cada download e pelo botão "Buscar letras". É lido sob demanda em `GET /tracks/:id/lyrics`, sem passar pelo banco nem pela varredura. `files.ts` move e apaga o `.lrc` junto com a música, e o upload aceita `.lrc`. A tradução para pt-BR (`src/library/translate.ts`, LLM no Ollama em `MUSIKA_OLLAMA_URL`, que aceita vários computadores separados por vírgula: `LyricsTranslator.withWorker` dá a cada um uma letra por vez e deixa de lado por um minuto o que não responde; as linhas vão numeradas e o JSON estruturado exige uma tradução por número) roda quando o app pede (`POST /tracks/:id/lyrics/translation`) e, em segundo plano e uma letra por vez, para toda música tocada (`POST /plays` chama `queueTrack`; `queuePlayed` pega as já tocadas no boot e a cada hora) e fica em `MUSIKA_DATA_DIR/translations/<sha1 dos textos da letra>.json`, então não precisa acompanhar moves.
- **Progresso ao vivo** (`src/events.ts`, `src/ws.ts`): as filas (downloads, Opus, LRCLIB, organizar, capas, 320, tradução) guardam as tarefas em memória e as alteram no lugar; `JobEvents` compara as listas a cada 500 ms enquanto há alguém conectado e avisa os WebSockets `/api/v1/events` (JSON, só as listas que mudaram) e `/admin/events` (HTML dos blocos `data-live` da página, redesenhado no servidor). Uma fila nova entra em `JobEvents.fromDeps`. O WebSocket usa o `Bun.serve` direto (o Hono 5 não tem adaptador): a rota chama `upgradeWebSocket(c, start)` e o servidor vem em `c.env.server`.
- **Estatísticas** (`src/library/stats.ts`, `GET /api/v1/admin/stats` e o Painel): as letras ficam no disco, então cada pasta é listada uma vez e cada `.lrc` só é relido quando muda; a tradução conta como feita quando existe o arquivo da chave em `translations/`. "Traduzir todas" pula essas letras, então começar de novo continua de onde parou.
- **Escutas** (`src/listening/`): cada linha de `plays` guarda um retrato da faixa (título, artista principal, álbum, duração) e chaves normalizadas (`keys.ts`: sem acento, sem "feat.", sem "Remastered"), com `track_id` `ON DELETE SET NULL`: o histórico sobrevive à faixa sair, e `relinkPlays` (`matching.ts`, chamado no fim de cada varredura) religa pelas chaves. `source` é `musika` ou `lastfm`; a tradução automática (`queuePlayed`) só olha as do Musika. `stats.ts` faz as estatísticas por período (`from`/`to` em ms, `utcOffset` do aparelho para dia/hora). `lastfm.ts` (`LastfmImporter`) importa `user.getRecentTracks` com `MUSIKA_LASTFM_API_KEY`: uma fila para todas as contas (o limite é por chave), janela parada em "agora", `INSERT OR IGNORE` no índice único (conta, momento, artista, título), pula scrobbles a até 10 min de uma escuta igual do Musika e guarda `user_lastfm.last_uts` para a próxima importar só o novo. Como o Last.fm passou a cobrar o Pro pela API key, o caminho principal é `importFile` (`POST /me/lastfm/file`): o JSON exportado (lastfm.ghan.nl, as mesmas páginas de `getRecentTracks`) passa pelo mesmo `writer`, sem chave e sem mexer no `last_uts`. Tudo filtra por `user_id`.
- **Análise de áudio** (`src/library/analyze.ts`, `AudioAnalyzer`): depois de cada varredura (`Library.afterScan`) as faixas sem análise vão para o serviço `analyzer/` (`MUSIKA_ANALYZER_URL`, vários separados por vírgula, um pedido por vez cada via `WorkerPool` de `src/library/workers.ts`) e o resultado fica em `track_features` (uma linha com `error` é falha, refeita só pelo botão "Analisar áudio" do painel; `version` abaixo de `MIN_ANALYSIS_VERSION` é refeita sozinha). A lista `analysis` vai no WebSocket, fora de `adminTasks`.
- **Recursos inteligentes** (`src/smart/`): `skips.ts` (pulos do app em `skips`, `POST /skips/batch`, penalidade por faixa e artistas muito pulados), `similar.ts` (`similarTracks`: cosseno dos embeddings + BPM/energia + gênero + "ouvidas juntas" na mesma sessão, máximo 2 por artista, sem repetir a mesma música em outro arquivo; `POST /radio`), `mixes.ts` (tops de ontem/semana passada no fuso do app e humores por regra sobre `track_features`, embaralhados com semente do dia; `GET /smart/mixes`, salvar vira playlist), `discover.ts` e `releases.ts` (Deezer, abaixo) e `scheduler.ts` (tarefas semanais/diárias de hora em hora, última execução em `smart_state`, fuso do `TZ`).
- **Descobrir** (`smart/discover.ts`, só admin): baixa músicas novas em `Descobertas/` (`DISCOVERY_DIR`) via `Downloader.enqueue(target, { dir, onDone })`. Tudo nessa pasta é escondido do catálogo por `notDiscovery`/`VISIBLE_ALBUM`/`VISIBLE_ARTIST` em `library/catalog.ts` (e o rádio/mixes recebem `hidden: isDiscoveryPath`): uma consulta nova do catálogo precisa usar esses filtros. "Gostei" baixa o álbum e `remapTrack` leva playlists, favoritas, escutas e pulos para a faixa nova antes de apagar a cópia; não favorita. Linhas em `discoveries`; as `ready` expiram em 30 dias. `MUSIKA_DISCOVER_COUNT` define o tamanho da leva.
- **Lançamentos** (`smart/releases.ts`): `list` dispara a busca em segundo plano se a última passou de 7 dias (top 30 artistas de 90 dias → `artistAlbums` dos últimos 30 dias fora da biblioteca); linhas em `releases`; baixar é só admin.
- **Streaming** (`src/api/stream.ts`) responde `206` para `Range`, o que o ExoPlayer usa para seek.
- **Testes** usam `test/helpers.ts`: `setup()` cria pastas temporárias, banco `:memory:` e o app Hono, e testa via `app.request()` sem abrir porta. `makeTaggedWav()` gera WAVs com tags para servir de fixture.
- Arquivos `.tsx` do painel começam com `/** @jsxImportSource hono/jsx */` para funcionarem mesmo quando o servidor é iniciado fora de `server/`.

## Arquitetura do app (`android/`)

Em construção; o plano por etapas está em `android/PLANO.md`. Pacote `dev.musika`, um módulo `:app`, `minSdk` 35. Textos do app em português, direto no código (o app só tem esse idioma).

- `AppContainer` monta as dependências à mão (sem DI). Preferências do app em `data/settings/SettingsStore.kt` (DataStore); o limite do cache de streaming vale no próximo início, porque o `SimpleCache` é criado uma vez.
- `update/Updater.kt` consulta `releases/latest` do GitHub com um OkHttp próprio (o token do servidor nunca vai para lá) e instala o APK via FileProvider (`${applicationId}.updates`).
- `data/jobs/JobsRepository.kt` mantém as tarefas do servidor pelo WebSocket `/api/v1/events` só enquanto alguma tela observa `state` (só admin). Telas com tarefas leem dali em vez de fazer polling; ao pedir uma tarefa, use `app.jobs.put` para ela aparecer na hora e `awaitFinished` para o aviso de fim.
- Telas de administração em `ui/admin/` usam as rotas `/api/v1/admin/*` (`server/src/api/admin.ts`, só contas admin). Depois de uma mudança na biblioteca, chame `AppContainer.libraryChanged()` para as telas abertas recarregarem.

## Contrato da API

`server/src/api/routes.ts` e `android/app/src/main/java/dev/musika/data/api/` (`Dtos.kt`, `MusikaApi.kt`) precisam andar juntos: uma mudança de endpoint ou de DTO altera os dois lados no mesmo PR, ou vira uma nova versão (`/api/v2`). Os DTOs do servidor são camelCase e planos (ex.: `artistName`, `albumTitle` dentro da faixa). O teste de contrato do app (`app/src/test/.../ApiContractTest.kt`) decodifica exemplos do JSON real do servidor.
