# Spec: Reconstrução 2027 — Criar Jogos, Marcar/Confirmar Jogos, Seleção de Jogos e Grupos (Web, Android e iOS)

- **Data:** 2026-12-13
- **Tipo:** Feature / Refactor Estrutural Multiplataforma (SDD)
- **Plataformas:** Web (`web/`), Android (`:app`), iOS/CMP (`:composeApp`)
- **Referências normativas:** `REQUISITOS_UX.md`, `shared/design-tokens.json`, `AGENTS.md`, Modern Web Guidance (`forms`, `validate-input-after-interaction`, `accessible-error-announcement`, `dialog`).

## 1. Problema & Diagnóstico

A auditoria técnica nas três plataformas revelou bugs críticos de navegação/estado e fragmentação de UX nos fluxos principais de Jogos e Grupos:

### Web (`web/`)
1. **404 pós-criação e retorno em `CreateGameScreen.tsx`**: navegava para `/games/${id}` e `/groups/${id}` (plural), enquanto as rotas reais em `App.tsx` são `/game/:gameId` e `/group/:groupId`.
2. **`QuickCreateCard.tsx` vs `CreateGameScreen.tsx`**: `?template=` era ignorado na criação e ambos os botões do card levavam ao mesmo destino.
3. **Criação monolítica e duplicação de estado**: `<PageContainer>` duplicado dentro de `FormScaffold`, dupla montagem de `<CreateGameSummary />`, `CustomDay` recriado inline com `selected={false}`, refetch em cascata de `fetchFields` ao ajustar hora/quadra, draft aplicado antes da confirmação do usuário, `Grupo` fora do checklist de prontidão e ausência de expansão/foco automático em seções colapsadas com erro.
4. **`FieldAvailabilityTimeline.tsx`**: 34 barras sem rótulo horário (~1.500px no desktop) e mobile limitado aos 6 primeiros horários da manhã.
5. **Seleção e Detalhe de Jogos**: 3 implementações distintas de card (`GamesTab`, `GameCard`, `PublicGamesScreen`); `getCountdown()` quebrado para datas ISO `YYYY-MM-DD`; barra sticky obesa no mobile em `GamesTab`; `PublicGamesScreen` sem abrir detalhe nem `PositionChoiceDialog`; `GameDetailScreen` com JSX duplicado omitindo `GameCommentsPanel` no mobile/tablet e renderizando `FixedBottomBar` vazia quando `FINISHED && votingConcluded`; `GameInfoPanel` sem clamp `[0,100]` e sem botão 1-clique "Copiar Pix".
6. **Ecossistema de Grupos**: `GroupDetailScreen` com ~1.100px antes das abas, `FixedBottomBar` desaparecendo ao rolar 1px, contagem de jogos obsoleta (`group.totalGamesPlayed`), abas `Liga`/`Caixa` vazias; `CreateGroupScreen` e `GroupEditScreen` assimétricos com `Cancelar` ignorando dirty guard e `maxLength={100}` vs `50`; `OfficialGroupCard` estourando em 360px em `DiscoverGroupsScreen`; `InvitePlayersScreen` bloqueando `ADMIN`; `CashboxScreen` estornando sem `ConfirmDialog`.

