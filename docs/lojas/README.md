# Fichas das lojas: revisão de 14/11/2026

Cópia do que estava no ar: `backup-20261114/`. Ficha nova: `google-play/` e `app-store/`. Gerador das imagens: `ferramentas/gerar-imagens.mjs` (Chrome headless e ffmpeg).

## O que estava errado

Google Play
- Descrição com emojis e chamada "Baixe agora", que a política de metadados do Play manda evitar; só 810 caracteres, sem ranking, níveis, estatísticas nem caixa.
- 8 capturas de telefone de 29/12/2025, com a interface antiga, sem legenda e com nomes de pessoas reais.
- Tablet de 7" e de 10" com 1 captura cada (o Play pede no mínimo 4 para telas grandes).
- Imagem de destaque com telas que não são do app.
- Sem vídeo, sem site de contato. Categoria Social; na App Store é Esportes.

App Store
- Subtítulo vazio. Palavras-chave gastando espaço com termos fracos.
- Capturas sem legenda; a de Início mostra o selo "Ao vivo", que saiu do app.
- Sem prévia de vídeo.

Política de privacidade (https://futebadosparcas.com.br/privacy_policy.html)
- Não fala de anúncios (AdMob) nem da assinatura, que o iOS 1.10.0 publicado tem.
- Contato techfernandesltda@gmail.com; no Play é atendimento@techfernandes.com.br.

## Limites conferidos na documentação oficial em 14/11/2026

- Play: título 30, breve 80, completa 4000; ícone 512 PNG de 32 bits até 1024 KB; destaque 1024x500 JPEG ou PNG de 24 bits sem alfa; telefone 2 a 8 capturas, 16:9 ou 9:16, lados de 320 a 3840; telas grandes mínimo 4, de 1080 a 7680; vídeo por URL do YouTube.
- App Store: nome 30, subtítulo 30, promocional 170, palavras-chave 100, descrição 4000; iPhone 6,9" 1320x2868; prévia 886x1920, 15 a 30 s, até 500 MB.

## Achados no app (fora deste PR)

Vistos no build de depuração do `master`, com emuladores do Firebase; não conferidos no binário de produção.

- O app fecha por falta de definição no Koin: `PostGameEventEmitter`, `UpdateProfileUseCase` e `BadgeAwarder` foram declarados no PR de correção (coberto por `KoinGraphTest`). Continua sem definição `domain.repository.GameRepository` (`GameDetailViewModel`, ao abrir o detalhe do jogo): a interface do módulo compartilhado não tem implementação no app e usa modelos diferentes de `data.repository.GameRepository`; precisa de decisão própria.
- A apresentação inicial do Android dizia "Times equilibrados com IA"; trocado por "Times equilibrados em um toque" (e o mesmo na tela Sobre).
- `docs` de novidades da 1.44.0 do Android marcadas como não publicadas.

As capturas evitam: login, apresentação inicial, Conquistas e detalhe do jogo.

## Registro de envios ao Google Play (Android)

- 1.43.0 (versionCode 84, tag `android-v1.43.0`): em Produção, com 0 instalações em 14/11/2026; vitals sem falhas, o que reflete a ausência de instalações. O APK/AAB do GitHub Release dessa versão usa `google-services.json` de mentira e fecha com "Please set a valid API key".
- 1.43.1 (versionCode 85, tag `android-v1.43.1`, commit cb2abbbf do branch `release/android-1.43.x`): hotfix com #4551 e #4552 (Koin e detalhe do jogo; onboarding sem "IA"). `deploy-production.yml` subiu à trilha interna em 14/11/2026; promovida à Produção no Console e enviada para revisão no mesmo dia (notas pt-BR: correções de estabilidade ao abrir o app e ao abrir um jogo). Testes: 1390 sem falhas; release local minificado abre até o Login sem FATAL. Tela principal e detalhe do jogo no release não foram exercitados (exigem login).
- 1.44.0 (AdMob e assinatura Sem anúncios, ainda não publicada na produção) passou a versionCode 86 (PR 4556). Depende de declarações do Console e do perfil de comerciante. Subiu à trilha interna como versionCode 94 e ficou lá porque a assinatura não existia no Play.
- 1.45.0 (versionCode 95, tag `android-v1.45.0`, merge `21b0eb9d`, PR #4609): artes da pelada, mais AdMob e a assinatura Sem anúncios da 1.44.0. `deploy-production.yml` subiu à trilha interna em 21/11/2026 (edit `07530095707873002336`). A assinatura `sem_anuncios_anual` (plano `anual`, BRL 9,99) foi criada e ativada no mesmo dia. **Produção ainda não**: falta testar a compra no teste interno num aparelho com conta Google testadora (o emulador não tem conta). Depois disso, rollout em 5%, 20%, 50% e 100% pelo `play-promote.yml`, observando falhas entre as etapas. Atualização em 28/11/2026: a 1.45.0 (build 96) está em Produção com rollout de 5%.
- 1.46.0 (versionCode 97, tag `android-v1.46.0`, merge `cbda9e21`, PR #4674): correções desde a 1.45.0 (convites, criar grupo, caixa, widget Próximo jogo, `@ServerTimestamp`), abertura mais rápida e o status "Sem XP por jogo incompleto". `deploy-production.yml` subiu à trilha interna em 28/11/2026 (edit `04954426694716439422`). Promovida à Produção pelo Console em 28/11/2026, com autorização do Renan: rollout de 5%, notas pt-BR, enviada à revisão do Google (substitui a 1.45.0 nos 5% quando aprovada).
- 1.52.0 (versionCode 106, tag `android-v1.52.0`, 12/12/2026): reformulação completa UX/UI padrão 2027 (Android + iOS/CMP + Web), login unificado Google + Apple sincronizado entre plataformas, motor antifraude no placar ao vivo/votação/XP, validação comunitária de quadras e Hub de WhatsApp nos grupos. Fichas `google-play/` e `app-store/` atualizadas com novos textos, capturas 24-bit regeneradas e vídeo de prévia iOS (`docs/lojas/app-store/video/futeba-ios-886x1920.mp4`).
