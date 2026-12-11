# App Store: ficha e ASO (atualizada em 08/12/2026)

App ID `6833514168`. Versão publicada (`READY_FOR_SALE`): `1.11.3` (build `35`). Próxima versão preparada no repositório: `1.15.0` (build `38`).

## Textos prontos para a próxima versão (1.15.0)

| Campo | Arquivo | Tamanho / limite |
|---|---|---|
| Nome | `textos/nome.txt` | 17 / 30 (sem mudança) |
| Subtítulo | `textos/subtitulo.txt` | 27 / 30 |
| Palavras-chave | `textos/palavras-chave.txt` | 96 / 100 (sem repetir palavras do nome/subtítulo) |
| Texto promocional | `textos/texto-promocional.txt` | 148 / 170 |
| Descrição | `textos/descricao.txt` | 1613 / 4000 (mantém bloco Apple 3.1.2, R$ 9,90/ano) |
| Capturas iPhone 6,9" | `iphone-6-9/01..04` | 1320x2868, com legenda |

Ordem das capturas: 01 criar jogo, 02 grupos, 03 perfil, 04 entrada. São as capturas reais já publicadas, com legenda por cima.

## Falta fazer na próxima versão (App Store Connect)

- Aplicar `subtitulo.txt`, `palavras-chave.txt`, `texto-promocional.txt` e `descricao.txt` na versão `1.15.0` no App Store Connect (subtítulo, palavras-chave e descrição só mudam em nova versão).
- Preencher "Novidades desta versão" (`pt-BR`) no envio da `1.15.0` (a publicação atual está com `1.11.3`; o código traz as melhorias acumuladas desde `1.12.0`: layout adaptativo, acessibilidade, hardening de XP/ranking, modelos de quadras, convite único "Sem anúncios" pós-primeira vitória e paywall melhorado).
- Conferir se a assinatura `futeba_sem_anuncios_anual` (R$ 9,90/ano) segue vinculada/ativa e garantir que `ADMOB_APP_ID` / `ADMOB_BANNER_UNIT_ID` reais sejam passados ao workflow `ios-testflight.yml` / archive de produção.
- Recapturar a tela Início no iPhone (a publicada mostra o selo "Ao vivo", que saiu do app) e acrescentar ranking e presença, para chegar a 6 capturas.
- Prévia de vídeo (886x1920, 15 a 30 s): precisa de gravação do app iOS; não foi feita.
