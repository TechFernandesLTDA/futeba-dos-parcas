# App Store: ficha e ASO (atualizada em 12/12/2026)

App ID `6833514168`. Versão publicada anteriormente (`READY_FOR_SALE`): `1.11.3` (build `35`). Nova versão lançada em `12/12/2026`: `1.17.0` (build `41`).

## Textos e mídia da versão `1.17.0` (build `41`)

| Campo | Arquivo | Tamanho / limite |
|---|---|---|
| Nome | `textos/nome.txt` | 17 / 30 (sem mudança) |
| Subtítulo | `textos/subtitulo.txt` | 27 / 30 |
| Palavras-chave | `textos/palavras-chave.txt` | 98 / 100 (sem repetir palavras do nome/subtítulo) |
| Texto promocional | `textos/texto-promocional.txt` | 157 / 170 |
| Descrição | `textos/descricao.txt` | 2012 / 4000 (mantém bloco Apple 3.1.2, R$ 9,90/ano) |
| Capturas iPhone 6,9" | `iphone-6-9/01..04` | 1320x2868, PNG de 24 bits com legenda |
| Prévia de vídeo iPhone 6,9" | `video/futeba-ios-886x1920.mp4` | 886x1920, H.264 30 fps, AAC 44,1 kHz estéreo, ~20 s |

Ordem das capturas: `01-criar-jogo.png`, `02-grupos.png`, `03-perfil.png`, `04-entrada.png` (legendas regeneradas em `12/12/2026` por `docs/lojas/ferramentas/gerar-imagens.mjs`).

## Capacidades e envio (`1.17.0`, build `41`)

- Capability **`APPLE_ID_AUTH` (Sign in with Apple)** ativada no Bundle ID `3Z36H3ULL2` (`com.futebadosparcas`) em `12/12/2026`, acompanhada por `com.apple.developer.applesignin` em `iosApp.entitlements` e `REVERSED_CLIENT_ID` em `Info.plist` para Google Sign-In nativo (`GIDSignIn`).
- Archive Release compilado com os IDs reais do AdMob (`ADMOB_APP_ID` e `ADMOB_BANNER_UNIT_ID`), `aps-environment=production`, `appattest-environment=production`, `associated-domains` e `com.apple.developer.applesignin=["Default"]`.
- Assinatura `futeba_sem_anuncios_anual` (R$ 9,90/ano) vinculada e ativa no grupo `22568565`.
- Metadados `pt-BR` (`subtitulo.txt`, `palavras-chave.txt`, `texto-promocional.txt`, `descricao.txt`, novidades `1.17.0`) e capturas `iphone-6-9/01..04` aplicados via App Store Connect API antes da submissão à revisão.
