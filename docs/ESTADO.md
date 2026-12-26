# Estado do Futeba dos Parças (26/12/2026)

## Pendências atuais

| Item | Situação | O que destrava | Quem |
| --- | --- | --- | --- |
| Google Play `1.59.1` (vc `120`) notas vazias / `1.60.0` (vc `121`) | **`1.59.1` (vc `120`) `completed`**, mas saiu com `releaseNotes: []` vazias (`deploy-production.yml` não passava `whatsNewDirectory`). Corrigido na branch/PR da `1.60.0` (vc `121`) com `fastlane/metadata/android/pt-BR/changelogs/121.txt` + guarda obrigatória no CI (`validate-play-changelog.js`), sem envio à loja ainda. | Tag/release `android-v1.60.0` após aprovação e merge | Agente / Renan |
| AdMob real no workflow iOS (`ios-testflight.yml`) | **Configurado em `23/12/2026`** para os próximos builds: variáveis `IOS_ADMOB_APP_ID` (`ca-app-pub-8024776729932634~1964846913`) e `IOS_ADMOB_BANNER_UNIT_ID` (`ca-app-pub-8024776729932634/6586297402`) criadas no GitHub Actions e injetadas no `ios-testflight.yml` com validação no `Info.plist` do `.xcarchive` (`IOS_ADMOB_ALLOW_EMPTY=true` opcional). `PrivacyInfo.xcprivacy`, `app-ads.txt` (`pub-8024776729932634`) e Política de Privacidade v2.1 já cobrem anúncios não personalizados sem ATT. Builds `49` (`1.20.0`) e `54` (`1.24.0`, agora `READY_FOR_SALE`) seguem sem banners no iOS. | Validar banners reais no próximo build/release iOS | Agente / Renan |
| Disco local (Mac) | `136 GiB` livres em `/` em `26/12/2026` (saudável) | Manter `>= 25 GiB` livres antes de novos builds nativos | Agente / Renan |

## Situação das plataformas (`26/12/2026`)

| Plataforma | Versão no repositório (`versions.json`) | Tag / Commit | Produção / Loja |
| --- | --- | --- | --- |
| **Android** | `1.60.0` (build `121`) | Aguardando tag `android-v1.60.0` | Google Play **`1.59.1` (vc `120`) `completed`** (`releaseNotes: []` vazias; `Deploy to Google Play Store` run `51419451105`, `Release` run `51419451392`) |
| **iOS** | `1.24.0` (build `54`) | `ios-v1.24.0` (`11284799`) | **`1.24.0` (build `54`, `READY_FOR_SALE`)** — aprovada na App Store (substituiu `1.20.0` build `49`) |
| **Web** | `1.77.0` | `web-v1.77.0` (`11284799`) | Em produção em `https://futebadosparcas.com.br` (`HTTP/2 200`, `release-notes.json` em `1.77.0`, `last-modified: Wed, 23 Dec 2026 17:34:00 GMT`) |
| **Cloud Functions** | `1.29.0` | `functions-v1.29.0` (`11284799`) | Em produção (`southamerica-east1`, `nodejs22`, todas as 7 funções `1.28.0`/`1.29.0` `ACTIVE`) |

## Lançamento iOS `1.24.0` (build `54`): aprovada e `READY_FOR_SALE` (`26/12/2026`)

- **Análise do commit `be83f31b` (`android-v1.59.1`) em relação ao KMP/iOS:**
  - `git diff --stat 11284799..be83f31b` alterou apenas `app/` (Android), `release-notes/android/1.59.1.md`, `CHANGELOG.md`, `versions.json` e o campo `generatedAt` nos arquivos `release-notes.json` (Android, Web e iOS).
  - Nenhum arquivo Kotlin/Swift em `shared/`, `composeApp/` ou `iosApp/` foi modificado.
  - `FieldPhotoDataSource`, `LocationDetailViewModel`, `NearbyPlayersScreen` e `FieldOwnerDashboardScreen` existem apenas no módulo Android (`:app`). No KMP/iOS há somente o comentário XML `<!-- FieldOwnerDashboardScreen -->` em `composeApp/src/commonMain/composeResources/values/strings.xml`.
  - Conclusão: o código da tag `ios-v1.24.0` (`11284799`) é funcionalmente idêntico ao `master` (`be83f31b`) para iOS; não foi necessário rebuild nem bump para `1.24.1`.
