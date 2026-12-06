# Spec: 20 Melhorias para Quadras e Motor Multi-Fonte de Enriquecimento

- **Status:** APPROVED (`/goal` solicitado pelo dono do projeto em 2026-12-06)
- **Tipo:** feature transversal (functions, rules/indexes, shared KMP, web, android, pipeline multi-fonte)
- **Escopo:** 20 melhorias estruturadas para `Location` / `Field` + pipeline de cruzamento multi-fonte aplicado nos 243 locais de produção.

## 1. 20 Melhorias Cobertas
1. `opening_hours_by_day` (horários por dia da semana `mon..sun` com intervalos/fechamento explícito).
2. `pricing_rules` por quadra (`FieldPricingRule[]` para avulso/mensalista/nobre/combo).
3. Indicador `isLocationOpenNow` e disponibilidade no dia (`openNow` filter + chip).
4. Agregados de piso e cobertura em `Location` (`active_field_surfaces`, `has_covered_field`) + filtros dedicados.
5. Política de chuva e cancelamento (`rain_policy`: `COVERED`, `FREE_RESCHEDULE`, `CREDIT`, `NO_REFUND`).
6. Avaliações multidimensionais (`rating_pitch`, `rating_lighting`, `rating_facilities`, `rating_service`).
7. Confiabilidade de GPS/check-in (`gps_checkin_reliability`, `recommended_checkin_method`) derivada de `confirmations`.
8. Score de completude da ficha (`profile_completeness_score` 0–100 + `profile_completeness_missing`).
9. Grade visual e slots ocupados incluindo blackouts na `getFieldAvailability` (`source: 'BLACKOUT'`).
10. Bloqueios de manutenção/feriado em `locations/{locationId}/blackouts` via `manageLocationBlackout`.
11. Regras de equipamento por piso em `Field` (`allowed_footwear`, `ball_provided`, `bibs_provided`).
12. Botão/intent WhatsApp pré-preenchido com contexto de local/data/modalidade (`buildWhatsAppVenueUrl`).
13. Poster/QR Code fixo da quadra (`getLocationCheckinQrPayload`) para check-in forte.
14. Crowdsourcing estruturado em `locations/{locationId}/correction_reports` via `submitLocationCorrection` (com flag automática `has_checkin_evidence`).
15. Detecção automática de fechamento/inatividade combinando Google Maps `operational_status`, situação cadastral e queda de partidas em `games`.
16. Deduplicação geoespacial pré-cadastro via Haversine + similaridade de nome/telefone/`placeId` (`findDuplicateLocations`).
17. Categorias estruturadas em fotos (`photo_categories`) e priorização de foto real de quadra na capa.
18. Fluxo de reivindicação rápida de propriedade conectado ao painel de gerenciamento e validação comercial.
19. Painel de demanda local (`getLocationLocalDemand`) para donos de quadra (jogos 30d na cidade/bairro, pico por hora, retenção de grupos).
20. Badge `is_partner_verified` (verificada + ficha >= 85% + atualizada/ativa).

## 2. Motor Multi-Fonte (`scripts/data/enrichment/multi_source_enricher.py`)
- Cruza 5 camadas de evidência:
  1. Datasets curados (`scripts/data/venues-*.json`) + `maps-evidence-r9.jsonl`
  2. OpenStreetMap local (`scripts/data/osm-candidates/*.json`) + Overpass/Nominatim fallback
  3. ViaCEP + BrasilAPI CEP v2 (CEP, rua, bairro, cidade, UF, `time_zone` por UF e geocoordenadas faltantes)
  4. Sites oficiais (`website` -> JSON-LD `SportsActivityLocation`/`LocalBusiness`, WhatsApp `wa.me`, `@instagram`, telefone, horários, comodidades, piso e política de chuva com `evidence_quote` literal obrigatória)
  5. Telemetria interna do Futeba (`games`, `confirmations`, `reviews`)
- Entity Resolution por score `0..100` (`>= 85` auto-merge, `65..84` revisão manual, `< 65` descarta).
- Hierarquia por campo preservando travas `locked == true` de donos verificados e registrando proveniência em `external_data.field_provenance`.
