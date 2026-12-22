# Spec: Inteligência Comunitária de Quadras (Community Venue Intelligence)

- **Data**: 2026-12-22
- **Status**: Canonical Contract v1.0
- **Alinhamento**: Estende [`feat-2026-12-12-venues-r11-community-and-group-hub.md`](./feat-2026-12-12-venues-r11-community-and-group-hub.md) e `functions/src/locations/location-community-ops.ts`.
- **Escopo**:
  - Spec & Regras/Índices (`specs/`, `firestore.rules`, `firestore.indexes.json`, `firestore-rules-tests/`)
  - Cloud Functions (`functions/src/locations/location-community-intelligence.ts`, export em `functions/src/index.ts`)
  - Web (`web/src/hooks/`, `web/src/components/locations/`, `web/src/pages/locations/`)
  - Shared KMP & Android (`shared/`, `app/`)
- **Contato oficial para reivindicação de propriedade**: `contato@techfernandes.com.br` (WhatsApp com link pré-preenchido sem número pessoal hardcoded).

---

## 1. Visão Geral

Permite que a comunidade crie, precifique, valide e mantenha viva a base de quadras:
1. **Criação comunitária de quadras** (`COMMUNITY_DRAFT`) com detecção automática de duplicatas (Haversine + nome/cidade normalizados).
2. **Preços comunitários** por modalidade e faixa de horário, com rejeição de outliers (MAD + IQR), decaimento temporal, peso por confiança e peso **2x** para quem possui check-in real.
3. **Validações cruzadas multi-sinal** (atributos + check-in GPS + jogos reais agendados no local) que atualizam campos com proveniência `community_consensus`, recalculam scores (`0..100`) e promovem `COMMUNITY_DRAFT` → `COMMUNITY_VERIFIED`.
4. **Ranking de contribuidores e quadras** (níveis `OLHEIRO`, `BOLEIRO_VERIFICADO`, `CURADOR`, `EMBAIXADOR`).
5. **Reivindicação de propriedade pelo dono** com snapshot de tração real da quadra e canais de contato em um clique (e-mail + WhatsApp).

---

## 2. Enums Canônicos

| Enum | Valores exatos |
|------|----------------|
| `CommunityVenueStatus` | `COMMUNITY_DRAFT`, `COMMUNITY_VERIFIED`, `OFFICIAL` |
| `VenueModality` | `SOCIETY`, `FUTSAL`, `CAMPO`, `AREIA`, `OUTROS` |
| `PriceTimeSlot` | `WEEKDAY_DAY`, `WEEKDAY_NIGHT`, `WEEKEND` |
| `ContributorTier` | `OLHEIRO`, `BOLEIRO_VERIFICADO`, `CURADOR`, `EMBAIXADOR` |
| `PriceConfidenceLevel` | `LOW`, `MEDIUM`, `HIGH` |
| `CrossValidationAttribute` | `price`, `surface`, `lighting`, `cover`, `parking`, `showers`, `hours`, `whatsapp`, `operational_status` |
| `CrossValidationVote` | `CONFIRM`, `REJECT` |
| `OwnershipClaimStatus` | `PENDING_REVIEW`, `CONTACTED`, `APPROVED`, `REJECTED` |
| `OwnershipClaimRole` | `OWNER`, `MANAGER`, `PARTNER`, `AUTHORIZED_REPRESENTATIVE` |

> `VenueModality` espelha `FIELD_TYPES` em `functions/src/locations/location-types-helpers.ts`.

---

## 3. Coleções Firestore & Regras de Segurança

Todas as 4 novas coleções são **server-write only** (`allow write: if false;` — escrita exclusiva via Cloud Functions / Admin SDK):

| Caminho | Read | Write | Finalidade |
|---------|------|-------|------------|
| `locations/{locationId}/price_reports/{reportId}` | `isAuthenticated()` | `false` | Submissões individuais de preço por modalidade/faixa |
| `locations/{locationId}/cross_validations/{validationId}` | `isAuthenticated()` | `false` | Validações cruzadas multi-sinal por atributo |
| `venue_contributor_stats/{uid}` | `isAuthenticated()` | `false` | Reputação, tier, pontos e contadores do contribuidor (sem PII) |
| `location_ownership_claims/{claimId}` | `isAuthenticated() && (isAdmin() || resource.data.get('claimant_uid', null) == userId())` | `false` | Reivindicações de propriedade com dados de contato (PII restrita) |

