# Google Play: ficha e ASO (atualizada em 08/12/2026)

App `com.futebadosparcas`. Produção atual no Play Console: `1.49.0` (versionCode `102`, 100% rollout, sem notas de lançamento preenchidas), preparando `1.50.0` (versionCode `103`).

| Campo | Arquivo | Tamanho / limite |
|---|---|---|
| Título | `textos/titulo.txt` | 29 / 30 |
| Descrição breve | `textos/descricao-breve.txt` | 75 / 80 |
| Descrição completa | `textos/descricao-completa.txt` | 2463 / 4000 |
| Imagem de destaque | `imagem-destaque-1024x500.png` | 1024x500, PNG de 24 bits |
| Telefone | `telefone/01..06` | 1080x1920, com legenda |
| Tablet 7" | `tablet-7/01..04` | 1080x1920, sem legenda |
| Tablet 10" | `tablet-10/01..04` | 1440x2560, sem legenda |

O ícone não mudou (sem defeito).

A `1.49.0` já está em 100% na produção e a assinatura `sem_anuncios_anual` (plano básico `anual`, R$ 9,99/ano no Brasil) está `ACTIVE` desde 21/11/2026. Por isso `textos/descricao-completa.txt` já inclui:
- o bloco de banners e da assinatura "Sem anúncios" (R$ 9,99 por ano no Google Play, diferente dos R$ 9,90 na App Store — ver `docs/MONETIZACAO.md`);
- os recursos mais recentes do app (sorteio de times equilibrados, fichas de quadras com horários/piso/cobertura/política de chuva/WhatsApp, caixa do grupo, ranking, XP, votação de Craque/MVP e conquistas).

## Pendente no Play Console antes/durante o envio da 1.50.0

- Aplicar os textos atualizados de `textos/descricao-breve.txt` e `textos/descricao-completa.txt` na ficha principal (`pt-BR`), além das notas de lançamento (`<= 500` caracteres).
- Conferir no Console as declarações exigidas pelo AdMob/assinatura (ver `docs/MONETIZACAO.md`): "O app contém anúncios: Sim", uso de `AD_ID` para publicidade/marketing e Segurança dos dados (`criptografado em trânsito`).
- Vídeo: `video/futeba-play-1920x1080.mp4` (27,9 s, gravação real do app). O Play só aceita URL do YouTube (público ou não listado, sem anúncios, sem restrição de idade, incorporável). Não foi publicado em conta alguma.
- Categoria (hoje Social; na App Store é Esportes) e site de contato (`https://futebadosparcas.com.br`): ficam para decisão do Renan.

## Como as capturas foram feitas

App do `master` (1.44.0) em emulador Android, ligado aos emuladores do Firebase com dados fictícios. Nenhum dado de usuário real aparece. `brutas/` guarda as capturas sem legenda.
