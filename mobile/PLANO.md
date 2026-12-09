# Plano: app Musika em React Native + Expo

Reescrita completa do app Android (`android/`, Kotlin + Compose) em React Native com Expo, na pasta
`mobile/`. Todas as telas são refeitas do zero, com **Expo UI** (`@expo/ui/jetpack-compose`, os
componentes reais do Jetpack Compose / Material 3) onde for possível, e o app recebe atualizações
**OTA** com o código mais recente da `main`.

O `android/` foi removido em 2026-12-09, a pedido da Leticia.

## Decisões

| Assunto | Escolha | Por quê |
| --- | --- | --- |
| SDK | Expo SDK 58 (React Native 0.88, React 19.3, nova arquitetura) | Versão atual; o Expo UI para Compose só está completo nas versões recentes. |
| Navegação | Expo Router (rotas em arquivos, `src/app/`) com abas próprias (`expo-router/ui`) e uma pilha por aba | Mantém o comportamento do app atual: a barra e o mini player ficam visíveis dentro de álbum, artista etc. |
| UI | `@expo/ui/jetpack-compose`: `Host`, `LazyColumn` + `LazyColumn.Items`, `ListItem`, `Card`, `Button`/`IconButton`/`ToggleButton`, `SingleChoiceSegmentedButtonRow`, `TextField`, `SearchBar`, `Slider`, `ModalBottomSheet`, `AlertDialog`, `DropdownMenu`, `Switch`, `RadioButton`, `LoadingIndicator`, `Snackbar`, `PullToRefreshBox`, `NavigationBar` | Componentes nativos do Material 3, com cores dinâmicas (Material You) do próprio `Host`. Cada tela é um `Host` com a árvore Compose inteira; React Native puro só onde o Expo UI não cobre. |
| Ícones | `@expo/material-symbols` (XML vetoriais renderizados pelo `Icon` do Expo UI) e alguns Material Symbols arredondados/preenchidos baixados com `add-material-symbols` para `assets/icons/` | O pacote só traz o estilo "outlined"; play, coração cheio etc. precisam do preenchido. |
| Reprodução | `expo-audio` `AudioPlaylist` com `setActiveForLockScreen` | Fila nativa (ExoPlayer), tocar em segundo plano, notificação e tela de bloqueio, cabeçalho `Authorization` por faixa. |
| Capas | Baixadas com o token (`expo-file-system`) para o cache, por `coverId`, e mostradas por `file://` | O `Image` do Expo UI e a notificação não mandam cabeçalhos; o `coverId` é o SHA-1 da imagem, então o cache nunca fica velho. Não muda nada no servidor. |
| Sessão | `expo-secure-store` (servidor + token + usuário) | Token fica cifrado no Keystore do Android. |
| Preferências | `expo-file-system` (JSON pequeno em `Paths.document`) | Tema e cores dinâmicas sobrevivem ao logout, como hoje. |
| OTA | **EAS Update** (canal `production`), publicado por um workflow a cada push na `main` que mexa em `mobile/` | É o serviço oficial do `expo-updates`; um servidor próprio exigiria implementar o protocolo e assinar manifestos no servidor Musika, e o endereço de cada servidor é diferente. O plano gratuito do Expo basta. |
| `runtimeVersion` | Política `fingerprint`, ignorando a versão do app | Um update OTA só chega a um APK com o mesmo código nativo. Mudou dependência nativa, o fingerprint muda e o update espera o próximo APK; subir só a versão não muda o fingerprint. |
| APK | Continua no `release.yml`: `expo prebuild` + `./gradlew assembleRelease`, com a mesma keystore (`ANDROID_*`) e o mesmo `applicationId` (`dev.musika.app`), `versionCode` maior que o atual (16) | Instala por cima do app Kotlin, sem desinstalar. Não usa EAS Build. |

### Fora do escopo

- **Aba "Baixar" (downloader do Deezer)**: fica de fora da reescrita. Nada do downloader é criado nem
  alterado, no app ou no servidor.
- Mudanças na API: nenhuma. O app novo usa `/api/v1` exatamente como o Kotlin. Os tipos em
  `mobile/src/api/types.ts` espelham `android/.../Models.kt` e `server/src/library/catalog.ts`; um
  teste decodifica os mesmos exemplos de JSON do `ApiContractTest`.

## Estrutura

```
mobile/
  app.config.ts            # nome, pacote, versão, expo-updates, plugins
  fingerprint.config.js    # ignora a versão no fingerprint
  plugins/withReleaseSigning.js  # assinatura da release pelos secrets ANDROID_*
  assets/icons/*.xml       # Material Symbols preenchidos/arredondados
  src/app/                 # rotas (Expo Router)
    _layout.tsx            # provedores: sessão, preferências, player, tema
    login.tsx
    (tabs)/_layout.tsx     # abas + mini player + barra (Expo UI)
    (tabs)/(home,library,search,playlists)/...  # telas compartilhadas por aba
  src/api/                 # cliente HTTP, tipos, contrato
  src/player/              # fila, AudioPlaylist, tela de bloqueio, POST /plays
  src/state/               # sessão, preferências, favoritos
  src/ui/                  # componentes (TrackRow, CoverImage, cabeçalhos, estados)
  src/lib/                 # funções puras testadas (duração, busca sem acento, versões, chaves)
```

