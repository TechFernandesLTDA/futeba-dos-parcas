# ⚡ Quick Start - Futeba dos Parças

> **Guia rápido para desenvolvedores e LLMs**
> **Última Atualização:** 2026-12-02 | **Versões:** Web 1.64.3 · Android 1.47.0 (build 100) · iOS 1.12.0 (build 35) · Functions 1.19.2 (ver [`versions.json`](versions.json))

---

## 🚀 Setup em 5 Minutos

### 1. Clone e Dependências

```bash
git clone https://github.com/TechFernandesLTDA/futeba-dos-parcas.git
cd futeba-dos-parcas

# Android Studio atual + JDK 21 + Android SDK 37 (compileSdk 37 / targetSdk 36)
```

### 2. Firebase Setup

```bash
# 1. Baixar google-services.json do Firebase Console
cp google-services.json app/

# 2. Configurar local.properties
echo "MAPS_API_KEY=sua_chave_google_maps" >> local.properties
```

### 3. Build & Run

```bash
./gradlew :app:assembleDebug
./gradlew :app:installDebug

# Testes
./gradlew :app:testDebugUnitTest
```

---

## 📂 Estrutura Simplificada

```
├── app/                       # Android app (Jetpack Compose)
│   └── ui/components/modern/  # Componentes UI modernos (NOVO!)
├── shared/                    # Kotlin Multiplatform (business logic)
├── iosApp/                    # iOS app (Swift + KMP)
├── functions/                 # Cloud Functions (TypeScript)
├── specs/                     # Spec-Driven Development (SDD)
├── .claude/                   # Contexto para LLMs
│   ├── PROJECT_CONTEXT.md     # Contexto consolidado
│   └── rules/                 # Padrões de código
├── CLAUDE.md                  # Guia para Claude Code
└── QUICK_START.md             # Este arquivo
```

---

## 🎯 Arquitetura em 30 Segundos

```
UI (Compose) → ViewModel (StateFlow) → UseCase → Repository → Firebase
```

- **UI:** Jetpack Compose Material 3
- **ViewModel:** Koin + StateFlow<UiState>
- **Repository:** Interface (shared) + Impl (androidMain)
- **Firebase:** Firestore, Auth, Storage, Functions, FCM

---

## 🧱 Componentes Modernos (NEW!)

Localizados em `app/ui/components/modern/`:

| Componente | Uso |
|------------|-----|
| **ShimmerLoading** | Loading states com skeleton screens |
| **ErrorState** | Telas de erro com retry (5 tipos) |
| **EmptyState** | Estados vazios com CTA (7 variantes) |
| **LoadingButton** | Botões com loading interno (6 tipos) |
| **AdaptiveNavigation** | Bottom bar / Rail / Drawer (responsivo) |
| **PullToRefreshContainer** | Pull-to-refresh Material 3 |

**Exemplo:**
```kotlin
when (uiState) {
    is Loading -> ShimmerGamesList()
    is Error -> ErrorState(ErrorType.NETWORK, onRetry = { vm.retry() })
    is Empty -> EmptyGamesState(onCreateGame = { nav("create") })
    is Success -> PullToRefreshContainer(vm.isRefreshing, { vm.refresh() }) {
        LazyColumn { items(games) { GameCard(it) } }
    }
}
```

---

## 🔥 Firebase Collections

| Collection | Descrição |
|------------|-----------|
| `users` | Perfis (name, email, role, xp, level) |
| `games` | Partidas (status: SCHEDULED → CONFIRMED → LIVE → FINISHED) |
| `groups` | Grupos de pelada (members, admins) |
| `statistics` | Stats por grupo (gols, assistências, win rate) |
| `season_participation` | Rankings mensais (XP, divisão) |
| `xp_logs` | Histórico de XP |
| `user_badges` | Conquistas desbloqueadas |

---

## 🎮 Sistema de XP

| Ação | XP | Ação | XP |
|------|-----|------|-----|
| Participação | +10 | MVP | +30 |
| Gol | +10 | Vitória | +20 |
| Assistência | +7 | Streak 3 | +20 |
| Defesa (GK) | +8 | Streak 10 | +100 |

