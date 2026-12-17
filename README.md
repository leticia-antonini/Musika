# Musika

Servidor de músicas self-hosted com painel admin e app Android.

- **Servidor** (`server/`, Bun + TypeScript): organiza as músicas em pastas, lê e edita metadados (tags gravadas no próprio arquivo), suporta várias contas e expõe uma API REST com streaming (HTTP Range). Integra a biblioteca deemix no próprio processo para adicionar downloads à biblioteca.
- **Painel admin** (`/admin`): estatísticas, varredura da biblioteca, download de músicas, álbuns e artistas buscados por nome no Deezer, upload, criação de pastas, mover/renomear/apagar, edição de metadados e gestão de contas.
- **App Android** (`android/`, Kotlin + Jetpack Compose com Material 3 Expressive, em construção): biblioteca por álbuns, artistas, músicas e pastas; busca; playlists e favoritos por conta; histórico e "mais tocadas"; mix aleatório; reprodução em segundo plano (Media3) com notificação e tela de bloqueio; fila editável; letras sincronizadas; ouvir offline; aba Baixar para admins; atualização pelo APK das releases.

## Deploy do servidor

A imagem do servidor fica em `ghcr.io/leticia-antonini/musika-server` (amd64 e arm64, então roda também em Raspberry Pi). Tags:

- a cada release: `latest`, a versão completa (ex.: `0.2.0`) e `major.minor` (ex.: `0.2`);
- a cada push na `main` que mexe no servidor: `main` (sempre o último) e `sha-<commit>`. Use `MUSIKA_VERSION=main` no `.env` para acompanhar a `main` sem esperar uma release.

1. Instale o Docker com o plugin Compose no servidor.
2. Baixe o arquivo de compose numa pasta vazia:

   ```sh
   mkdir musika && cd musika
   curl -fsSLO https://raw.githubusercontent.com/leticia-antonini/Musika/main/server/docker-compose.yml
   ```

3. Crie um `.env` ao lado dele:

   ```sh
   MUSIKA_ADMIN_PASSWORD=uma-senha-forte   # obrigatório: senha da conta admin criada no 1º boot
   # Opcionais:
   # MUSIKA_ADMIN_USERNAME=admin
   # MUSIKA_PORT=4533
   # MUSIKA_MUSIC_DIR=/caminho/para/suas/musicas   # padrão: ./music
   # MUSIKA_VERSION=0.2.0                          # fixa uma versão; padrão: latest
   # MUSIKA_SCAN_INTERVAL_MINUTES=60
   # MUSIKA_MAX_UPLOAD_MB=500
   # MUSIKA_DEEMIX_EMAIL=...                       # login Deezer; segredo do servidor
   # MUSIKA_DEEMIX_PASSWORD=...                    # senha Deezer; segredo do servidor
   # MUSIKA_DEEMIX_RECAPTCHA_TOKEN=...             # opcional, curto prazo, se login exigir reCAPTCHA
   # MUSIKA_DEEMIX_ARL=...                         # fallback opcional; também é segredo
   # MUSIKA_DOWNLOADER_MAX_CONCURRENT=1
   # MUSIKA_TRUST_PROXY=true                       # só atrás de um proxy reverso (veja abaixo)
   ```

4. Suba o servidor:

   ```sh
   docker compose up -d
   ```

5. Acesse `http://<ip-do-servidor>:4533/admin` e entre com `admin` e a senha do `.env`. Crie as contas dos usuários em **Usuários** e envie músicas em **Arquivos**, ou copie-as direto para a pasta de músicas (subpastas viram a árvore de pastas do painel). Configure `MUSIKA_DEEMIX_EMAIL` e `MUSIKA_DEEMIX_PASSWORD` (ou um `MUSIKA_DEEMIX_ARL`) para habilitar downloads no painel e na aba do app (só para contas admin).

**Atualizar:** `docker compose pull && docker compose up -d`. O banco e as capas ficam no volume `musika-data`, e as músicas na pasta montada, então nada se perde ao trocar de versão.