## Telas (paridade com o app atual)

1. **Login**: endereço do servidor (confere `GET /server`), usuário, senha; erros em português;
   `deviceName` com o modelo do aparelho.
2. **Início**: "Olá, nome", atalhos para Favoritas e Configurações; destaque "Seu mix" com colagem
   de capas e botão de tocar (`GET /tracks/random`); "Adicionados recentemente" (carrossel de
   álbuns), "Tocadas recentemente" e "Mais tocadas".
3. **Biblioteca**: abas Álbuns (grade), Artistas, Músicas (com "Aleatório") e Pastas; filtro por
   texto sem diferenciar acentos; paginação de 100 em 100.
4. **Buscar**: `SearchBar` do Compose, resultados de artistas, álbuns e músicas, erro com
   "Tentar novamente".
5. **Playlists**: lista, criar, renomear, apagar (confirmação), reordenar e remover faixas.
6. **Álbum / Artista / Pasta / Favoritas**: cabeçalho com capa, "Tocar" e "Aleatório", faixas.
7. **Linha de faixa** (em todas as listas): capa, título, artista, indicador de "tocando", coração,
   menu com "Tocar a seguir", "Adicionar à fila", "Adicionar à playlist".
8. **Mini player** flutuante sobre a barra de navegação: capa, título, play/pausa, anterior,
   próxima, progresso; tocar abre "Tocando agora".
9. **Tocando agora**: `ModalBottomSheet` em tela cheia (arrastar para baixo fecha, voltar fecha):
   capa grande, título, `Slider` de posição, controles, aleatório, repetir (nenhum/todas/uma),
   favorito, informações de áudio (formato, bitrate), fila (pular, remover, mover) e letra.
10. **Letra**: `.lrc` sincronizado com a linha atual destacada e rolagem automática; tocar numa
    linha faz seek; letra sem tempo aparece como texto.
11. **Configurações**: tema (sistema/claro/escuro), cores do papel de parede (Material You) ou cor
    fixa, "Buscar atualizações" (OTA e APK), conta (usuário, servidor, sair).

Cores da capa em "Tocando agora": o `Host` aceita `seedColor`; a cor dominante da capa vira a semente
da paleta. Fica para o fim (precisa de uma lib nativa de paleta) e não bloqueia a paridade.

## Atualizações

- **OTA (código JS)**: `expo-updates` confere ao abrir o app e baixa em segundo plano; o update é
  aplicado na próxima abertura. Em Configurações, "Buscar atualizações" confere na hora e oferece
  "Reiniciar agora".
- **APK (código nativo)**: o mesmo botão consulta `releases/latest` no GitHub, baixa
  `musika-vX.apk` e abre o instalador, como o app atual.
- Workflow novo `.github/workflows/ota.yml`: `on: push` na `main` com `paths: mobile/**`, roda
  typecheck, lint e testes do `mobile/` e depois `eas update --channel production`. É a única
  action na `main`, pedida explicitamente para o OTA.

### O que precisou da Leticia (feito em 2026-12-09)

1. Criar uma conta em expo.dev e um projeto chamado `musika` (ou rodar `npx eas-cli init` em
   `mobile/`).
2. Mandar o **ID do projeto** e o **nome de usuário** do Expo (vão no `app.config.ts`, não são
   segredos).
3. Criar um token de acesso no expo.dev e salvá-lo como secret `EXPO_TOKEN` no repositório.

O projeto é `bec044d2-d54c-4f5f-bc28-b55dc612c419` (dono `lucassimaog6`) e o `EXPO_TOKEN` está nos secrets.

## Etapas

- [x] 1. Plano
- [x] 2. Projeto Expo, configuração, lint/typecheck/testes, ícones
- [x] 3. Camada de dados: cliente da API, tipos, contrato, sessão, preferências, cache de capas
- [x] 4. Login, navegação com abas, mini player e barra
- [x] 5. Player: fila, controles, tela de bloqueio, registro de plays
- [x] 6. Início, Biblioteca, Buscar
- [x] 7. Álbum, Artista, Pasta, Favoritas, Playlists, adicionar à playlist
- [x] 8. Tocando agora, fila e letra
- [x] 9. Configurações, tema, atualizações (OTA + APK)
- [x] 10. OTA na `main` (`ota.yml`) e APK do RN no `release.yml` (prebuild + assinatura)
- [x] 11. README, CLAUDE.md, revisão final
- [x] 12. `android/` (app Kotlin) removido a pedido da Leticia em 2026-12-09
- [x] 13. Transições do Material 3 (`ui/transitions.tsx`, `ui/motion.ts`): "Tocando agora" em container transform a partir da capa tocada (mini player ou linha), com arrasto para fechar; álbum/artista/playlist em container transform a partir do card; shared axis X nas pilhas (pilha JS); fade through entre abas; mini player com enter/exit.

## Limites conhecidos

- O ambiente de nuvem onde o app é escrito não baixa o SDK do Android, então aqui só rodam
  typecheck, lint e testes JS. O primeiro APK real sai do `release.yml` (ou de
  `npx expo run:android` na máquina da Leticia). Os dados de login do app antigo não migram: é
  preciso entrar de novo uma vez.
