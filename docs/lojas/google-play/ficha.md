# Google Play: ficha e ASO (atualizada em 12/12/2026)

App `com.futebadosparcas`. Preparando lançamento de produção da versão `1.52.0` (versionCode `106`, substituição da `1.49.0` build `102` em produção e `1.51.0` build `105` na interna).

| Campo | Arquivo | Tamanho / limite |
|---|---|---|
| Título | `textos/titulo.txt` | 29 / 30 |
| Descrição breve | `textos/descricao-breve.txt` | 76 / 80 |
| Descrição completa | `textos/descricao-completa.txt` | 3208 / 4000 |
| Imagem de destaque | `imagem-destaque-1024x500.png` | 1024x500, PNG de 24 bits |
| Telefone | `telefone/01..06` | 1080x1920, com legenda |
| Tablet 7" | `tablet-7/01..04` | 1080x1920, sem legenda |
| Tablet 10" | `tablet-10/01..04` | 1440x2560, sem legenda |
| Vídeo promocional | `video/futeba-play-1920x1080.mp4` | 1920x1080, 30 fps, 27,9 s (publicar via URL YouTube no Console) |

O ícone não mudou (sem defeito).

A assinatura `sem_anuncios_anual` (plano básico `anual`, R$ 9,99/ano no Brasil) está `ACTIVE` desde 21/11/2026. Por isso `textos/descricao-completa.txt` inclui:
- o bloco de banners e da assinatura "Sem anúncios" (R$ 9,99 por ano no Google Play, diferente dos R$ 9,90 na App Store — ver `docs/MONETIZACAO.md`);
- todos os recursos atualizados da `1.52.0`: login unificado com Google e Apple sincronizado entre Android, iOS e Web; placar ao vivo com auditoria antifraude no servidor; votação de Craque (MVP) e Bola Murcha auditada; validação comunitária de quadras; Hub de WhatsApp nos grupos, mural da resenha e caixa transparente; e reformulação visual adaptativa 2027 para celular, dobrável e tablet.

## Checklist de publicação na Play Store (`1.52.0`, versionCode `106`)

- Aplicar `textos/descricao-breve.txt`, `textos/descricao-completa.txt`, `imagem-destaque-1024x500.png` e capturas `telefone/01..06`, `tablet-7/01..04`, `tablet-10/01..04` na ficha `pt-BR` via Google Play Developer API.
- Promover `versionCode 106` para a trilha `production` com notas de lançamento `pt-BR` (`<= 500` caracteres).
- Declarações do Console (ver `docs/MONETIZACAO.md`): "O app contém anúncios: Sim", uso de `AD_ID` para publicidade/marketing e Segurança dos dados (`criptografado em trânsito`).
- Vídeo: `video/futeba-play-1920x1080.mp4` (27,9 s, gravação real do app, fundo atualizado em `video/fundo-1920x1080.png`). O Play aceita apenas URL do YouTube (público ou não listado, sem anúncios, sem restrição de idade, incorporável).

## Como as capturas foram feitas

Capturas base em emulador Android ligado aos emuladores do Firebase com dados fictícios (nenhum dado de usuário real aparece), regeneradas com legendas atualizadas por `docs/lojas/ferramentas/gerar-imagens.mjs`. `brutas/` guarda as capturas sem legenda.
