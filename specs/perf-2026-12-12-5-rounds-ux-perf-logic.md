# Spec: 5 Rodadas de Melhorias de Usabilidade, Performance e Lógica

- **Data**: 2026-12-12
- **Branch**: `perf/5-rounds-ux-perf-logic`
- **Escopo**: Backend (`functions/`), Web (`web/`), Shared KMP (`shared/`), Android (`app/`) e higiene do repositório.

## Rodadas

1. **Rodada 1 — Backend Lógica & Performance (`functions/src/`)**:
   - Paralelizar consultas de `getLocationLocalDemand` (`Promise.all`), projetar campos com `.select(...)`, excluir jogos `CANCELLED`/`deleted_at` e extrair hora local no fuso do local (`time_zone || "America/Sao_Paulo"`) via `Intl.DateTimeFormat` cacheado.
   - Normalizar telefones brasileiros em `scoreLocationDuplicate` (removendo `+55` e `0` de operadora/DDD).
   - Limitar `gamesSnap` (`.limit(200)`) e paralelizar `member-departure-cleanup.ts` com `runWithConcurrency` (concorrência 5).
   - Paralelizar limpeza de `LOCATION_SUBCOLLECTIONS` em `deleteLocation` (`Promise.all`).
2. **Rodada 2 — Web Usabilidade, CRUD de Blackouts & i18n completo (`web/src/`)**:
   - Internacionalizar 100% dos rótulos visíveis em `LocationEnhancementsPanel.tsx` (`pt-BR`, `en`, `es`) e memoizar derivações (`useMemo`).
   - Completar CRUD de bloqueios em `OwnerLocationToolsPanel.tsx` (listar bloqueios futuros e permitir remoção via `manageLocationBlackout({ action: 'DELETE' })`) + botões de cópia rápida no diálogo de QR Code.
   - Tornar itens de alerta de duplicadas em `LocationFormScreen.tsx` links clicáveis para inspeção pré-cadastro.
3. **Rodada 3 — Web Performance & Resiliência de Hooks/Utils (`web/src/`)**:
   - Cachear `Intl.DateTimeFormat` por `timeZone` em `locationEnhancements.ts` e normalizar `0` à esquerda / `+55` em `buildWhatsAppVenueUrl`.
   - Aplicar `limit(200)` na consulta de membros em `useAutoInviteMembers.ts` e estabilizar `t`/`showError` via `useRef`.
4. **Rodada 4 — Android & Shared KMP Usabilidade, Performance & Lógica (`shared/`, `app/`)**:
   - Centralizar `formatBrazilianWhatsAppDigits` e `friendlyRainPolicyLabel` em `LocationCompletenessCalculator.kt` com testes KMP.
   - Substituir strings hardcoded em `LocationDetailScreen.kt` por `stringResource(...)`, exibir chips de superfícies ativas, rótulo amigável da política de chuva e proteger `startActivity` de WhatsApp contra `ActivityNotFoundException`.
   - Otimizar `applyFilters` (`PublicGamesMapScreen.kt`) e `UpcomingGamesSection.kt` para passo único (menos alocações por recomposição).
5. **Rodada 5 — Higiene & Verificação Completa Multi-Plataforma**:
   - `git worktree prune` (worktree prunable removido) + execução completa das suítes `functions`, `web`, `firestore-rules-tests` e Gradle KMP/Android.
