# Spec: Reformulação Visual Web 2027 (Desktop + Mobile, paridade Android/iOS)

- **Data**: 2026-12-12
- **Plataforma**: Web (`web/`, versão alvo `1.69.0`)
- **Referências**: `REQUISITOS_UX.md`, `shared/design-tokens.json`, Apple HIG 2026–2027, Material 3 Expressive

## Problema
As telas principais da Web (Início, Configurações, Editar Perfil, Perfil, Jogos, Grupos, Liga e shell de navegação) apresentavam aparência datada e inconsistente em desktop e mobile:
1. Sidebar desktop com título quebrado em 2 linhas (`Futeba dos / Parças`), excesso de densidade e item de atalhos cortado no rodapé.
2. `ScreenHeader` colado à esquerda enquanto o conteúdo centralizava em `PageContainer`, causando desalinhamento horizontal evidente.
3. `AdaptiveFormSheet` em `EditProfileScreen` abrindo gaveta colada sobre backdrop cinza chapado sem blur, com card redundante e formulário em coluna única no desktop.
4. `HomeScreen`/`HomeTab` com banners empilhados no topo, card Hero verde plano com pílula de MVP dissonante e botão `Ver jornada` esticado 100% da largura.
5. `SettingsScreen` como lista plana longa sem agrupamento visual em badges tonais e botões LGPD esticados full-width fora de cards.

## Solução
1. **Superfícies e Tema (`web/src/theme/index.ts`, `sxPresets.ts`, `AppLayout.tsx`, `ScreenHeader.tsx`)**:
   - Canvas principal com superfície tonal (`surfaceContainerLow` no light / `background.default` no dark) destacando cards elevados com borda sutil visível.
   - `ScreenHeader` translúcido (`backdrop-filter: blur(16px)`) com alinhamento horizontal sincronizado ao `PageContainer` via prop `maxWidth`.
   - `AppSidebar` com marca em 1 linha (`noWrap`), busca spotlight, pill ativa com alto contraste WCAG AA e rodapé sempre visível.
2. **Sheets e Formulários (`AdaptiveFormSheet.tsx`, `FormScaffold.tsx`, `EditProfileScreen.tsx`)**:
   - Sheet flutuante desktop com `backdrop-filter: blur(10px)`, margem 16px, cantos 24px, headers/footers sticky translúcidos e `EditProfileScreen` em grid 2 colunas no desktop (1 coluna no mobile) com hero de avatar e habilidades em grade 2x2.
3. **Início (`HomeScreen.tsx`, `HomeTab.tsx`, `HomeInviteCard.tsx`, `StreakWidget.tsx`, `InstallAppPrompt.tsx`, `AppPermissionsPrompt.tsx`)**:
   - Banners de topo compactos e alinhados ao `PageContainer`.
   - Hero Editorial 2027 com 3 KPIs translúcidos uniformes, barra de XP nítida e ação `Ver jornada` compacta integrada.
   - Grid Bento equilibrado (NextGame + Ranking na coluna principal; Streak + Convite + Atividades na coluna lateral desktop).
4. **Configurações (`SettingsScreen.tsx`)**:
   - Cartão de perfil destacado, seções agrupadas com ícones em badges tonais 36x36 + chevrons e card dedicado de Privacidade/LGPD com ações proporcionais.
5. **Telas principais (`ProfileTab.tsx`, `GamesTab.tsx`, `GroupsTab.tsx`, `LeagueScreen.tsx`, `ThemeSettingsScreen.tsx`, `NotificationSettingsScreen.tsx`)**:
   - Alinhamento completo ao novo sistema de superfícies, headers, chips, filtros e espaçamentos responsivos (desktop 1440px, tablet 900px, mobile 375px).

## Critérios de Aceite
- Zero quebra em `scripts/check-design-tokens-parity.js`, ESLint, `tsc`, Vitest, bundle budget e E2E.
- Contraste WCAG 2.2 AA preservado em temas claro, escuro e OLED; `prefers-reduced-motion` e `prefers-reduced-transparency` respeitados.
- Inspeção visual em desktop (1440x900) e mobile (390x844).