**Divisões (League Rating 0–100):** Bronze → Prata → Ouro → Diamante

---

## 🎨 Material 3 Design Tokens

```kotlin
// Cores (seeds canônicas em ThemeConfig.kt / DefaultSeeds, #3933/#3934)
MaterialTheme.colorScheme.primary         // Verde Futeba (#00852A, WCAG AA)
MaterialTheme.colorScheme.secondary       // Azul de destaque (#005FCC, paridade web)
MaterialTheme.colorScheme.tertiary        // Laranja complementar (#FF6D00, distinto)

// Surface hierarchy
surfaceContainerLowest → Low → Container → High → Highest

// Tipografia
typography.displayLarge    // 57sp (hero)
typography.headlineLarge   // 32sp (títulos)
typography.bodyLarge       // 16sp (corpo)
typography.labelLarge      // 14sp (botões)
```

**Regra de Ouro:** NUNCA hardcode cores. Sempre usar `MaterialTheme.colorScheme.*`

---

## ⚙️ Comandos Essenciais

```bash
# Build
./gradlew assembleDebug
./gradlew compileDebugKotlin          # Compile check rápido

# Testes
./gradlew :app:testDebugUnitTest
./gradlew :app:testDebugUnitTest --tests "*.GameViewModelTest"

# Quality
./gradlew lint
./gradlew detekt

# Firebase Functions
cd functions
npm install && npm run build
firebase emulators:start
firebase deploy --only functions

# Git (Conventional Commits)
feat(games): add MVP voting screen
fix(auth): resolve login crash
docs(readme): update setup guide
```

---

## 🚫 Proibições Absolutas

❌ `!!` operator (usar `?.let {}`)
❌ Hardcoded colors/strings
❌ `LiveData` (usar `StateFlow`)
❌ `findViewById()` (usar Compose)
❌ Nested `LazyColumn` (usar `FlowRow`)
❌ Lógica de negócio na UI
❌ Commits sem spec (Spec-Driven Development)

---

## ✅ Checklist de PR

- [ ] Código compila sem erros
- [ ] Testes passam
- [ ] Lint/Detekt OK
- [ ] Funciona portrait/landscape/tablet
- [ ] Touch targets >= 48dp
- [ ] `contentDescription` em ícones
- [ ] Estados: Loading, Empty, Error, Success
- [ ] Sem cores/strings hardcoded
- [ ] Comentários em Português (PT-BR)
- [ ] Spec aprovada (para features/bugfixes)

---

## 📚 Documentação Completa

| Arquivo | Propósito |
|---------|-----------|
| **CLAUDE.md** | Guia completo para desenvolvimento |
| **.claude/PROJECT_CONTEXT.md** | Contexto consolidado para LLMs |
| **.claude/rules/** | Padrões de código (Compose, ViewModels, Firestore, etc.) |
| **specs/** | Especificações de features (SDD) |
| **CONTRIBUTING.md** | Guia de contribuição |

---

## 🆘 Problemas Comuns

### Build falha
```bash
./gradlew clean
./gradlew --stop
./gradlew :app:assembleDebug
```

### Firebase não conecta
```bash
# Verificar google-services.json em app/
# Verificar SHA-1 no Firebase Console
```

### Compose error
```kotlin
// NUNCA aninhar LazyColumn
LazyColumn {
    item {
        LazyColumn { } // ❌ ERRADO
        FlowRow { }    // ✅ CORRETO
    }
}
```

---

## 🔗 Links Rápidos

- [GitHub Repo](https://github.com/TechFernandesLTDA/futeba-dos-parcas)
- [Play Store](https://play.google.com/store/apps/details?id=com.futebadosparcas)
- [Firebase Console](https://console.firebase.google.com/project/futebadosparcas)
- [GitHub Actions](https://github.com/TechFernandesLTDA/futeba-dos-parcas/actions)
- [Material 3](https://m3.material.io/)
- [Compose Samples](https://github.com/android/compose-samples)

---

**Pronto para codar! ⚽🚀**