### Android (`:app`)
1. **Transferência de propriedade quebrada em `GroupDetailScreen.kt`**: `remember { derivedStateOf { members.filter ... } }` sem chave congelava lista vazia.
2. **Estorno inacessível em `CashboxScreen.kt`**: `EntryCard` nunca conectava `onLongClick` nem oferecia ação visível; `SmallFloatingActionButton` (`40dp < 48dp`); `SummaryCard`/`FilterChips` fora da `LazyColumn`.
3. **Dirty guard quebrado em `CreateGameScreen.kt` + `AppNavGraph.kt`**: botão Voltar da TopBar ignorava `attemptExit`; campos em `remember` perdidos em rotação; falso positivo de `isDirty` com `ownerName`; anti-pattern `OutlinedTextField(enabled = false)` em seletores de data/hora.
4. **`GameDetailScreen.kt`**: CTA fixo cobria o final da lista (`bottom = 16.dp`) e permanecia visível em jogos encerrados/lotados; `GenerateTeamsDialog` colocava `Limpar times` no `dismissButton`; `PositionSelectionDialog` e `MovePlayerDialog` sem botão Cancelar; iniciar jogo bloqueado quando GPS era negado; posição crua `"FIELD"`/`"GOALKEEPER"`.
5. **`GamesScreen.kt`, `PublicGamesScreen.kt`, `CreateGroupScreen.kt`, `DiscoverGroupsScreen.kt`, `SchedulesScreen.kt`**: filtros escondidos no `EmptyState`, falta de `PullToRefreshBox`, busca ausente/oculta em vazio, `RoleBadgeChip` com contraste falho em tema claro, ausência de toggle `isPublic` na criação/edição de grupo e FAB cobrindo último card em `SchedulesScreen`.

### iOS / CMP (`:composeApp`)
1. **Inversão Cupertino TopBar (`PlatformChrome.kt`)**: telas push usavam `LargeTopAppBar` sem `scrollBehavior` desperdiçando `152.dp`.
2. **FAB Android vazando no iOS (`GamesScreen.kt`)**: substituído por ação na `AdaptiveTopBar` em Cupertino, além de filtros, busca, pull-to-refresh e contraste semântico de badges.
3. **Rotas bare/read-only no monólito `App.kt` e `RouteOverviewScreens.kt`**: `CREATE_GAME` com inputs manuais de data/hora sem picker nem seletor de local/grupo e sem dirty guard; `GAME_DETAIL` sem lista de confirmados nem ações de organizador; `GROUPS` sem criar/descobrir grupos; `GROUP_DETAIL` sem carregar dados do Firestore (mandando `"Detalhes do grupo"` no WhatsApp); `CASHBOX` read-only; `TEAM_FORMATION` read-only; `InviteViewModel` sem debounce/cancelamento.

## 2. Solução & Arquitetura 2027

### Web (`web/`)
- **Onda 1 (Criação & Agenda)**:
  - Corrigir todas as rotas `/game/:id` e `/group/:id`, suporte a `?template=`, extrair `CustomDay` com `selected` real, remover refetch cascata de `fetchFields`, corrigir auto-aplicação de draft, adicionar Grupo ao checklist, expandir e focar seção com erro, mover CTA para `FormScaffold.footer` (com sticky rail único de `<CreateGameSummary />` no desktop e resumo expansível no mobile).
  - Atualizar `QuickCreateCard` (ações distintas + `FIELD_TYPE_LABELS` + retry), `FieldAvailabilityTimeline` (grade horária legível com rótulos visíveis e horários noturnos prioritários no mobile) e `SchedulesScreen` (agrupamento semanal, edição de agenda, local, `EmptyState`, `useDocumentTitle`, dirty guard).
- **Onda 2 (Seleção, Detalhe & Confirmação)**:
  - Unificar `GameCard` (corrigindo `getCountdown()` para ISO `YYYY-MM-DD` e `DD/MM/YYYY`, mantendo re-exports para todos os 57 consumidores), compactar barra de filtros de `GamesTab` (`<search>`, filtros em bottom sheet/popover no mobile, skeleton em grid, `PullToRefresh`), evoluir `PublicGamesScreen` (cards clicáveis, busca/filtros, `PositionChoiceDialog`, `<ErrorState />`).
  - Eliminar duplicação `isLg` em `GameDetailScreen` (CSS Grid responsivo com painel esquerdo sticky no desktop, `GameCommentsPanel` no mobile/tablet, `FixedBottomBar` só quando há CTA real), enriquecer `GameInfoPanel` (clamp seguro + botão "Copiar Pix" + link de grupo), melhorar `GamePlayersSection` (ARIA `tabpanel` completo + posição na espera) e `PositionChoiceDialog` (cards ricos com contagem de vagas em sheet compacto no mobile).