**Backup:** copie a pasta de músicas e o volume `musika-data` (ex.: `docker run --rm -v musika_musika-data:/data -v "$PWD":/backup alpine tar czf /backup/musika-data.tgz -C /data .`).

**Acesso fora de casa:** coloque o servidor atrás de um proxy reverso com HTTPS (Caddy, Nginx, Traefik) ou de uma VPN como Tailscale. O app aceita `http://` na rede local, mas use `https://` quando o servidor estiver exposto à internet. Atrás de um proxy, defina `MUSIKA_TRUST_PROXY=true` para o limite de tentativas de login usar o IP real de quem acessa (`X-Forwarded-For`) e o cookie do painel sair com `Secure`. Sem proxy, deixe desligado: senão qualquer cliente pode forjar o IP. O progresso das tarefas (downloads, letras, tradução, Opus etc.) chega ao app e ao painel por WebSocket (`/api/v1/events` e `/admin/events`): o proxy precisa repassar o upgrade (Caddy e Traefik fazem isso sozinhos; no Nginx, `proxy_http_version 1.1` e os cabeçalhos `Upgrade` e `Connection`). Sem isso, o app cai para uma leitura a cada poucos segundos e o painel fica sem atualizar sozinho.

### Rodando a partir do código

```sh
cd server
bun install
cp .env.example .env   # ajuste as pastas e a senha
bun run start
```

## Releases

Para lançar uma versão, crie uma release no GitHub com uma tag semver (ex.: `v0.2.0`) em **Releases → Draft a new release**. Dois workflows rodam ao mesmo tempo:

- `server.yml` roda lint, typecheck e testes do servidor e publica a imagem `ghcr.io/leticia-antonini/musika-server` com as tags `0.2.0`, `0.2` e `latest`;
- `release.yml` confere se o `versionName` em `android/app/build.gradle.kts` bate com a tag (ex.: `0.9.0` para `v0.9.0`), roda testes e lint do app e compila o APK de release com Gradle, assinado com a chave fixa do projeto, e anexa `musika-v0.2.0.apk` à release.

Fora das releases, `server.yml` também roda a cada push na `main` que mexe em `server/`: testa e publica a imagem com as tags `main` e `sha-<commit>`, sem precisar de release para atualizar o servidor. Nenhuma action roda em PRs.

Para testar o app antes de uma release, rode à mão **Actions → APK de teste → Run workflow**: ele compila o APK da branch escolhida, assinado com a chave das releases, e deixa como artefato do workflow por 14 dias. Rodado na `main`, também salva o cache do Gradle que as releases usam (o GitHub não deixa uma tag usar o cache de outra, só o da `main`). Rode de novo depois de atualizar dependências.

### Assinatura do APK

O Android só instala uma versão nova por cima da antiga se as duas forem assinadas com a mesma chave e o `versionCode` for maior. Por isso toda release é assinada com uma keystore fixa guardada nos secrets do repositório, e o `versionCode` em `android/app/build.gradle.kts` sobe a cada release junto com o `versionName`. O app nativo em Compose usa o `applicationId` `dev.musika.app` com uma chave nova (a antiga se perdeu): quem tinha o app React Native precisa desinstalar uma vez antes de instalar o novo.

Para criar a chave (uma vez só, com o `keytool` que vem com o JDK):

```sh
keytool -genkeypair -v -storetype PKCS12 -keystore musika-release.jks \
  -alias musika -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=Musika"
```

Guarde `musika-release.jks` e a senha num lugar seguro (gerenciador de senhas, backup). **Se a chave se perder, nenhum celular aceita atualizar por cima: será preciso desinstalar o app.** Nunca faça commit do `.jks`.

Cadastre quatro secrets em **Settings → Secrets and variables → Actions** (ou com o `gh`):

| Secret | Valor |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | o arquivo em base64: `base64 -w0 musika-release.jks` (Linux) ou `base64 -i musika-release.jks` (macOS) |
| `ANDROID_KEYSTORE_PASSWORD` | a senha da keystore |
| `ANDROID_KEY_ALIAS` | `musika` |
| `ANDROID_KEY_PASSWORD` | a mesma senha (keystores PKCS12 usam uma só) |

