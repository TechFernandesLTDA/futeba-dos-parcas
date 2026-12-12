# Spec: Enriquecimento R11 (+200 melhorias/correções de quadras), Validação Comunitária e Hub de Interação de Grupos

- **Data**: 2026-12-12
- **Branch**: `feat/venues-r11-community-and-group-hub`
- **Escopo**: Dados/Enriquecimento R11 (`scripts/data/enrichment/`), Cloud Functions (`functions/`), Firestore Rules & Indexes, Shared KMP (`shared/`), Web (`web/`), Android (`app/`).

## 1. Enriquecimento & Correções Profundas de Quadras (R11 — 490 locais / 689 campos)
- Derivar `allowed_footwear` com base em `active_field_surfaces` e tipos reais das quadras (`SOCIETY`, `FUTSAL`, `CAMPO`, `AREIA`).
- Promover telefones móveis BR (11 dígitos, 9º dígito) já existentes em `phone` para `whatsapp` quando `whatsapp` estiver vazio (sem alterar `phone`).
- Extrair `amenities`, `rain_policy` (`COVERED`), `opening_hours_by_day`, `ball_provided`/`bibs_provided` de descrições, nomes, flags legadas (`has_parking`/`has_showers`/`has_lighting`), `external_data` e cache de sites oficiais com citação de evidência.
- Normalizar endereços: sincronizar `district` ↔ `neighborhood`, extrair `street` e `number` de `address`, recuperar CEPs faltantes via ViaCEP por cidade/logradouro e geocodificar os 8 locais restantes sem lat/lng + 5 `fields` sem `surface`.
- Aplicar não-destrutivamente em `futebadosparcas` com `--dry-run` obrigatório antes de `--execute` e snapshot antes/depois.

## 2. Sistema Comunitário Vivo de Validação, Correção e Contribuição ("Wiki de Quadras")
- Callables seguras em `functions/src/locations/location-community-ops.ts`:
  - `verifyLocationFreshness`: boleiro valida que os dados conferem (dedup 30 dias em `locations/{id}/verifications/{uid}`, peso/evidência de check-in, incrementa `community_verified_count`, `last_community_verified_at` e `users/{uid}.venue_contributions_count`).
  - `voteLocationCorrection`: votação comunitária (`CONFIRM`/`REJECT`, peso 2x para quem fez check-in no local); consenso seguro (`confirm_weight >= 3 && reject_weight == 0`) em campos não-críticos aplica automaticamente a correção com proveniência `community_consensus` e recalcula completude.
  - `reviewLocationCorrection`: dono/gerente/admin aprova (aplicando no documento) ou rejeita correções pendentes.
  - `submitLocationQuickContribution`: contribuição rápida em lote (até 5 campos faltantes) com aplicação direta para campos vazios quando o contribuidor tem check-in verificado ou é operador/admin.
- UI Web (`LocationCommunityHub.tsx`) com selo de frescor, micro-perguntas de dados faltantes, fila de sugestões votáveis e moderação rápida; frescor exibido também no Android (`LocationDetailScreen.kt`).

## 3. Interação nos Grupos, Resenha, Contas (Cashbox), Utilização & Chamado no WhatsApp
- Motor de mensagens WhatsApp compartilhado: `web/src/utils/groupWhatsApp.ts` + `shared/.../GroupWhatsAppBuilder.kt` (Chamado de Jogo com lista/vagas, Convite de Grupo, Cobrança Individual/Lista de Mensalidade, Prestação de Contas do Caixa, Lembrete de Última Hora).
- Web:
  - `GroupInteractionHub.tsx` integrado ao `GroupDetailScreen.tsx` (barra de Chamado no WhatsApp com preview editável + cópia/envio, pulso de utilização do grupo).
  - `GroupWallTab.tsx`, `WallPostComposer.tsx`, `WallPostCard.tsx`: filtros rápidos (*Tudo*, *Fixados*, *Com Mídia*), busca na resenha, posts fixados em destaque, pílulas de template rápido no compositor e compartilhamento de post no WhatsApp.
  - `CashboxScreen.tsx` + `MonthlyFinancePanel.tsx`: resumo visual de quitação do mês, filtro de busca no histórico, botão *"Cobrar no WhatsApp"* individual/geral e *"Prestação de Contas no WhatsApp"*.
- Android:
  - `GroupWhatsAppBuilder` em Shared KMP + botão *"Chamar no WhatsApp"* no `GroupDetailScreen.kt` e *"Prestação de Contas no WhatsApp"* no `CashboxScreen.kt`.

## 4. Resultado Auditado do Enriquecimento R11 em Produção (`futebadosparcas`)
- Snapshot antes → depois (`490 locations`, `689 fields`, `0` sobrescritas destrutivas):
  - `allowed_footwear`: `0 → 490` (`+490`, 100%)
  - `whatsapp`: `61 → 236` (`+175`, ~3.9x)
  - `amenities`: `92 → 126` (`+34`)
  - `district`: `459 → 475` (`+16`)
  - `cep`: `466 → 477` (`+11`)
  - `latitude` / `longitude`: `482 → 490` (`+8` pares / `+16` campos, 100% geocodificadas!)
  - `active_field_surfaces`: `486 → 490` (`+4`, 100%)
  - `fields[].surface`: `684 → 689` (`+5`, 100%)
  - `street`: `479 → 482` (`+3`), `number`: `451 → 454` (`+3`), `rain_policy`: `44 → 46` (`+2`)
  - **Total líquido em produção**: **+759** campos enriquecidos/corrigidos com proveniência em `external_data.field_provenance`.
  - Completude média: `69.72% → 70.60%`.
