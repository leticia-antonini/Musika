# Musika

Servidor de músicas self-hosted com painel admin e app Android nativo.

- **Servidor** (`server/`, Bun + TypeScript): organiza as músicas em pastas, lê e edita metadados (tags gravadas no próprio arquivo), suporta várias contas e expõe uma API REST com streaming (HTTP Range).
- **Painel admin** (`/admin`): estatísticas, varredura da biblioteca, upload, criação de pastas, mover/renomear/apagar, edição de metadados e gestão de contas.
- **App Android** (`android/`, Jetpack Compose): biblioteca por álbuns, artistas, músicas e pastas; busca enquanto digita; playlists e favoritos por conta; histórico e "mais tocadas"; mix aleatório; reprodução em segundo plano com controles na notificação e na tela de bloqueio; fila editável; Material You.

## Subindo o servidor

Com Docker:

```sh
MUSIKA_ADMIN_PASSWORD=uma-senha-forte docker compose up -d
```

As músicas ficam em `./music` (subpastas viram a árvore de pastas do painel). Acesse `http://<host>:4533/admin` e entre com `admin` e a senha definida acima.

Sem Docker:

```sh
cd server
bun install
cp .env.example .env   # ajuste as pastas e a senha
bun run start
```

## App Android

Abra `android/` no Android Studio, ou rode `./gradlew assembleDebug`. No primeiro acesso, informe o endereço do servidor (ex.: `192.168.0.10:4533`), usuário e senha. Contas novas são criadas pelo painel admin.

## API

Base `/api/v1`, autenticação `Authorization: Bearer <token>` obtido em `POST /auth/login`.

| Método | Rota | Descrição |
| --- | --- | --- |
| GET | `/server` | Identifica o servidor (sem auth) |
| POST | `/auth/login`, `/auth/logout` | Sessão do app |
| GET / PUT | `/me`, `/me/password` | Conta atual |
| GET | `/tracks`, `/tracks/random`, `/tracks/:id` | Faixas (`limit`, `offset`, `albumId`, `artistId`) |
| GET | `/tracks/:id/stream` | Áudio, com suporte a `Range` |
| GET | `/albums`, `/albums/recent`, `/albums/:id` | Álbuns (detalhe inclui faixas) |
| GET | `/artists`, `/artists/:id` | Artistas (detalhe inclui álbuns e faixas) |
| GET | `/search?q=` | Busca em faixas, álbuns e artistas |
| GET | `/folders?path=` | Navegação pela árvore de pastas |
| GET | `/covers/:coverId` | Capa |
| GET / POST / PATCH / DELETE | `/playlists`, `/playlists/:id`, `POST /playlists/:id/tracks` | Playlists da conta |
| GET / PUT / DELETE | `/favorites`, `/favorites/ids`, `/favorites/:trackId` | Favoritos da conta |
| POST / GET | `/plays`, `/plays/recent`, `/plays/top` | Histórico da conta |
