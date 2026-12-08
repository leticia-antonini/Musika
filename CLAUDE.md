# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Estado atual

O repositório ainda não tem código (só `README.md`). Ainda não existem comandos de build, lint ou teste. Quando o primeiro scaffold for criado, atualize este arquivo com os comandos reais (incluindo como rodar um único teste) e remova esta seção.

## Objetivo do projeto

Musika é um servidor de músicas self-hosted, composto por duas partes que vivem neste mesmo repositório:

1. **Backend + painel admin (self-hosted)**
   - Gerencia os arquivos de áudio organizados em pastas no disco. O sistema de arquivos é a fonte dos arquivos; o banco guarda metadados e referências aos caminhos.
   - Gerencia metadados das músicas (título, artista, álbum, capa, duração etc.), lendo tags dos arquivos e permitindo edição pelo painel admin.
   - Expõe uma API consumida pelo app mobile (catálogo, busca, streaming de áudio, capas).
   - Suporta múltiplas contas de usuário. Dados por usuário (playlists, favoritos, histórico) devem ser isolados por conta; o painel admin é restrito a contas com papel de administrador.

2. **App Android nativo**
   - Cliente da API do backend, com funcionalidades modernas de player (reprodução em segundo plano, controles na notificação/tela de bloqueio, fila, playlists, busca).

## Diretrizes de arquitetura

- A API é o contrato entre backend e app: mudanças na API devem ser refletidas nos dois lados no mesmo PR, ou versionadas.
- O backend deve rodar em um único host do usuário (self-hosted), então prefira dependências fáceis de implantar (ex.: um container Docker) a serviços externos gerenciados.
- Streaming de áudio deve suportar requisições HTTP Range, para permitir seek e retomada no app.
