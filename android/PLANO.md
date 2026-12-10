# Plano: app Musika nativo em Jetpack Compose (Material 3 Expressive)

## Contexto

O app do Musika era React Native + Expo (`Musika/mobile/`) e foi trocado por um app
Android nativo em Kotlin + Jetpack Compose com **Material 3 Expressive**, ligado ao servidor
Musika (`/api/v1`). O que ficou decidido:

- **Apagar o `mobile/` inteiro.** O app novo fica em `Musika/android/`, no mesmo repositório do `server/`.
- **Escopo:** paridade com o app RN, mais estes extras: ouvir offline (baixar sob demanda e cache
  de streaming), aba **Baixar** só para admin (endpoints `/downloads` que o servidor já tem) e
  **cor da capa** no player.
- **Visual redesenhado do zero.** Não copia o layout do RN. As telas são aprovadas por
  screenshots do emulador antes de ligar tudo.
- **Pacote e versão:** `applicationId` `dev.musika.app` com **keystore nova**. Quem tem o app
  instalado precisa desinstalar uma vez. `minSdk` 35, `targetSdk` 37.
- **Atualizações:** pelo APK das releases do GitHub. Sem OTA.
- **Entrega:** commits locais, um por etapa, sem push. Você decide quando subir.

## Stack

Parte da base do `~/Projetos/DeemixRemote`, que já compila nesta máquina (AGP 9.2.1, Kotlin
2.4.21, compileSdk 37.1, Compose BOM 2026.12.00).

| Assunto | Escolha |
| --- | --- |
| UI | Compose + `material3` 1.5.x: `MaterialExpressiveTheme`, `MotionScheme.expressive()`, `MaterialShapes` (formas que mudam), `LoadingIndicator`, `ButtonGroup`, `FloatingToolbar`, `SplitButton`, `ShortNavigationBar` / `WideNavigationRail` |
| Cores | Cores dinâmicas do papel de parede, ou uma cor fixa do Musika. No player, a cor dominante da capa (`androidx.palette` + `com.materialkolor`) |
| Navegação | Navigation 3 (`androidx.navigation3`) com uma pilha por aba, `SharedTransitionLayout` para levar a capa da lista ao player, e voltar preditivo nativo |
| Rede | OkHttp + Retrofit + `kotlinx.serialization`. Um interceptor põe o Bearer em toda requisição e manda de volta ao login quando o servidor responde 401 |
| Imagens | Coil 3 com o mesmo OkHttp, então as capas já vão com o token, sem o cache manual que o RN precisava |
| Player | Media3: `ExoPlayer` dentro de um `MediaSessionService` (notificação, tela de bloqueio, fones Bluetooth). Os dados vêm de `CacheDataSource` sobre `SimpleCache` + OkHttp |
| Offline | Media3 `DownloadManager` + `DownloadService`, num cache próprio sem despejo (o player lê downloads → cache de streaming → rede). A faixa (JSON) vai em `DownloadRequest.data`, então o índice do Media3 guarda os metadados, sem Room. Chave por servidor + id |
| Estado | ViewModel + `StateFlow`, DataStore para preferências. O token fica cifrado com AES-GCM do Android Keystore |
| DI | Um `AppContainer` manual (o app é pequeno; sem Hilt) |
| Testes | JUnit + kotlinx-coroutines-test + MockWebServer; Compose UI test só nas telas críticas |

Para servidor em LAN por `http`, o `network_security_config` permite tráfego sem TLS. Também é
preciso pedir `ACCESS_LOCAL_NETWORK` (Android 17); sem essa permissão, requisições para a LAN
ficam paradas sem erro (veja [[musika-emulator-setup]]).

## Estrutura (`Musika/android/`, um módulo `:app`, pacote `dev.musika`)

```
app/src/main/java/dev/musika/
  MusikaApp.kt, MainActivity.kt, AppContainer.kt
  data/api/        MusikaApi (Retrofit), Dtos.kt (espelha server/src/library/catalog.ts, userdata.ts, downloader.ts)
  data/session/    SessionStore (servidor + token cifrado + usuário)
  data/repo/       Catalog, Playlists, Favorites, Plays, Downloads (admin), Lyrics
  offline/         OfflineManager (DownloadManager + índice do Media3), MusikaDownloadService
  data/settings/   SettingsStore (tema, cor dinâmica, cache máx., só Wi-Fi)
  player/          PlaybackService (MediaSessionService), PlayerController (MediaController -> StateFlow), Queue
  update/          UpdateChecker (GitHub releases), instalador
  ui/theme/        MusikaTheme (MaterialExpressiveTheme, seed, paleta da capa), Shapes, Motion
  ui/components/   TrackRow, CoverArt, CollectionHeader, EmptyState/ErrorState, MiniPlayer
  ui/<tela>/       login, home, library, search, playlists, album, artist, folder, favorites,
                   nowplaying, lyrics, queue, offline, admin/downloads, settings
app/src/test/      contrato da API (JSON real do servidor), parsers, lógica da fila
```

## Etapas (cada uma termina num commit local)

### 0. Limpeza do repositório
- Apagar `mobile/` (e `.idea` antigo se for só do RN) e `.github/workflows/ota.yml`.
- `release.yml` e `mobile-apk.yml` passam a compilar `android/` com `./gradlew assembleRelease`,
  com assinatura pelos secrets `ANDROID_*` e checagem de que `versionName` == tag.
- `CLAUDE.md` e `README.md`: trocar a seção do app e a do contrato da API, que passa a ser
  `routes.ts` ↔ `android/.../Dtos.kt`. Remover EAS/OTA.
