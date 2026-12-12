# Spec: Reformulação Completa Android & iOS (Padrão 2027 — UX/UI, Navegação, Layouts, Configurações, Cores e Eficiência)

- **Data**: 2026-12-12
- **Branch**: `refactor/mobile-2027-complete-overhaul`
- **Norma de referência**: `REQUISITOS_UX.md` (Material 3 Expressive + Apple HIG / Liquid Glass + WCAG 2.2 AA + Android 16/17 + iOS 26/27).
- **Escopo**: `:app` (312 arquivos UI / 66 telas), `:composeApp` (82 arquivos / 17+ telas + `App.kt`), `:shared` (KMP) e testes de contrato automatizados.

## Problemas Identificados na Auditoria Completa
1. **Acessibilidade & Semântica (`heading()`, `fontScale 200%`, contraste)**:
   - `AppTopBar` (Android) e `SecondaryScreenWrapper` não marcavam títulos com `semantics { heading() }`; 28 telas usavam `TopAppBar` direto sem padronização de `surfaceColors()` / `Ellipsis` / `heading()`.
   - `AdaptiveTopBar` (iOS/CMP) não aplicava `maxLines = 1, overflow = TextOverflow.Ellipsis`.
   - Componentes canônicos (`modern/EmptyState`, `modern/ErrorState`, `modern/LoadingButton`) + 6 arquivos Android e 4 telas iOS usavam `.height(XX.dp)` fixo em botões, cortando texto em `fontScale >= 1.5x–2.0x`.
   - `ColorPickerSection` em `ThemeSettingsScreen` (Android) não tinha `Role.RadioButton`, `contentDescription`, nem indicador não-cromático de seleção (violando WCAG 1.4.1).
2. **Adaptabilidade, Espaçamento & Teclado (`>= 600dp`, `imePadding`, `fab_clearance`, grade 8dp)**:
   - 24 telas Android e 8 telas iOS/CMP sem limitação de largura adaptativa (`adaptiveContentWidth()`).
   - `FeatureHubScreen` (iOS/CMP) alinhava conteúdo à esquerda em telas largas e usava padding `20.dp` fora da grade 8dp.
   - 17 telas Android e 6 telas iOS/CMP com campos de texto/busca sem `.imePadding()`.
   - 4 telas Android com FAB sobrepondo o último item da lista (`CashboxScreen`, `FieldOwnerDashboardScreen`, `LocationDetailScreen`, `ManageLocationsScreen`).
   - Paddings fora da grade 4dp/8dp (`6.dp`, `10.dp`, `14.dp`, `18.dp`) em `PlatformChrome.kt` e componentes-chave.
3. **Cores & Tokens Semânticos**:
   - Hex literais em `ConfettiAnimation.kt` (Android), `App.kt` (iOS `parseTeamColorOrNull`) e `PostGameReportScreen.kt` (iOS medalhas).
4. **Configurações & Menus**:
   - `PreferencesScreen` e `ThemeSettingsScreen` (Android) sem `adaptiveContentWidth`, sem atalho direto de Alto Contraste / Cores Dinâmicas em Preferências, usando `Card(Modifier.clickable)` em vez de M3 `Card(onClick = ...)`, `ThemeMode.values()` depreciado e `onBackClick` morto.
   - `GamificationSettingsScreen` e `ConnectedAccountsScreen` sem `adaptiveContentWidth`, altura fixa no botão e `ErrorMessage` manual em vez de `modern/ErrorState`.
5. **Eficiência Compose & Paridade iOS**:
   - `LazyColumn`/`LazyRow` sem `key =` em 5 telas Android e 1 tela iOS (`OwnerStatsScreen`).
   - Formatadores não memoizados em `PostGameReportScreen.kt` (Android) e 4 filtros por recomposição em `PostGameReportScreen.kt` (iOS/CMP).
   - Paridade iOS: integrar `GroupWhatsAppBuilder` (Chamado da Pelada, Convite e Prestação de Contas) no `GROUP_DETAIL` e `CashboxRouteScreen` do `:composeApp`.

## Plano de Entrega
- **Fase 1 (Fundação Chrome, Tokens & Componentes Canônicos)**: `AppTopBars.kt`, `AppNavGraph.kt`, `modern/{EmptyState,ErrorState,LoadingButton}.kt`, `ui/theme/Color.kt`, `ConfettiAnimation.kt`, `PlatformChrome.kt`, `composeApp/.../ui/theme/Color.kt`.
- **Fase 2 (Configurações & Menus Android + iOS)**: `PreferencesScreen.kt`, `ThemeSettingsScreen.kt`, `GamificationSettingsScreen.kt`, `ConnectedAccountsScreen.kt`, `composeApp/.../ui/settings/ThemeSettingsScreen.kt`.
- **Fase 3 (Varredura Sistemática das Telas Android)**: `adaptiveContentWidth`, `imePadding`, `fab_clearance`, `heightIn(min = 48.dp)`, `heading()`, `key =` em `LazyColumn`/`LazyRow`, formatadores `remember`, remoção de legacy `ErrorState`/`EmptyState` onde aplicável.
- **Fase 4 (Varredura Sistemática iOS/CMP + Paridade WhatsApp)**: `App.kt`, `RouteOverviewScreens.kt`, `PostGameReportScreen.kt`, `OwnerStatsScreen.kt`, `GamesScreen.kt`, `LoginScreen.kt`, `RegisterScreen.kt`, `ProfileSetupScreen.kt`, `PermissionOnboardingScreen.kt`, `BlockedPlayersScreen.kt`, `InvitePlayersScreen.kt`, `AdminGameReviewQueueScreen.kt`, `RemoveAdsScreen.kt`, `DeleteAccountScreen.kt`, `WhatsNewScreen.kt`.
- **Fase 5 (Contratos 2027 & Verificação Completa)**: estender `UxRequirements2026ContractTest.kt` e rodar `:shared:testDebugUnitTest`, `:app:testDebugUnitTest`, `:app:compileDebugKotlin`, `:composeApp:compileDebugKotlinAndroid` e `:composeApp:linkDebugFrameworkIosSimulatorArm64`.