- **Onda 3 (Grupos)**:
  - Padronizar `GroupsTab` (header sticky + filtros rápidos + grid consistente), criar formulário compartilhado `GroupFormFields` com preview ao vivo para `CreateGroupScreen` e `GroupEditScreen` (ambos em `AdaptiveFormSheet` + `FormScaffold.footer` com dirty guard no Cancelar e `maxLength={50}`).
  - Desinchar `GroupDetailScreen` (hero compacto com `component="p"`, KPIs com `useGroupFinishedGameCounts`, tabs `scrollable` com conteúdo real em `Liga` e `Caixa`, CTA mobile persistente), corrigir layout mobile + grid desktop de `DiscoverGroupsScreen`, unificar `InvitePlayersScreen` (permitindo `ADMIN`, debounce automático, toast de sucesso e aba Link/WhatsApp), modernizar `GroupSettingsScreen` (busca de membros + Zona de Perigo), `JoinByInviteScreen` (card hero 2027 preservando contratos) e `CashboxScreen` (`maxWidth="detail"`, KPI strip, `ConfirmDialog` antes de estornar, dirty guard e reset no dialog de lançamento).

### Android (`:app`)
- Corrigir todos os 9 bugs funcionais de alta severidade em `GroupDetailScreen`, `CashboxScreen`, `CreateGameScreen` + `AppNavGraph`, `GameDetailScreen`, `GamesScreen`, `PublicGamesScreen`, `CreateGroupScreen` + `ComposeGroupDialogs`, `DiscoverGroupsScreen` e `SchedulesScreen`.
- Aplicar M3 Expressive (`surfaceContainerLow`, `PullToRefreshBox`, `rememberSaveable`, `heightIn(min = 48.dp)`, `fab_clearance`, `GridCells.Adaptive(300.dp)`, `TimePicker`/`TimeInput` com scroll, `SelectableDates`, toggle `isPublic`, contraste AA no `RoleBadgeChip` e labels localizados).

### iOS / CMP (`:composeApp`)
- Corrigir `PlatformChrome.kt` para convenção Apple HIG (inline `CenterAlignedTopAppBar` em telas push, liberando `152.dp`).
- Evoluir `composeApp/.../GamesScreen.kt` (ação `+` na toolbar Cupertino sem FAB, busca, filtros, `PullToRefreshBox`, refresh reativo e contraste semântico).
- Reconstruir `CREATE_GAME`, `GAME_DETAIL`, `GROUPS`, `CREATE_GROUP`, `GROUP_DETAIL`, `CASHBOX` e `TEAM_FORMATION` no `:composeApp` consumindo `GroupRepository`, `CashboxRepository`, `LocationRepository`, `BalanceTeamsUseCase` e `FirebaseDataSource` com `AdaptiveModalBottomSheet`, listas Inset Grouped e dirty guard.
- Debounce/cancelamento e polimento em `InvitePlayersScreen` / `InviteViewModel`.

## 3. Critérios de Aceite & Verificação

- **Paridade de Design Tokens**: `node scripts/check-design-tokens-parity.js` verde.
- **Web**: `npm run lint` (0 warnings), `npm run build` (TSC + Vite + prerender + bundle budget `<= 1500 KB`), Vitest 100% verde (incluindo novos testes para telas antes descobertas) e inspeção visual em navegador Desktop (`1440×900`) e Mobile (`390×844`).
- **Android**: `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` verde.
- **iOS / KMP**: `./gradlew :composeApp:compileKotlinIosSimulatorArm64 :composeApp:iosSimulatorArm64Test` (ou `jvmTest`/`commonTest` disponível) verde.
- **Release & Deploy**: bump sincronizado em `versions.json`, release notes validadas (`node scripts/release-notes.js validate`), PR com todos os CI gates verdes, squash-merge em `master`, tags/releases criadas e Web publicado em `https://futebadosparcas.com.br`.
