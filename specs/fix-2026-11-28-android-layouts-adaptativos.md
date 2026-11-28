# BUGFIX: Android — telas sem adaptação a tablet/landscape e conteúdo cortado

> **Status:** `FIXED`
> **Severidade:** `MEDIUM`
> **Autor:** Codex (auditoria multi-agente)
> **Data:** 2026-11-28
> **PR:** (a preencher no merge)

---

## 1. Descrição do Bug

### 1.1 Comportamento Atual (Errado)

O projeto tem uma camada adaptativa pronta (`ui/adaptive/`) mas **31 telas não a
usam**. Em tablet/foldable/landscape o resultado é o "tablet esticado": cards e
formulários ocupando 100% da largura, ilegíveis.

Além disso:

1. **`WeeklyRecapScreen`** (retrospectiva semanal): 7 slides em `HorizontalPager`
   com `Column(fillMaxSize)` **sem rolagem** e auto-advance de 5s. Em tela baixa
   (landscape, split-screen) ou `fontScale` ≥ 1.3 o conteúdo é **cortado sem forma
   de alcançar**.
2. **`HomeLoadingState`**: `ShimmerBox` com `height(200.dp)` **antes** de
   `padding(bottom)` — o padding era descontado do próprio shimmer; e a `Column`
   não rolava, então o skeleton passava da tela em 640dp.
3. **`OwnerStatsScreen`**: barras do gráfico com `(value * 70).dp` sem clamp — um
   valor > 1f estourava os 80dp do container e era cortado.
4. **`PlayersGrid`**: breakpoints duplicados via `LocalConfiguration.screenWidthDp`
   em vez de `rememberWindowSizeClass()` (fonte canônica).
5. **`adaptive/LandscapeOptimization.kt`**: duas APIs públicas que **não fazem o
   que prometem** (`OrientationResponsiveGrid` tem o branch de landscape idêntico
   ao portrait; `LandscapeFormLayout` promete duas colunas e cria um `Row` com uma
   única `Column`) e **zero consumidores** — armadilha para o próximo dev.

### 1.2 Comportamento Esperado (Correto)

- Conteúdo centralizado com largura máxima confortável em telas grandes
  (`adaptiveContentWidth()`: 840dp em Medium, 1040dp em Expanded).
- Nenhum slide/elemento cortado — rolagem disponível quando o conteúdo não cabe,
  mantendo a centralização quando cabe.
- Gráficos respeitam os limites do container.
- Grids usam a fonte única de breakpoints.
- APIs mortas removidas.

### 1.3 Passos para Reproduzir

1. Abrir a retrospectiva semanal (`WeeklyRecapScreen`) em landscape → slides cortados.
2. Abrir Perfil → Estatísticas em tablet → cards esticados de ponta a ponta.
3. Abrir "Minhas quadras"/estatísticas de dono com taxa > 100% → barra cortada.
4. Girar para landscape na Home durante o loading → skeleton passa da tela.

### 1.4 Contexto

| Item | Valor |
|------|-------|
| Versão do app | 1.46.0 |
| Dispositivo | Tablets, foldables, landscape |
| Android version | 10+ |
| Frequência | Sempre nas condições acima |
| Impacto em usuários | Parcial (quem usa tela grande/landscape) |

---

## 2. Análise de Causa Raiz

### 2.1 Investigação

Inventário das 69 telas `*Screen.kt` (39.522 linhas): 30 acima de 500 linhas e 31
sem qualquer uso de `rememberWindowSizeClass`/`adaptiveContentWidth`. A camada
adaptativa foi criada e nunca rolloutada nas telas mais antigas.

### 2.2 Causa Raiz

Não existe guard que exija adaptação em telas novas/antigas; cada tela decide por
conta própria (algumas usam `LocalConfiguration`, outras nada).

### 2.3 Arquivos Afetados

