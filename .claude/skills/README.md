# Skills do Claude Code

Cópia de skills do repositório [android/skills](https://github.com/android/skills)
(commit `3b5552aefa4cdf0fe5996a002ff4dea7f0e14fe9`, 08/12/2026), licenciadas sob a
Apache License 2.0 (texto em `LICENSE-android-skills.txt`). Os arquivos foram copiados sem
modificações.

Skills incluídas (escolhidas pelo que o app usa: Compose, Media3, navegação, testes,
desempenho, segurança e build):

| Skill | Origem |
| --- | --- |
| adaptive | jetpack-compose/adaptive |
| jetpack-compose-performance | jetpack-compose/jetpack-compose-performance |
| edge-to-edge | system/edge-to-edge |
| media3-cast-integration | media/media3-cast-integration |
| navigation-3 | navigation/navigation-3 |
| testing-setup | testing/testing-setup |
| anr-audit-and-fix | performance/anr-audit-and-fix |
| r8-analyzer | performance/r8-analyzer |
| android-intent-security | security/android-intent-security |
| android-permissions-security | security/android-permissions-security |
| agp-9-upgrade | build-system/agp/agp-9-upgrade |
| android-cli | devtools/android-cli |

Para atualizar, copie de novo os diretórios do android/skills (ou use a Android CLI:
`android skills add <skill> --project=.`) e atualize o commit acima.