### 3.1 Campos adicionados em `locations/{locationId}`
- `community_status`: `"COMMUNITY_DRAFT" | "COMMUNITY_VERIFIED" | "OFFICIAL"`
- `created_by_user_id`: `string` (para locais criados pela comunidade)
- `community_pricing`:
  ```ts
  {
    median_hourly: number;
    min_hourly: number;
    max_hourly: number;
    median_per_player?: number | null;
    confidence_score: number; // 0..100
    confidence_level: "LOW" | "MEDIUM" | "HIGH";
    sample_count: number;     // amostras válidas (inliers)
    outlier_count: number;    // outliers descartados
    by_modality: Partial<Record<VenueModality, {
      median_hourly: number;
      min_hourly: number;
      max_hourly: number;
      median_per_player?: number | null;
      sample_count: number;
      confidence_score: number;
      by_time_slot?: Partial<Record<PriceTimeSlot, {
        median_hourly: number;
        sample_count: number;
      }>>;
    }>>;
    updated_at: Timestamp | string;
  }
  ```
- `community_intelligence_score`: `number` (`0..100`)
- `freshness_score`: `number` (`0..100`)
- `freshness_status`: `"FRESH" | "AGING" | "STALE"` (compatível com R11)
- `community_contributors_count`: `number`
- `community_validations_count`: `number`
- `has_active_ownership_claim`: `boolean`

### 3.2 Schemas dos Documentos

#### `locations/{locationId}/price_reports/{reportId}`
```ts
{
  location_id: string;
  reporter_uid: string;
  modality: VenueModality;
  time_slot: PriceTimeSlot;
  hourly_price: number | null;      // BRL, 20..2000
  per_player_price: number | null;  // BRL, 5..300
  players_estimate: number | null;  // 4..40
  has_checkin_evidence: boolean;
  contributor_tier: ContributorTier;
  weight: number;
  notes: string | null;             // max 300 chars
  created_at: Timestamp;
}
```

#### `locations/{locationId}/cross_validations/{validationId}`
```ts
{
  location_id: string;
  validator_uid: string;
  attribute: CrossValidationAttribute;
  vote: "CONFIRM" | "REJECT";
  suggested_value: unknown | null;
  has_checkin_evidence: boolean;
  has_scheduled_game_signal: boolean;
  contributor_tier: ContributorTier;
  weight: number;
  notes: string | null;             // max 300 chars
  consensus_status: "PENDING" | "AUTO_APPROVED" | "REJECTED";
  created_at: Timestamp;
}
```

#### `venue_contributor_stats/{uid}`
```ts
{
  uid: string;
  display_name: string;
  photo_url: string | null;
  points: number;
  trust_score: number;              // 0..100
  tier: ContributorTier;
  accuracy_rate: number;            // 0..1
  accepted_count: number;
  rejected_count: number;
  venues_created: number;
  prices_reported: number;
  validations_count: number;
  updated_at: Timestamp;
}
```

#### `location_ownership_claims/{claimId}`
```ts
{
  location_id: string;
  location_name: string;
  claimant_uid: string;
  owner_name: string;
  role: OwnershipClaimRole;
  phone: string;
  email: string;
  cnpj: string | null;
  proof_note: string | null;        // max 1000 chars
  status: OwnershipClaimStatus;     // inicial: "PENDING_REVIEW"
  traction_snapshot: {
    games_count: number;
    reviews_count: number;
    contributors_count: number;
    intelligence_score: number;
  };
  support_email: "contato@techfernandes.com.br";
  created_at: Timestamp;
  updated_at: Timestamp;
}
```

---

## 4. Callables (`onCall` / `secureCallable`)

Todas exigem autenticação (`requireAuth: true`).