- Gerar a keystore nova com `keytool` em `~/.android/musika-release/` (fora do git), como foi
  feito no DeemixRemote. Os comandos `gh secret set` para trocar os secrets ficam para você rodar.

### 1. Esqueleto
- Projeto Gradle (`settings`, version catalog, wrapper), `MainActivity` edge-to-edge,
  `MusikaTheme` expressivo (claro, escuro, sistema, dinâmico ou cor fixa) e uma tela "Olá".
- Ver: `assembleDebug`, instalar no `Musika_Pixel` e tirar um screenshot pelo mobile-mcp.

### 2. API e sessão
- DTOs, `MusikaApi`, interceptor de auth e 401, `SessionStore`, tela de **Login** (confere
  `GET /server`, mensagens de erro em português, `deviceName` = modelo do aparelho).
- Teste de contrato com exemplos de JSON tirados de `server/test/` e respostas reais do
  servidor de dev.

### 3. Direção visual (redesenho)
- Montar com dados falsos (previews e uma build "showcase") 2 ou 3 direções para Início, Álbum e
  Tocando agora. Por exemplo: (a) navegação embaixo + mini player numa `FloatingToolbar`;
  (b) capa grande e formas `MaterialShapes` que mudam no player; (c) layout mais denso, tipo
  biblioteca.
- Tirar screenshots no emulador e **te mostrar para escolher** (AskUserQuestion com as imagens).
  As etapas seguintes seguem a direção escolhida.

### 4. Catálogo
- **Início:** saudação, "Seu mix" (`/tracks/random`), adicionados recentemente, tocadas
  recentemente e mais tocadas.
- **Biblioteca:** álbuns em grade, artistas, músicas (com aleatório) e pastas, com filtro sem
  acento e paginação de 100.
- **Busca:** `SearchBar` expressiva com resultados enquanto digita.
- Telas de **Álbum, Artista, Pasta e Favoritas**, `TrackRow` com menu (tocar a seguir, fila,
  playlist, favoritar, baixar) e estados de carregando, erro (com "Tentar novamente") e vazio.
- Ver: navegar por todas as telas no emulador contra o servidor de dev (`10.0.2.2:4533`).

### 5. Player
- `PlaybackService` + `MediaSession` (notificação e tela de bloqueio), Bearer por requisição,
  `POST /plays` a cada troca de faixa.
- Mini player e **Tocando agora**: slider, aleatório, repetir (nenhum/todas/uma), favorito,
  formato e bitrate, **fila** (pular, remover, arrastar para mover) e **letra** sincronizada
  (rolagem, toque para seek, letra sem tempo como texto).
- A capa vai da lista ao player com shared element. Cor da capa via Palette + MaterialKolor.
- Testes da lógica da fila e do parser de letra.

### 6. Playlists, favoritos e histórico
- Criar, renomear, apagar (com confirmação), adicionar faixas e reordenar ou remover faixas.
  O coração sincroniza com `/favorites/ids`.

### 7. Offline
- Baixar faixa, álbum ou playlist (`DownloadRequest` com a URL de stream e o mesmo cache).
  Guarda a faixa no índice de downloads do Media3, mostra o progresso na `TrackRow` e numa tela **Baixadas**.
- Cache de streaming com tamanho máximo configurável.
- Sem rede: Início e Biblioteca mostram só o conteúdo baixado, e o player toca do cache.
- Remover downloads, um por um ou todos.

### 8. Aba Baixar (só admin)
- Só aparece quando `user.role == "admin"`. Busca no Deezer
  (`/downloads/search?q&type=track|album|artist`), escolhe a qualidade (128, 320 ou flac),
  `POST /downloads` e lista os jobs com status, atualizando por polling enquanto algum está
  `queued` ou `downloading`.
- Trata 503 ("Configure email/senha do Deezer…") e 502.

### 9. Configurações e atualização
- Tema, cor dinâmica ou fixa, limite do cache, conta (usuário, servidor, sair com
  `/auth/logout`) e versão.
- `UpdateChecker`: compara a última release do GitHub com o `versionName`, baixa o APK e abre o
  instalador (`REQUEST_INSTALL_PACKAGES` + `FileProvider`).

### 10. Polimento e release
- Telas largas (`WideNavigationRail` a partir de `Medium`), acessibilidade (descrições e tamanho
  dos alvos de toque), R8, ícone adaptativo e tema do ícone.
- `versionCode` 1, `versionName` alinhado com o servidor. Rodar o `release.yml` localmente
  em seco: `./gradlew assembleRelease` com a keystore nova.

## Verificação (em toda etapa)

1. `cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug`.
2. Servidor de dev: `cd server && bun run dev` (credenciais em `server/data/DEV-CREDENCIAIS.txt`,
   músicas de teste em `server/music/`).
3. Emulador `Musika_Pixel` (`~/Android/Sdk/emulator/emulator -avd Musika_Pixel`):
   `adb install -r app/build/outputs/apk/debug/app-debug.apk` e
   `adb shell pm grant dev.musika.app android.permission.ACCESS_LOCAL_NETWORK`.
4. **mobile-mcp:** `mobile_launch_app` → `mobile_list_elements_on_screen` para navegar e conferir
   textos, e `mobile_take_screenshot` para ver o visual. Ao fim de cada etapa, um screenshot das
   telas novas vai para você (SendUserFile).
5. Player: tocar, pausar pela notificação, trocar de faixa, seek; conferir no servidor que
   `/plays/recent` registrou. Offline: baixar um álbum, desligar a rede do emulador
   (`adb shell svc wifi disable; svc data disable`) e tocar.
6. Servidor: rodar `bun test` só se alguma etapa mexer na API (hoje nenhuma mexe).