| Arquivo | Motivo |
|---------|--------|
| `ui/statistics/WeeklyRecapScreen.kt` | novo `RecapSlide` (scroll + centralização) nos 7 slides |
| `ui/home/HomeScreen.kt` | ordem de modifiers do shimmer + scroll no loading |
| `ui/games/owner/OwnerStatsScreen.kt` | clamp do gráfico de barras |
| `ui/components/lists/PlayersGrid.kt` | breakpoints canônicos |
| `ui/games/teamformation/TeamFormationScreen.kt` | `adaptiveContentWidth` |
| `ui/locations/LocationDetailScreen.kt` | `adaptiveContentWidth` |
| `ui/groups/CreateGroupScreen.kt` | `adaptiveContentWidth` |
| `ui/groups/GroupWallScreen.kt` | `adaptiveContentWidth` |
| `ui/feed/SocialFeedScreen.kt` | `adaptiveContentWidth` |
| `ui/players/NearbyPlayersScreen.kt` | `adaptiveContentWidth` |
| `ui/publicgames/PublicGamesScreen.kt` | `adaptiveContentWidth` |
| `ui/weekly/WeeklyRankingScreen.kt` | `adaptiveContentWidth` |
| `ui/adaptive/LandscapeOptimization.kt` | **removido** (API enganosa, 0 consumidores) |

---

## 3. Solução Proposta

### 3.1 Abordagem

`adaptiveContentWidth()` nas telas full-width; `RecapSlide` local para os slides
do recap (mesmo padrão `BoxWithConstraints` + `heightIn(min = viewport)` do
`LoginScreen`).

### 3.2 Código Antes/Depois

```kotlin
// ANTES (WeeklyRecapScreen) — cortado em tela baixa, sem rolagem
Column(
    modifier = Modifier.fillMaxSize().padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center
) { ... }

// DEPOIS
RecapSlide { ... }   // rola quando não cabe, centraliza quando cabe
```

```kotlin
// ANTES (OwnerStatsScreen) — barra única de 80dp
val height = (value * 70).dp

// DEPOIS
val height = (70 * value.coerceIn(0f, 1f)).dp
```

### 3.3 Riscos e Mitigações

| Risco | Mitigação |
|-------|-----------|
| `adaptiveContentWidth` estreitar conteúdo que precisava ser full-bleed | Aplicado apenas em telas de lista/formulário, nunca em mapa/canvas |
| Remover `LandscapeOptimization.kt` quebrar build | Confirmado 0 referências por grep em todo `app/src` |
| Scroll no slide do recap quebrar o swipe do pager | `verticalScroll` × `HorizontalPager` são eixos distintos |
| `heightIn` + `Arrangement.Center` conflitar | Mesmo padrão já em produção no `LoginScreen` |

---

## 4. Verificação

### 4.1 Testes Adicionados

- [ ] n/a — layout

### 4.2 Testes de Regressão

- [x] `./gradlew :app:compileDebugKotlin`
- [ ] Smoke: recap semanal em landscape e fontScale 1.3 (todos os 7 slides alcançáveis)
- [ ] Smoke: tablet — Perfil/Estatísticas/Formação de times centralizados
- [ ] Smoke: rolagem de swipe entre slides do recap continua funcionando
- [ ] Smoke: loading da Home em landscape

### 4.3 Checklist

- [x] Bug não reproduz mais (validado por código)
- [x] Build passa
- [ ] Testes passam
- [ ] Sem novos warnings no lint
- [ ] Testado em tablet + foldable

---

## 5. Prevenção Futura

### 5.1 Por que não foi pego antes?

Nenhuma tela é testada em tablet/landscape no CI; o app é usado majoritariamente
em celular portrait.

### 5.2 Ações para evitar bugs similares

- [ ] Screenshot test em 360x640, 412x915, 840x1280 e landscape
- [ ] Regra: toda `*Screen.kt` com `LazyColumn`/`Column` deve ter
      `adaptiveContentWidth()` ou justificar full-bleed
- [ ] Manter `adaptive/` só com APIs realmente usadas

---

## Histórico

| Data | Autor | Alteração |
|------|-------|-----------|
| 2026-11-28 | Codex | Bug reportado (auditoria multi-agente) |
| 2026-11-28 | Codex | Análise concluída |
| 2026-11-28 | Codex | Fix implementado |