### Tipos Compartilhados de Resposta
```ts
interface ContributorStatsSummary {
  uid: string;
  displayName: string;
  photoUrl: string | null;
  points: number;
  trustScore: number; // 0..100
  tier: ContributorTier;
  accuracyRate: number; // 0..1
  venuesCreated: number;
  pricesReported: number;
  validationsCount: number;
}

interface CommunityPricingModalitySummary {
  medianHourly: number;
  minHourly: number;
  maxHourly: number;
  medianPerPlayer?: number | null;
  sampleCount: number;
  confidenceScore: number;
  byTimeSlot?: Partial<Record<PriceTimeSlot, {
    medianHourly: number;
    sampleCount: number;
  }>>;
}

interface CommunityPricingSummary {
  medianHourly: number;
  minHourly: number;
  maxHourly: number;
  medianPerPlayer?: number | null;
  confidenceScore: number;
  confidenceLevel: PriceConfidenceLevel;
  sampleCount: number;
  outlierCount: number;
  byModality: Partial<Record<VenueModality, CommunityPricingModalitySummary>>;
  updatedAtIso: string;
}

interface VenueIntelligenceRankingItem {
  locationId: string;
  name: string;
  city: string;
  state: string;
  communityStatus: CommunityVenueStatus;
  communityIntelligenceScore: number;
  freshnessScore: number;
  profileCompletenessScore: number;
  sampleCount: number;
  missingFields: string[];
  medianHourlyPrice?: number | null;
}
```

### 4.1 `createCommunityLocation`
- **Request**:
  ```ts
  {
    name: string;                  // 2..120 chars
    city: string;                  // 2..80 chars
    state: string;                 // UF ou estado, 2..40 chars
    address?: string;              // max 200
    neighborhood?: string;         // max 100
    cep?: string;                  // 8 dígitos
    latitude?: number;             // -90..90
    longitude?: number;            // -180..180
    modalities: VenueModality[];   // >= 1
    initialHourlyPrice?: number;   // 20..2000 BRL
    timeSlot?: PriceTimeSlot;      // default WEEKDAY_NIGHT
    hasLighting?: boolean;
    isCovered?: boolean;
    hasParking?: boolean;
    hasShowers?: boolean;
    whatsapp?: string;             // 10..15 dígitos
    phone?: string;                // 10..15 dígitos
    description?: string;          // max 1000
    confirmNotDuplicate?: boolean;
  }
  ```
- **Response**:
  ```ts
  {
    created: boolean;
    duplicateFound: boolean;
    locationId: string | null;
    communityStatus: "COMMUNITY_DRAFT" | null;
    duplicateCandidates: Array<{
      locationId: string;
      name: string;
      city: string;
      state: string;
      address?: string | null;
      distanceMeters?: number | null;
      nameSimilarity: number;      // 0..1
      reason: string;
    }>;
    contributorStats?: ContributorStatsSummary;
  }
  ```

### 4.2 `submitLocationPriceReport`
- **Request**:
  ```ts
  {
    locationId: string;
    modality: VenueModality;
    timeSlot: PriceTimeSlot;
    hourlyPrice?: number;          // 20..2000 BRL
    perPlayerPrice?: number;       // 5..300 BRL
    playersEstimate?: number;      // 4..40 (usado para inferir hora/jogador quando necessário)
    notes?: string;                // max 300
  }
  ```
  > Pelo menos um entre `hourlyPrice` ou `perPlayerPrice` deve ser informado.
- **Response**:
  ```ts
  {
    reportId: string;
    locationId: string;
    hasCheckinEvidence: boolean;
    weight: number;
    communityPricing: CommunityPricingSummary;
    communityIntelligenceScore: number;
    freshnessScore: number;
    pointsAwarded: number;
    contributorStats: ContributorStatsSummary;
  }
  ```

### 4.3 `submitLocationCrossValidation`
- **Request**:
  ```ts
  {
    locationId: string;
    attribute: CrossValidationAttribute;
    vote: "CONFIRM" | "REJECT";
    suggestedValue?: unknown;
    notes?: string;                // max 300
  }
  ```
