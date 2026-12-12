# Feature: Web 2027 Overhaul, Unified Google + Apple Auth & Anti-Fake-Game Hardening

**Data**: 2026-12-12  
**Status**: Em implementação  
**Escopo**: Web (`web/`), Cloud Functions (`functions/`), Firestore Security Rules (`firestore.rules`), Android (`:app`) e iOS/CMP (`:composeApp` + `iosApp/`).

## 1. Motivação

Completar a padronização 2027 do Futeba dos Parças no **site (`web/`)** em paridade com a reformulação Android/iOS, unificar autenticação moderna com **Google e Conta Apple (`apple.com`)** sincronizando perfeitamente a mesma identidade (`users/{uid}`) entre **Web, Android e iOS**, e blindar ponta a ponta o fluxo de **jogos, marcação ao vivo, gols/assistências/defesas, votação MVP/Bola Murcha e validação anti-fraude** contra jogos falsos, placares manipulados e inflação artificial de estatísticas/XP.

## 2. Requisitos Funcionais e Técnicos

### 2.1 Login Moderno Unificado (Google + Apple) com Sincronização Web / Android / iOS
- **Web (`web/`)**:
  - Configurar `appleProvider = new OAuthProvider('apple.com')` com escopos `email` e `name` e `locale: 'pt'` em `web/src/services/firebase.ts`.
  - Unificar fluxo OAuth federado em `AuthContext` (`signInWithGoogle` + `signInWithApple`, popup com fallback automático para redirect em mobile preservando convite e provedor pendente).
  - Suportar `linkAppleAccount` e `unlinkAppleAccount`, atualizando o guard de método primário para exigir ao menos um outro método entre `password`, `google.com` e `apple.com` (antes só checava `password`).
  - Exibir botão **"Continuar com a Apple"** (HIG-compliant, alto contraste light/dark, ícone SVG Apple oficial) em `LoginScreen` e `RegisterScreen`, além de gerenciamento completo (vincular/desvincular Google, Apple, Senha, Telefone) em `ConnectedAccounts` com aviso de sincronização multiplataforma.
  - Suportar reautenticação via Apple em `useDeleteAccount` e `DeleteAccountReauthDialog`.
  - Adequar formulários de login/cadastro às diretrizes modernas de autofill (`autoComplete="username"`, `spellCheck={false}`, `autoCapitalize="none"`, `enterKeyHint`).
- **Android (`:app`)**:
  - Adicionar botão e fluxo **Continuar com a Apple** via Firebase `OAuthProvider.newBuilder("apple.com")` (`startActivityForSignInWithProvider` + recuperação de `pendingAuthResult`) em `LoginActivityCompose`, `LoginScreen`, `RegisterActivityCompose` e `RegisterScreen`.
  - Suportar exibição, vinculação (`startActivityForLinkWithProvider`), desvinculação (`apple.com`) e reautenticação Apple em `AuthRepository`, `ConnectedAccountsViewModel` e `ConnectedAccountsScreen`, com guard unificado para `{password, google.com, apple.com}`.
- **iOS (`iosApp/` + `:composeApp`)**:
  - Expor ponte nativa `SocialAuthBridge` no `MainViewController` / `ContentView` conectando `AppleSignInService` (nativo `ASAuthorizationAppleIDProvider` + nonce SHA-256 + captura do `fullName` no primeiro login) e `GoogleSignIn` (`GIDSignIn` / `FirebaseAuth`) ao `LoginScreen` e `LoginViewModel` do `composeApp`.
  - Garantir que `users/{uid}` sincronize `display_name` / `photo_url` sem sobrescrever edições manuais.
- **Cloud Functions (`functions/src/auth/account-merge.ts`)**:
  - Suportar `apple.com` ao lado de `google.com` em `providersToRelink` durante a união de contas (merge) entre plataformas.

### 2.2 Blindagem Anti-Jogo-Falso, Marcação ao Vivo e Votação (`functions/` + `firestore.rules`)
- **`functions/src/game-validation/aggregate.ts` & `score.ts`**:
  - Corrigir bypass de jogo futuro em `didFinishTooEarly`: `finishedAt <= scheduledStart` DEVE sinalizar `FINISHED_BEFORE_SCHEDULED_START` (penalidade severa) em vez de retornar `false`.
  - Adicionar verificação de duração real ao vivo (`finishedAt - liveStartedAt < 10 min`) → `IMPOSSIBLE_LIVE_DURATION` (penalidade `-35`, garantindo `REVIEW_REQUIRED` e retenção do XP para auditoria).
  - Adicionar detecção de velocidade anômala de gols (`goalsPerMinute > 1.5` com >= 10 gols) → `IMPOSSIBLE_GOAL_VELOCITY` (`-30`).
  - Adicionar detecção de alta proporção de eventos auto-registrados por não-gestores → `SELF_RECORDED_EVENTS` (`-25`).
- **`functions/src/games/lifecycle.ts`**:
  - `startGameLifecycle`: rejeitar início de jogo agendado para mais de **2 horas no futuro** (exceto `ADMIN`), bloqueando criação de partidas falsas futuras com início/fim imediato.
  - `finishGameLifecycle`:
    - Reconciliar placar canônico contra o stream verificado de eventos `GOAL` quando os eventos possuem `team_id` (impedindo placar divergente do stream); manter fallback seguro para `live_scores` quando não há `team_id` (compatibilidade legada).
    - Clampar estatísticas agregadas de jogadores por `MAX_GOALS_PER_GAME`, `MAX_ASSISTS_PER_GAME`, `MAX_SAVES_PER_GAME`.
    - Persistir `live_duration_seconds` no documento `games/{gameId}` para auditoria transparente.