```sh
base64 -w0 musika-release.jks | gh secret set ANDROID_KEYSTORE_BASE64 -R leticia-antonini/Musika
gh secret set ANDROID_KEYSTORE_PASSWORD -R leticia-antonini/Musika   # pede a senha
gh secret set ANDROID_KEY_ALIAS -R leticia-antonini/Musika -b musika
gh secret set ANDROID_KEY_PASSWORD -R leticia-antonini/Musika        # a mesma senha
```

Sem esses secrets o workflow de release falha antes de compilar. Para gerar um APK de release assinado na sua máquina, exporte `MUSIKA_KEYSTORE_FILE`, `MUSIKA_KEYSTORE_PASSWORD`, `MUSIKA_KEY_ALIAS` e `MUSIKA_KEY_PASSWORD` antes de `./gradlew assembleRelease` (em `android/`); sem elas a release local sai assinada com a chave de debug, só para teste.

## Letras

Coloque um arquivo `.lrc` com o mesmo nome da música na mesma pasta (ex.: `Banda/Disco/01 Abertura.flac` e `Banda/Disco/01 Abertura.lrc`), copiando direto para a pasta ou enviando pelo painel em **Arquivos**. Não precisa de nova varredura. Letras com marcações de tempo (`[mm:ss.xx]`) aparecem sincronizadas no app, com a linha atual destacada, e tocar numa linha pula para aquele trecho. Arquivos sem marcações aparecem como texto corrido. Ao mover, renomear ou apagar a música pelo painel, o `.lrc` vai junto.

### Tradução