- **Response**:
  ```ts
  {
    validationId: string;
    locationId: string;
    attribute: CrossValidationAttribute;
    vote: "CONFIRM" | "REJECT";
    hasCheckinEvidence: boolean;
    hasScheduledGameSignal: boolean;
    weight: number;
    confirmWeight: number;
    rejectWeight: number;
    consensusStatus: "PENDING" | "AUTO_APPROVED" | "REJECTED";
    appliedFieldUpdate: boolean;
    promotedToVerified: boolean;
    communityStatus: CommunityVenueStatus;
    communityIntelligenceScore: number;
    freshnessScore: number;
    pointsAwarded: number;
    contributorStats: ContributorStatsSummary;
  }
  ```

### 4.4 `getVenueIntelligenceRankings`
- **Request**:
  ```ts
  {
    city?: string;
    state?: string;
    limit?: number;                // default 10, min 1, max 50
  }
  ```
- **Response**:
  ```ts
  {
    topContributors: ContributorStatsSummary[];
    topVenues: VenueIntelligenceRankingItem[];
    venuesNeedingHelp: VenueIntelligenceRankingItem[];
    generatedAtIso: string;
  }
  ```

### 4.5 `submitLocationOwnershipClaim`
- **Request**:
  ```ts
  {
    locationId: string;
    ownerName: string;             // 2..120 chars
    role: OwnershipClaimRole;
    phone: string;                 // 10..15 dígitos
    email: string;                 // email válido
    cnpj?: string;                 // opcional (14 dígitos se fornecido)
    proofNote?: string;            // max 1000
  }
  ```
- **Response**:
  ```ts
  {
    claimId: string;
    locationId: string;
    status: "PENDING_REVIEW";
    tractionSnapshot: {
      gamesCount: number;
      reviewsCount: number;
      contributorsCount: number;
      intelligenceScore: number;
    };
    supportEmail: "contato@techfernandes.com.br";
    contactSummary: string;
    mailtoUrl: string;
    whatsappUrl: string;
  }
  ```

---

## 5. Fórmulas Estatísticas e de Pontuação

### 5.1 Detecção de Duplicatas (Haversine + Nome/Cidade Normalizados)
- **Normalização de nome**: lowercase, NFD sem acentos, remove pontuação, remove termos genéricos (`arena`, `quadra`, `society`, `futsal`, `centro esportivo`, `clube`, `complexo`), colapsa espaços.
- **Similaridade de nome (`0..1`)**: máximo entre Jaccard de tokens e coeficiente Dice de bigramas.
- **Distância Haversine (metros)** quando ambos possuem `latitude`/`longitude` válidos.
- **Critério de duplicata**:
  - `distanceMeters <= 50`, **ou**
  - `distanceMeters <= 150 && nameSimilarity >= 0.45`, **ou**
  - `sameCity && nameSimilarity >= 0.78`.

### 5.2 Peso das Amostras e Validações
- **Multiplicador de check-in GPS**: `2.0` quando há confirmação com `was_present == true` / `checked_in == true` / `checkedIn == true` no local; caso contrário `1.0`.
- **Peso por tier do contribuidor**:
  - `OLHEIRO`: `1.0`
  - `BOLEIRO_VERIFICADO`: `1.25`
  - `CURADOR`: `1.5`
  - `EMBAIXADOR`: `1.8`
- **Decaimento temporal (preços)**: `recencyDecay(ageDays) = Math.max(0.15, Math.exp(-ageDays / 90))` para amostras com até 365 dias (meia-vida ≈ 62,4 dias).
- **Peso final de preço**: `trustWeight * checkinMultiplier * recencyDecay`.

### 5.3 Rejeição de Outliers (Híbrido MAD + IQR) e Mediana Ponderada
- Para `n < 4`: mantém todas as amostras válidas.
- Para `n >= 4`:
  - **MAD**: `modifiedZ = 0.6745 * |x - median| / MAD`; rejeita se `MAD > 0 && modifiedZ > 3.5`.
  - **IQR**: rejeita se `x < Q1 - 1.5 * IQR` ou `x > Q3 + 1.5 * IQR`.
  - **Guardrail**: nunca descarta mais de 50% das amostras (se ocorrer, mantém a metade mais próxima da mediana).
- **Mediana ponderada**: ordena inliers por preço crescente, soma pesos normalizados e retorna o primeiro preço onde o acumulado atinge `>= 0.5 * totalWeight`.