- **`functions/src/games/live-events.ts`**:
  - Impor tetos rígidos por jogador na transação `submitLiveGameEvent`: `MAX_GOALS_PER_GAME`, `MAX_ASSISTS_PER_GAME`, `MAX_SAVES_PER_GAME`, máx. 2 cartões amarelos e máx. 1 cartão vermelho por jogador.
  - Bloquear auto-atribuição de gols/defesas/assistências por jogadores que NÃO são gestores do jogo (`!isGameManager && (uid === playerId || uid === assistedById)`), impedindo farm unilateral de estatísticas.
  - Bloquear registro de eventos com minuto futuro absurdo (> tempo decorrido + margem de 30 min quando `live_scores.started_at` existir).
- **`functions/src/voting/mvp-voting.ts`**:
  - Garantir integridade da votação: bloquear `BEST_GOALKEEPER` se o jogador votado não for elegível, preservar anti-fraude `HELD_FOR_REVIEW` em `concludeMvpVoting`, e expor `eligible_voters_count` / `unique_voters_count` no resultado para transparência.
- **`firestore.rules` (via `firestore-rules-author`)**:
  - Exigir `dateTime` / `date_time` timestamp válido na criação de jogos (eliminando jogos sem data que burlavam `isFutureGameDate`).
  - Bloquear edição direta por clientes de `team1_score`, `team2_score`, `scores`, `live_started_at`, `finished_at`, `live_duration_seconds`, `winner_team` em `games/{gameId}` (exclusivo das Cloud Functions).
  - Bloquear edição direta por clientes de `goals`, `assists`, `saves`, `yellow_cards`, `red_cards` em `confirmations/{confirmationId}` quando `game.status == 'LIVE'` ou `'FINISHED'` (exclusivo das Cloud Functions).

### 2.3 Reformulação Web 2027 (`web/`)
- **Layout, Tema, A11y e Performance (Modern Web Guidance)**:
  - Remover wildcard `'body, body *'` de transição global em `web/src/theme/index.ts`, mantendo transição apenas em superfícies sem impactar todos os nós do DOM; adicionar `scrollbarColor`, `scrollbarWidth: 'thin'` (sem transição) e `accentColor` nativos por tema.
  - Remover `role="navigation"` e `role="main"` redundantes em `AppLayout.tsx` e `NotFoundScreen.tsx`.
  - Atualizar JSON-LD `operatingSystem` em `web/index.html` para `"Web, Android, iOS"`.
- **Ao Vivo & Votação Web (`LiveGameScreen`, `LiveEventsScreen`, `LiveStatsScreen`, `MVPVoteScreen`, `VoteResultScreen`)**:
  - `LiveGameScreen.tsx`: corrigir contraste 1:1 do ícone de cartão amarelo (`warning.contrastText`), inferir `teamId` de `teamsById` para jogadores confirmados, ocultar botão de excluir evento quando o jogo não está `LIVE`, inicializar `GameTimer` imediatamente com o tempo decorrido real, adicionar aviso de duração mínima ao tentar encerrar partida com < 10 min ao vivo e atalhos rápidos de marcação ao vivo.
  - `LiveEventsScreen.tsx`: adicionar seletor de assistência (`assistedById`) em eventos `GOAL`, botão de desfazer/excluir evento via `deleteLiveGameEvent`, guarda `isLive` (`game.status === 'LIVE'`) no FAB e cálculo automático do minuto decorrido a partir de `live_scores.started_at`.
  - `LiveStatsScreen.tsx`: migrar de leitura estática (`getDoc`/`getDocs`) para listeners em tempo real (`onSnapshot`) em `games`, `live_scores`, `teams` e `game_events`, exibindo placar ao vivo real (não mais 0x0), nomes reais dos times, artilheiros em tempo real e tabela completa de estatísticas dos jogadores.
  - `MVPVoteScreen.tsx` & `VoteResultScreen.tsx`: exibir contagem regressiva do prazo de votação (24h), progresso de votos enviados, nomes reais dos times, selo de integridade/validação da partida (`VALIDATED` / `HELD_FOR_REVIEW`) e motivos claros caso o usuário não seja elegível para votar.

## 3. Plano de Verificação
- `cd functions && npm run build && npm run lint && npx jest --no-coverage` (incluindo novos testes unitários de anti-fraude, reconciliação de placar, tetos por jogador, bloqueio de auto-farm e merge Apple/Google).
- `cd web && npm run build && npm run lint && npx vitest run` (testes de Auth, Login, ConnectedAccounts, LiveGame, LiveEvents, LiveStats, MVPVote, Theme e AppLayout).
- `./gradlew :shared:testDebugUnitTest :app:compileDebugKotlin :app:testDebugUnitTest :composeApp:compileDebugKotlinAndroid :composeApp:testDebugUnitTest :composeApp:compileKotlinIosSimulatorArm64` (seguido de `./gradlew --stop`).
