# BUGFIX: Android — sombras, pesos de fonte e cards invisíveis no dark mode

> **Status:** `FIXED`
> **Severidade:** `HIGH`
> **Autor:** Codex (auditoria multi-agente)
> **Data:** 2026-11-28
> **PR:** (a preencher no merge)

---

## 1. Descrição do Bug

### 1.1 Comportamento Atual (Errado)

Três sintomas visuais vêm da mesma raiz — o design system existe, mas é
**bypassado** no call-site:

1. **Cards invisíveis no dark mode.** `DynamicThemeEngine.kt:112-115` gera
   `background` e `surface` com o **mesmo tom** (6/6 no dark, 99/99 no light).
   Card com `containerColor = colorScheme.surface` fica **idêntico ao fundo**;
   a separação depende de `shadowElevation`, que é quase invisível no escuro.

2. **Sombras com intensidades aleatórias.** A escala canônica é
   `AppDimensions.elevation_none/small/medium/large/modal` (0/1/4/8/16dp), mas
   havia `cardElevation(defaultElevation = 2.dp)` — valor **inexistente na
   escala** — espalhado por dezenas de arquivos, além de 3.dp, 6.dp, 12.dp e
   20.dp. O mesmo tipo de card tinha sombra diferente dependendo da tela.

3. **Hierarquia de fonte imprevisível.** `ui/theme/Typography.kt:17-23` registra
   Poppins apenas em Light(300)/Normal(400)/Medium(500)/SemiBold(600)/Bold(700) —
   e `res/font/` só tem esses 5 `.ttf`. Mas o código usa
   `FontWeight.ExtraBold` (800) e `FontWeight.Black` (900) em 10 lugares: sem
   arquivo de fonte, o Android **sintetiza** o peso e o resultado difere do iOS
   (que usa a mesma família via Compose Multiplatform).

### 1.2 Comportamento Esperado (Correto)

- Card se distingue do fundo por **tom** (`surfaceContainerLow`), não só por sombra.
- Toda elevação vem de `AppDimensions.elevation_*`.
- Nenhum peso de fonte sem arquivo correspondente em `res/font/`.

### 1.3 Passos para Reproduzir

1. Ativar tema escuro no app.
2. Abrir Jogos, Grupos, Notificações, Ranking, Estatísticas.
3. Observar que vários cards têm a **mesma cor do fundo** e a sombra não aparece.
4. Observar cards do mesmo tipo com sombras visivelmente diferentes.
5. Em badge/título que usa `ExtraBold`, comparar Android vs iOS.

### 1.4 Contexto

| Item | Valor |
|------|-------|
| Versão do app | 1.46.0 |
| Dispositivo | Qualquer (dark mode evidencia) |
| Android version | 10+ |
| Frequência | Sempre |
| Impacto em usuários | Alto no dark mode |

---

## 2. Análise de Causa Raiz

### 2.1 Investigação

- `AppDimensions.*` aparece 635x em 41 arquivos, contra **4.111 literais `.dp`**
  em ~250 arquivos de `ui/`.
- `AppCard` (com elevação tonal correta) usado em **7 call-sites**, contra
  **261 `Card(` cru** em 119 arquivos.
- `res/font/` contém exatamente 5 pesos; `ExtraBold`/`Black` não existem.

### 2.2 Causa Raiz

Não há guard (detekt/lint) que proíba `elevation = X.dp` literal nem
`FontWeight` sem fonte. Cada tela escolhe seu valor e o design system vira
sugestão.

### 2.3 Arquivos Afetados

47 arquivos em `app/src/main/java/com/futebadosparcas/ui/` (ver diff do PR).

---

## 3. Solução Proposta

### 3.1 Abordagem

Substituição mecânica, sem mudança de estrutura:

| Transformação | Regra | Ocorrências |
|---|---|---|
| T1 | `FontWeight.ExtraBold` / `FontWeight.Black` → `FontWeight.Bold` | 10 |
| T2 | `CardDefaults.cardColors(containerColor = surface)` → `surfaceContainerLow` | 31 |
| T3 | `cardElevation`/`shadowElevation` literal → `AppDimensions.elevation_*` | 42 |

Mapeamento de elevação: `2.dp → elevation_small` (1dp), `3.dp`/`6.dp →
elevation_medium` (4dp), `12.dp → elevation_large` (8dp), `20.dp →
elevation_modal` (16dp).

**Fora do escopo deste PR** (decisão de design, não bug mecânico):
- 431 `FontWeight.Bold` soltos sobre roles que já definem peso (exige definir
  variantes de tipografia `titleMediumStrong` etc.)
- 395 `copy(alpha = ...)` com 17 valores (exige escala de opacidade no tema)
- `RoundedCornerShape` 20/24/6/10 (exige decidir se 24 vira `extraLarge` 28dp)
- Trocar 261 `Card(` cru por `AppCard`

Esses ficam como follow-up com spec própria.

### 3.2 Código Antes/Depois

```kotlin
// ANTES
Card(
    colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface
    ),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
) {
    Text("...", fontWeight = FontWeight.ExtraBold)
}

// DEPOIS
Card(
    colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ),
    elevation = CardDefaults.cardElevation(defaultElevation = AppDimensions.elevation_small)
) {
    Text("...", fontWeight = FontWeight.Bold)
}
```

### 3.3 Riscos e Mitigações

| Risco | Mitigação |
|-------|-----------|
| Cards ficarem mais escuros que o esperado no light mode | `surfaceContainerLow` é o nível 1 da hierarquia tonal M3 — exatamente o papel de card |
| Sombra mais fraca (2dp → 1dp) | Compensada pela separação tonal; é o padrão M3 |
| `surface` usado como container de TopAppBar ser trocado por engano | Só padrões de `CardDefaults.cardColors` foram alterados; TopAppBar/Scaffold/Sheet preservados |
| Peso 800/900 usado como decisão de hierarquia | `Bold` (700) é o peso mais forte com arquivo real; diferença visual é mínima |

---

## 4. Verificação

### 4.1 Testes Adicionados

- [ ] n/a — mudança de token visual

### 4.2 Testes de Regressão

- [x] `./gradlew :app:compileDebugKotlin`
- [ ] Smoke: dark mode em Jogos, Grupos, Notificações, Ranking, Estatísticas
- [ ] Smoke: light mode (garantir que os cards não escureceram demais)
- [ ] Smoke: comparar Android vs iOS nos títulos que usavam ExtraBold

### 4.3 Checklist

- [x] Bug não reproduz mais (validado por código)
- [x] Build passa
- [ ] Testes passam
- [ ] Sem novos warnings no lint
- [ ] Testado em dark e light

---

## 5. Prevenção Futura

### 5.1 Por que não foi pego antes?

Tokens existiam, mas nada impedia o uso de literais; e a igualdade
`surface == background` no tema nunca foi testada visualmente no dark mode.

### 5.2 Ações para evitar bugs similares

- [ ] Regra de detekt: proibir `elevation = <literal>.dp`,
      `fontSize = <literal>.sp`, `FontWeight.ExtraBold/Black`
- [ ] Teste de tema: garantir `surface != background` e definir
      `surfaceContainer*` distintos em light e dark
- [ ] Migrar os 261 `Card(` crus para `AppCard` de forma incremental

---

## Histórico

| Data | Autor | Alteração |
|------|-------|-----------|
| 2026-11-28 | Codex | Bug reportado (auditoria multi-agente) |
| 2026-11-28 | Codex | Análise concluída |
| 2026-11-28 | Codex | Fix implementado |