### 5.4 Confiança do Preço (`0..100`)
- `sampleTerm = min(45, inlierCount * 9)`
- `recencyTerm = min(30, avgRecencyDecay * 30)`
- `spreadTerm = min(25, max(0, 25 * (1 - IQR / max(median, 1))))`
- `confidence_score = round(clamp(0, 100, sampleTerm + recencyTerm + spreadTerm))`
- Níveis: `< 40` → `LOW`, `40..74` → `MEDIUM`, `>= 75` → `HIGH`.

### 5.5 Tiers e Trust Score dos Contribuidores
- **Pontos**:
  - `venues_created`: `+25`
  - `prices_reported`: `+10`
  - `validations_count`: `+8`
  - Bônus consenso aceito: `+15`
- **Taxa de acurácia**: `accepted_count / (accepted_count + rejected_count)` (prior neutro `0.5` quando ainda não há resoluções).
- **Trust Score (`0..100`)**: `round(clamp(0, 100, 20 + min(40, points * 0.15) + accuracy_rate * 40))`.
- **Tiers**:
  - `EMBAIXADOR`: `points >= 500 && trust_score >= 80 && validations_count >= 25`
  - `CURADOR`: `points >= 200 && trust_score >= 68 && validations_count >= 10`
  - `BOLEIRO_VERIFICADO`: `points >= 50 && trust_score >= 52`
  - `OLHEIRO`: padrão

### 5.6 Consenso Cruzado & Promoção `COMMUNITY_DRAFT` → `COMMUNITY_VERIFIED`
- Sinal de jogos agendados (`has_scheduled_game_signal`): `+0.5` de peso adicional na confirmação de `operational_status` quando há jogos registrados na quadra.
- **Consenso automático**: `AUTO_APPROVED` quando `(confirmWeight >= 3.0 && rejectWeight === 0)` ou `(confirmWeight >= 4.0 && confirmWeight / (confirmWeight + rejectWeight) >= 0.75)`. `REJECTED` quando `rejectWeight >= 3.0 && confirmWeight === 0`.
- **Auto-promoção**: `COMMUNITY_DRAFT` promove para `COMMUNITY_VERIFIED` quando:
  - há `>= 2` validadores distintos, **e**
  - (`operational_status` confirmado **ou** soma de peso positivo `>= 4.0`), **e**
  - `community_intelligence_score >= 55`.

### 5.7 `freshness_score` (`0..100`)
Calculado a partir da data mais recente entre `last_community_verified_at`, `community_pricing.updated_at` e última `cross_validations.created_at`:
- `0..7` dias: `100`
- `7..90` dias: decaimento linear `100 → 60`
- `90..180` dias: decaimento linear `60 → 25`
- `> 180` dias: decaimento linear `25 → 0` (piso `0`)
- Sem data: `0`

### 5.8 `community_intelligence_score` (`0..100`)
```text
validationSignal = min(60, validationsCount * 12) + min(40, contributorsCount * 10)
community_intelligence_score = round(clamp(0, 100,
  profileCompletenessScore * 0.35 +
  freshnessScore * 0.25 +
  priceConfidenceScore * 0.20 +
  validationSignal * 0.20
))
```

---

## 6. Índices Compostos Necessários (`firestore.indexes.json`)
- `venue_contributor_stats` (`COLLECTION`): `(tier ASC, points DESC)`, `(trust_score DESC, points DESC)`
- `locations` (`COLLECTION`):
  - `(is_active ASC, community_intelligence_score DESC)`
  - `(is_active ASC, community_intelligence_score ASC)`
  - `(city ASC, community_intelligence_score DESC)`
  - `(city ASC, community_intelligence_score ASC)`
  - `(state ASC, city ASC, community_intelligence_score DESC)`
  - `(community_status ASC, community_intelligence_score DESC)`
- `price_reports` (`COLLECTION`): `(modality ASC, created_at DESC)`, `(modality ASC, time_slot ASC, created_at DESC)`
- `cross_validations` (`COLLECTION`): `(attribute ASC, created_at DESC)`
- `location_ownership_claims` (`COLLECTION`):
  - `(status ASC, created_at DESC)`
  - `(location_id ASC, status ASC, created_at DESC)`
  - `(claimant_uid ASC, created_at DESC)`