O botão **Traduzir** na letra do app mostra a tradução para português brasileiro embaixo de cada linha. Quem traduz é um modelo de linguagem no [Ollama](https://ollama.com), que pode rodar em outro computador com placa de vídeo (pela rede local ou pelo Tailscale). Além do botão, toda música tocada tem a letra traduzida em segundo plano, uma por vez, para a tradução já estar pronta na próxima vez. As que já foram tocadas antes entram nessa fila quando o servidor inicia e a cada hora, o que também pega as que ficaram para trás enquanto os computadores estavam desligados. Cada letra é traduzida uma vez só, com a letra inteira como contexto e sem repetir o refrão, e a tradução fica guardada em `MUSIKA_DATA_DIR/translations` para todas as contas, mesmo com aquele computador desligado depois. Se o `.lrc` mudar, ela é refeita. Letras que já estão em português não são traduzidas.

No computador com a placa de vídeo:

1. Instale o Ollama e baixe o modelo: `ollama pull qwen3:8b` (cerca de 5 GB; cabe em placas de 8 GB).
2. Faça o Ollama escutar no IP do Tailscale (ou da rede local), não em `0.0.0.0` exposto à internet: `OLLAMA_HOST=100.x.y.z:11434`. O Ollama não tem senha.
3. No servidor do Musika, defina `MUSIKA_OLLAMA_URL=http://100.x.y.z:11434` (e `MUSIKA_OLLAMA_MODEL`, se usar outro modelo).

Mais de um computador com placa de vídeo ajuda: liste todos separados por vírgula, como `MUSIKA_OLLAMA_URL=http://100.x.y.z:11434,http://100.a.b.c:11434`, cada um com o mesmo modelo instalado. O "Traduzir todas" manda uma letra para cada computador ao mesmo tempo, os pedidos do app vão para o que estiver livre e, se um estiver desligado, os outros continuam.

Para deixar tudo traduzido enquanto aquele computador está ligado, use **Traduzir letras** no painel (**Arquivos**, vale para a pasta aberta) ou **Ferramentas › Traduzir todas as letras** no app. Só vão para o modelo as letras que ainda não têm tradução; se todos os computadores desligarem no meio, a tarefa para e pode ser começada de novo depois, continuando de onde parou.

Com placa de vídeo, cada letra leva poucos segundos (a primeira, um pouco mais, enquanto o modelo carrega). Se o computador estiver desligado, o app avisa e só as letras já traduzidas aparecem.

## Recursos inteligentes

- **Continuar tocando**: quando a fila acaba, o app emenda músicas parecidas da biblioteca (ajuste em Reprodução).
- **Feitos para você** na tela inicial: "Seu dia" (mais ouvidas de ontem), "Sua semana" (semana passada) e mixes de humor (Animada, Calma, Melancólica, Foco, Festa, Intensa), que mudam todo dia. Qualquer um pode ser salvo como playlist.
- **Pular inteligente**: o app registra as músicas puladas nos primeiros 30 segundos, e elas aparecem menos no rádio, nos mixes e no Descobrir.
- **Descobrir** (admin): toda segunda às 5h, ou no "Gerar agora", o servidor baixa em `Descobertas/` até `MUSIKA_DISCOVER_COUNT` músicas novas do Deezer de artistas parecidos com os que você ouve. Essa pasta fica fora de álbuns, artistas, busca e mixes. "Gostei" baixa o álbum inteiro para a biblioteca (sem favoritar); "Não gostei" apaga na hora; o resto é apagado depois de 30 dias.
- **Lançamentos**: a tela inicial mostra álbuns e singles do último mês dos artistas que você mais ouve e que ainda não estão na biblioteca.

Humores e "parecidas" usam a análise de áudio do serviço `analyzer/` (imagem `ghcr.io/leticia-antonini/musika-analyzer`, só x86_64), que pode rodar em outro computador, como o Ollama: suba o container e aponte `MUSIKA_ANALYZER_URL` para ele (vários separados por vírgula). Sem ele, os mixes de humor somem e o "continuar tocando" usa só gênero, artista e o que você ouve junto.

## App Android

Baixe o APK da [última release](https://github.com/leticia-antonini/Musika/releases/latest), ou rode `./gradlew installDebug` em `android/` (precisa do Android SDK e do JDK 17). No primeiro acesso, informe o endereço do servidor (ex.: `192.168.0.10:4533`), usuário e senha. Contas novas são criadas pelo painel admin.

Em **Configurações** ficam tema (sistema, claro ou escuro), cores do papel de parede, limite e limpeza do cache de streaming, downloads offline só no Wi-Fi, "Guardar o que tocar" (cada música que começa a tocar vai para as baixadas, copiada do cache de streaming quando já está lá), troca de senha e a busca por atualizações. O app procura a release mais nova no GitHub ao abrir (dá para desligar), baixa o APK e abre o instalador; isso só funciona entre APKs assinados com a mesma chave (os das releases).

Contas admin também administram o servidor pelo app: **Configurações › Ferramentas** (varredura, buscar letras, organizar pastas, corrigir capas, baixar de novo em 320 e o andamento das tarefas), **Configurações › Contas** (criar, promover, trocar senha e remover contas), **Editar informações** no menu de cada música (tags, destravar, mover/renomear, apagar) e, no menu de cada pasta, enviar músicas, criar, renomear e apagar pastas.

## Downloads Deezer

O servidor usa a publicação ESM `@karlincoder/deemix` 3.13.3 (GPL-3.0-or-later) diretamente no processo Bun; não é necessário instalar um executável separado. Prefira configurar `MUSIKA_DEEMIX_EMAIL` e `MUSIKA_DEEMIX_PASSWORD` no ambiente do servidor; eles nunca são enviados ao app ou expostos pela API. Se a Deezer exigir reCAPTCHA, o login headless pode falhar; `MUSIKA_DEEMIX_RECAPTCHA_TOKEN` é uma opção temporária e o token expira. `MUSIKA_DEEMIX_ARL` continua como fallback. Trate todas essas credenciais como segredos. A publicação disponível é um build comunitário da biblioteca deemix, não o pacote oficial privado do workspace atual do upstream. Use o downloader somente para conteúdo que você tem autorização para obter e respeitando os termos aplicáveis.

No painel (`/admin/downloads`), busque pelo nome de uma música, álbum ou artista e escolha o resultado a baixar; baixar um artista traz a discografia inteira. A busca usa a API pública do Deezer (`GET /api/v1/downloads/search?q=&type=`, só para admins) e o download (`POST /api/v1/downloads` com `{ type, id, title, bitrate }`) exige as credenciais acima.

No app, a aba **Baixar** abre a página de um artista do Deezer (`GET /api/v1/downloads/artists/:id`) com as top músicas e os lançamentos separados em álbuns, EPs, singles e coletâneas. O que já existe na biblioteca é marcado pelo título (sem acentos, caixa ou sufixos como "(Deluxe Edition)").

### Pastas

Os downloads ficam em `Artista/Álbum/NN - Título.ext` (o artista é o principal do álbum; músicas avulsas também vão para a pasta do álbum delas). Para levar o que já está na biblioteca para esse formato, use **Organizar pastas** no painel (**Arquivos**, na raiz). Ele usa os metadados de cada música, mantém os ids das faixas (playlists, favoritos e histórico continuam valendo), leva o `.lrc` junto, copia a capa da pasta e apaga as pastas que ficam sem nada além da capa. Arquivos que não são música ficam onde estão. Enquanto ele roda, as varreduras esperam. A capa da pasta só é copiada quando a pasta antiga era de um álbum só.

### Capas

Na conversão para Opus a capa embutida do original vai junto para o arquivo (tag `METADATA_BLOCK_PICTURE`), além de virar o `cover.jpg` da pasta se ela não tiver. Até a 0.12.1 a capa não ia junto, e as músicas avulsas baixadas na mesma pasta ficavam todas com a capa da primeira. **Corrigir capas** (no painel, **Arquivos**, na raiz) busca no Deezer a capa dos álbuns sem capa ou com a mesma capa de outro álbum. Ela só é trocada quando o Deezer tem um álbum com o mesmo título e artista, e vira o `cover.jpg` da pasta quando a pasta é só daquele álbum. Rode depois de **Organizar pastas**.

### Opus

A imagem Docker traz um ffmpeg estático com libopus. Fora dela, instale o ffmpeg ou aponte `MUSIKA_FFMPEG_PATH`; sem ele, os downloads e a conversão ficam desligados. Não há escolha de qualidade: o deemix sempre baixa em MP3 320 e cada faixa é convertida para `.opus` a 128 kbps. Nada cai para uma qualidade menor: uma faixa sem 320 (ou uma conta sem acesso a 320) falha com o motivo, em vez de virar MP3 128. O que já está na biblioteca pode ser convertido pelo botão **Converter para Opus** no painel (**Arquivos**) e no app (menu da pasta), ou por `POST /api/v1/transcodes` com `{ path }`. A conversão troca o arquivo no lugar: o `.opus` herda as tags, a faixa mantém o id (playlists, favoritos e histórico continuam valendo), a letra `.lrc` continua associada, a capa embutida vai junto (e para `cover.jpg` na pasta, se não houver) e **o original é apagado**.

**Baixar de novo em 320** (painel, **Arquivos**, na raiz ou numa pasta) troca as músicas em menos de 300 kbps, e os Opus convertidos de um arquivo assim ou de origem desconhecida (convertidos antes da 0.12.3), pela mesma faixa do Deezer em MP3 320 convertida para Opus. A faixa é achada pelo ISRC gravado no arquivo ou por artista, título e duração. O que não está no Deezer fica como está. O arquivo é trocado no lugar: a faixa mantém o id e a letra, e metadados editados no painel continuam valendo; os demais passam a ser os do Deezer. Precisa das credenciais do Deezer, de uma conta com acesso a 320, e do ffmpeg.

### Letras do LRCLIB

Depois de cada download, o servidor busca no [LRCLIB](https://lrclib.net) a letra das faixas que vieram sem `.lrc` do Deezer e grava `<música>.lrc` ao lado do arquivo (sincronizada quando existe, senão a simples). Para o que já está na biblioteca, use **Buscar letras** no painel (**Arquivos**, vale para a pasta aberta), no app (menu da pasta, ou **Configurações › Buscar letras** para a biblioteca toda) ou `POST /api/v1/lyrics/jobs` com `{ path }`. Só músicas sem `.lrc` são consultadas. Para desligar, deixe `MUSIKA_LRCLIB_URL` vazio.

## API

Base `/api/v1`, autenticação `Authorization: Bearer <token>` obtido em `POST /auth/login`.

| Método | Rota | Descrição |
| --- | --- | --- |
| GET | `/server` | Identifica o servidor (sem auth) |
| POST | `/auth/login`, `/auth/logout` | Sessão do app |
| GET / PUT | `/me`, `/me/password` | Conta atual |
| GET | `/tracks`, `/tracks/random`, `/tracks/:id` | Faixas (`limit`, `offset`, `albumId`, `artistId`) |
| GET | `/tracks/:id/stream` | Áudio, com suporte a `Range` |
| GET | `/tracks/:id/lyrics` | Letra do `.lrc` da música (`{ synced, lines: [{ timeMs, text }] }`), 404 se não houver |
| POST | `/tracks/:id/lyrics/translation` | Tradução da letra para pt-BR pelo Ollama (`{ sourceLanguage, sameLanguage, lines }`), 503 sem Ollama ou com ele fora do ar |
| GET | `/albums`, `/albums/recent`, `/albums/:id` | Álbuns (detalhe inclui faixas) |
| GET | `/artists`, `/artists/:id` | Artistas (detalhe inclui álbuns e faixas) |
| GET | `/search?q=` | Busca em faixas, álbuns e artistas |
| GET | `/folders?path=` | Navegação pela árvore de pastas |
| GET | `/covers/:coverId` | Capa |
| GET / POST / PATCH / DELETE | `/playlists`, `/playlists/:id`, `POST /playlists/:id/tracks` | Playlists da conta |
| GET / PUT / DELETE | `/favorites`, `/favorites/ids`, `/favorites/:trackId` | Favoritos da conta |
| GET / POST | `/plays`, `/plays/recent`, `/plays/top` | Histórico da conta |
| GET / POST | `/downloads`, `/downloads/:id` | Fila de downloads do servidor (bitrate `128`, `320`, `flac` ou `opus`) |
| GET | `/downloads/search?q=&type=`, `/downloads/artists/:id` | Busca e página de artista no Deezer (admin) |
| GET / POST | `/transcodes`, `/transcodes/:id` | Conversão para Opus de um arquivo ou pasta (`{ path }`, admin) |
| POST | `/admin/scan` | Varredura completa (admin) |
| PUT / POST | `/admin/tracks/:id`, `/admin/tracks/:id/unlock` | Edita as tags de uma faixa ou destrava (admin) |
| POST | `/admin/files/folders`, `/admin/files/move`, `/admin/files/delete`, `/admin/files/upload` | Pastas e arquivos da biblioteca (admin) |
| GET | `/admin/stats` | Números da biblioteca (admin): músicas com e sem letra, sincronizadas, traduzidas, já em português, que faltam traduzir, sem capa, abaixo de 320 kbps e quantidade por formato |
| WebSocket | `/events` | Progresso ao vivo de todas as tarefas (admin): a 1ª mensagem traz `{ downloads, transcodes, lyrics, tasks }` e as seguintes só as listas que mudaram, cada uma inteira. O estado fica no servidor, então reconectar mostra tudo de novo |
| GET / POST | `/admin/jobs`, `/admin/jobs/:kind/:id`, `/admin/jobs/organize`, `/admin/jobs/covers`, `/admin/jobs/upgrade`, `/admin/jobs/translate` | Organizar pastas, corrigir capas, baixar de novo em 320 e traduzir todas as letras (admin) |
| GET / POST / PATCH / DELETE | `/admin/users`, `/admin/users/:id` | Contas (admin) |
