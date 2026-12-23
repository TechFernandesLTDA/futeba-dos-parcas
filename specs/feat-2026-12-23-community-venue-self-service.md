# Spec: Comunidade Autossuficiente de Quadras (Community Venue Self-Service)

- **Data**: 2026-12-23
- **Status**: Canonical Contract v1.0
- **Alinhamento**: Estende [`feat-2026-12-22-community-venues-intelligence.md`](./feat-2026-12-22-community-venues-intelligence.md) e `functions/src/locations/location-community-intelligence.ts`.
- **Objetivo**: Tornar a comunidade completamente autossuficiente para convidar, conversar, criar grupos a partir de qualquer quadra, e preencher, validar, corrigir e enviar/moderar fotos das quadras — sem depender de aprovação manual do administrador para o dia a dia.

---

## 1. Escopo

1. **Storage** (`storage.rules`): novo path `locations/{locationId}/community_photos/{userId}/{fileName}` (máx. 5 MB, imagem raster, criação imutável pelo próprio `userId`).
2. **Firestore** (`firestore.rules` + `firestore.indexes.json`): 2 novas subcoleções server-write-only sob `locations/{locationId}`:
   - `locations/{locationId}/community_photos/{photoId}` (`read: isAuthenticated()`, `write: false`)
   - `locations/{locationId}/community_posts/{postId}` (`read: isAuthenticated()`, `write: false`)
3. **Cloud Functions** (`functions/src/locations/location-community-self-service.ts`):
   - `submitCommunityVenuePhoto`
   - `voteCommunityVenuePhoto`
   - `postVenueCommunityMessage`
   - `reactVenueCommunityMessage`
4. **Web** (`useVenueSelfService.ts`, `VenueCommunitySelfServiceHub.tsx`, `LocationDetailScreen.tsx`, `CreateGroupScreen.tsx`):
   - Galeria + upload + votação/auto-promoção de fotos da comunidade.
   - Mural/Resenha ao vivo da quadra (`RESENHA`, `VAGA_ABERTA`, `ALERTA_QUADRA`, `CONVITE_GRUPO`) com curtir e automoderação por 3 sinalizações.
   - Criação de grupo em 1 clique pré-preenchida (`/group/create?locationName=...&city=...`), convite via WhatsApp e cópia do link da quadra.
5. **Android & iOS CMP**:
   - `CommunityVenueIntelligenceService.kt` (via Koin para `FirebaseFirestore` e `FirebaseStorage`, nunca `getInstance()`).
   - `VenueCommunitySelfServiceCard.kt` integrado ao `LocationDetailScreen.kt` + `LocationDetailViewModel.kt`.
   - `composeApp/.../RouteOverviewScreens.kt` atualizado com visão de autogestão comunitária no iOS.

---

## 2. Enums Canônicos

| Enum | Valores |
|------|---------|
| `CommunityPhotoCategory` | `EXTERIOR`, `PITCH`, `LIGHTING`, `LOCKER_ROOM`, `PARKING`, `PRICE_BOARD`, `OTHER` |
| `CommunityPhotoStatus` | `PENDING`, `APPROVED`, `REJECTED` |
| `VenueCommunityPostType` | `RESENHA`, `VAGA_ABERTA`, `ALERTA_QUADRA`, `CONVITE_GRUPO` |
| `VenueCommunityPostStatus` | `ACTIVE`, `HIDDEN_BY_COMMUNITY` |
| `VenueCommunityPostAction` | `LIKE`, `FLAG` |

---

## 3. Regras de Negócio & Segurança

### 3.1 `submitCommunityVenuePhoto`
- Valida `photoUrl` / `storagePath` garantindo pertencimento estrito a `locations/${locationId}/community_photos/${uid}/`.
- Limite: **5 fotos/usuário/dia por local**.
- Evidência de check-in GPS ou tier `CURADOR`/`EMBAIXADOR` concede peso `2` e **auto-aprovação imediata** (`APPROVED`), promovendo a URL para `locations/{locationId}.photos` (dedup, máx. 20) e `photo_url` se vazio.
- Sem evidência de check-in (tier `OLHEIRO`/`BOLEIRO_VERIFICADO`): inicia como `PENDING` aguardando consenso (`confirm_weight >= 3`).
- Pontos: `+15` em `venue_contributor_stats/{uid}` (`photos_submitted`), mais atualização de `freshness_score` / `freshness_status`.

### 3.2 `voteCommunityVenuePhoto`
- Bloqueia autovoto (`uploader_uid === uid`).
- Mapa `voters[uid]` idempotente (permite trocar voto sem duplicar contagem).
- Peso `2` para votante com check-in GPS ou tier `CURADOR`/`EMBAIXADOR`; senão `1`.
- Se `confirm_weight >= 3`: `status = APPROVED`, promove URL para `locations/{locationId}.photos` (máx. 20) e capa se vazia, `+10` bônus ao uploader.
- Se `reject_weight >= 3`: `status = REJECTED`, remove URL de `locations/{locationId}.photos` se estiver presente.
- Pontos: `+5` ao votante.

### 3.3 `postVenueCommunityMessage`
- Tipos: `RESENHA`, `VAGA_ABERTA`, `ALERTA_QUADRA`, `CONVITE_GRUPO`.
- Mensagem: `5..600` caracteres (trimmed). Campos opcionais `linkedGroupId` e `linkedGroupName`.
- Limite: **10 mensagens/usuário/dia** (global por usuário no local).
- Pontos: `+5` ao autor, atualiza `freshness_status` / `freshness_score`.

### 3.4 `reactVenueCommunityMessage`
- `LIKE`: alterna `uid` em `liked_by` e recalcula `likes_count`.
- `FLAG`: impede sinalizar o próprio post; adiciona `uid` em `flagged_by` e recalcula `flags_count`. Com **`flags_count >= 3`**, transita automaticamente para `HIDDEN_BY_COMMUNITY`.

---

## 4. Índices Compostos (`firestore.indexes.json`)
- `community_photos`: `(status ASC, created_at DESC)`
- `community_posts`: `(status ASC, created_at DESC)`
- `community_posts`: `(status ASC, type ASC, created_at DESC)`