- **Reaproveitamento do build `54` já validado na App Store Connect (`6833514168`):**
  - Build `54` (`df5e4ffd-eb79-4659-994b-06ba030cfd3f`, `preReleaseVersion: 1.24.0`), gerado e enviado pelo workflow `iOS TestFlight` (run `51395077921`, `headSha: 112847993eecf51e663b9f90cd4eac340b679a5b`), já estava `VALID`, `APP_STORE_ELIGIBLE`, `expired: false`, `usesNonExemptEncryption: false`, `minOsVersion: 15.0`.
  - Builds intermediários também `VALID` no TestFlight/ASC (não submetidos individualmente): `50` (`1.21.0`), `51` (`1.22.0`), `52` (`1.23.0`) e `53` (`1.23.1`).
  - **Observação de AdMob:** o log do run `51395077921` (build `54`) confirma o mesmo comportamento do run `50568471181` (build `49`, `1.20.0` atualmente no ar): `ADMOB_APP_ID` permaneceu o ID de teste (`ca-app-pub-3940256099942544~1458002511`) e `ADMOB_BANNER_UNIT_ID` ficou vazio, mantendo o SDK AdMob desativado no iOS (`AdsService.unitConfigured == false`).
- **Versão e submissão criadas via App Store Connect API:**
  - `appStoreVersion`: `5610f860-f68f-41bf-9091-dc0910bc7e5c` (`1.24.0`, `AFTER_APPROVAL`, `copyright: "2026 R L Fernandes LTDA"`).
  - Localização `pt-BR`: `87cb7129-be9b-4916-a361-6874dd167393` (`description`: 2012 chars, `keywords`: 98 chars, `promotionalText`/`supportUrl`/`marketingUrl` herdados da `1.20.0`, `whatsNew`: 823 chars consolidando `1.21.0` a `1.24.0` em conformidade com a diretriz 2.3.10, sem menção a Android).
  - Mídia herdada: `APP_IPHONE_67` (`4` capturas) e `IPHONE_67` (`1` prévia de vídeo).
  - `appStoreReviewDetail`: herdado integralmente da `1.20.0` (contato, telefone, conta demo, senha e `notes` de 434 chars).
  - Assinatura `futeba_sem_anuncios_anual` (`6833515836`): `APPROVED`.
  - Submissão `reviewSubmission`: **`5477a07d-695a-4b37-9f36-cfae4582d058`** (`WAITING_FOR_REVIEW`, enviada em `2026-12-24T01:11:32.627Z` / `23/12/2026 22:11 BRT`).

## Conferência de produção: Web (`1.77.0`) e Cloud Functions (`1.29.0`), `23/12/2026`

- **Web (`web-v1.77.0`):**
  - `web/package.json` em `1.77.0`.
  - `https://futebadosparcas.com.br/release-notes.json` retorna `"version": "1.77.0"` (`"generatedAt": "2026-12-23T16:43:57.919Z"`).
  - `https://futebadosparcas.com.br/` responde `HTTP/2 200` com `last-modified: Wed, 23 Dec 2026 17:34:00 GMT` (bundle `assets/index-BxJ8HW24.js`).
- **Cloud Functions (`functions-v1.29.0`):**
  - `functions/package.json` em `1.29.0`.
  - Verificadas via `firebase functions:list --project futebadosparcas` e `gcloud functions describe --region=southamerica-east1 --project=futebadosparcas` (todas `ACTIVE`, atualizadas em `23/12/2026 17:32:42–43Z`):
    - `createCommunityLocation` (`createcommunitylocation-00003-poz`, `2026-12-23T17:32:43.109587068Z`)
    - `submitLocationPriceReport` (`submitlocationpricereport-00003-wof`, `2026-12-23T17:32:42.693460960Z`)
    - `submitLocationCrossValidation` (`submitlocationcrossvalidation-00003-xez`, `2026-12-23T17:32:43.094947578Z`)
    - `submitCommunityVenuePhoto` (`submitcommunityvenuephoto-00004-dug`, `2026-12-23T17:32:42.659636155Z`)
    - `voteCommunityVenuePhoto` (`votecommunityvenuephoto-00004-tej`, `2026-12-23T17:32:42.955320868Z`)
    - `postVenueCommunityMessage` (`postvenuecommunitymessage-00004-cic`, `2026-12-23T17:32:43.068488557Z`)
    - `submitPostGameVenueMission` (`submitpostgamevenuemission-00001-xol`, `2026-12-23T17:32:43.083273327Z`)
- **Android (`android-v1.59.1`, build `120`):**
  - `app/build.gradle.kts` e `versions.json` em `1.59.1` (`buildNumber: 120`).
  - Runs `51419451392` (`Release`) e `51419451105` (`Deploy to Google Play Store`) concluídos com `success`.
