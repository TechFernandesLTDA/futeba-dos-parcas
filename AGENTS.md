# AGENTS.md

> Quick-reference for AI coding assistants. For full context, read [CLAUDE.md](CLAUDE.md).

---

## Repo facts (non-obvious)

- **Public** repo (`TechFernandesLTDA/futeba-dos-parcas`). Firebase projects and connected environments still require explicit authorization.
- **Squash-merge only** on `master`. `delete_branch_on_merge: true`.
- **Branch protection**: PR + 4 CI gates required; human/CODEOWNERS review is advisory (0 approvals required); no force-push or deletions.
- **Dependabot**: monthly schedule, limit 2 PRs, label `dependencies`. Auto-bump PRs get closed — deps handled in batch via `npm audit fix`.
- **Node 22** required (see `.nvmrc`). Use `nvm use` before working in `web/` or `functions/`.
- **Current versions** (`versions.json` is source of truth): Web `1.64.3`, Android `1.47.0` (build `100`), iOS `1.12.0` (build `35`), Functions `1.19.2`.
- **XP constants** (`shared/xp-constants.json` is source of truth): Participation `+10`, Goal `+25`, Assist `+20`, Save `+15`, Clean Sheet `+15`, Win `+30`, Draw `+10`, MVP `+50`, Bola Murcha `-10`, max per game `500`.
- **Firebase Hosting URL**: `https://futebadosparcas.com.br` (SPA, all routes → `/index.html`).
- **Release discipline is mandatory**: any user-visible deploy must keep platform versioning, About/Sobre metadata, release notes, `CHANGELOG.md`, GitHub tag/release, and relevant README/docs in sync.
- **Mobile UX/UI standard (2026–2027)**: toda mudança Android (`:app`) ou iOS (`:composeApp` / `iosApp/`) deve seguir [`REQUISITOS_UX.md`](REQUISITOS_UX.md) (navegação 3–5 abas, adaptativo `>= 600dp`, edge-to-edge, voltar preditivo/swipe, alvos `>= 48dp`/`44pt`, WCAG 2.2 AA e estados completos).

---

## Commands you MUST get right

### Web (`web/`)
```bash
cd web
npm run build          # tsc && vite build  (TYPE-CHECK FIRST)
npm run dev            # Vite dev server (port 5173)
npm run lint           # ESLint
npx firebase deploy --only hosting --project futebadosparcas
```

### Android & KMP / iOS (root)
```bash
./gradlew :app:assembleDebug                # Full Android build
./gradlew :app:compileDebugKotlin           # Fast syntax check (use for quick iterations)
./gradlew :app:testDebugUnitTest            # All unit tests
./gradlew :app:testDebugUnitTest --tests "*.ClassName.methodName"  # Single test
./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64          # iOS framework (Apple Silicon)
./gradlew lint                              # Android lint
./gradlew detekt                            # Static analysis
```

### Cloud Functions (`functions/`)
```bash
cd functions
npm run build         # tsc
npm run lint          # ESLint
npx jest --no-coverage                    # All tests
npx jest --testNamePattern="test name"    # Single test
```

### GitHub
```bash
gh pr list --repo TechFernandesLTDA/futeba-dos-parcas
gh pr close <N> --repo TechFernandesLTDA/futeba-dos-parcas -c "reason"
gh api repos/TechFernandesLTDA/futeba-dos-parcas/branches --jq '.[].name'
```

---

## Release/versioning checklist (mandatory)

- **Before deploying anything user-visible**, decide whether this is a release. If yes, update versioning for every affected platform (`web`, `android`, `ios`, `functions`) via `versions.json` and the platform-native file using `scripts/bump-version.js` where applicable.
- **Web is especially important**: keep `versions.json`, `web/package.json`, release notes, About/Sobre UI metadata, `CHANGELOG.md`, and deployed Hosting bundle aligned.
- **Release notes are source of truth**: add/update `release-notes/<platform>/<version>.md`, then run `node scripts/release-notes.js validate`, `changelog`, and `bundle` before the release PR.
- **GitHub hygiene is required**: every release must have a clean PR, Conventional Commit title, linked issue(s), green CI, squash merge, version tag (`vX.Y.Z` or the repo convention), and GitHub Release notes.
- **Docs must not drift**: update `README.md`, platform README, `docs/RELEASE_PROCESS.md`, or user-facing docs whenever behavior, setup, deployment, or release process changes.
- **Do not deploy silently**: after deploy, report the exact platform(s), version(s), tag/release status, changelog/release-notes status, URL(s), and remaining follow-ups.

---

## Architecture: what lives where

| Layer | Android (`:app`) | iOS (`:composeApp` + `iosApp/`) | Web (`web/`) |
|-------|------------------|---------------------------------|--------------|
| UI | `app/.../ui/<feature>/` (Compose) | `composeApp/src/commonMain/.../compose/` (Compose Multiplatform + SwiftUI shell in `iosApp/`) | `web/src/pages/<feature>/` (React) |
| State | `app/.../ui/<feature>/<Feature>ViewModel.kt` | `composeApp/src/commonMain/.../` | `web/src/hooks/use<Feature>.ts` + TanStack Query |
| Domain | `shared/src/commonMain/` (KMP) | `shared/src/commonMain/` (KMP) | N/A (Firestore-only) |
| Data | `shared/src/androidMain/` + `nativeAndAndroidMain/` | `shared/src/iosMain/` + `nativeAndAndroidMain/` | `web/src/services/firebase.ts` |
| DI | Koin modules at `app/.../di/koin/` | Koin / `SharedModuleFactory` | React Context at `web/src/contexts/` |

**Key boundaries**:
- Web app does NOT use the KMP `:shared` module. All Firebase queries are via `web/src/hooks/` → `web/src/services/firebase.ts`.
- `archive/backend/` is an 🗄️ **ARCHIVED/dormant** Express.js + TypeORM + PostgreSQL REST API, **with zero consumers** (web/Android/iOS all use Firestore + Cloud Functions directly). Audit decision #1356 (2026-05-19) → archived. Distinct from `functions/` (the real Firebase Cloud Functions backend). Do not develop here without an SDD spec; do not treat as production.

---

## Web patterns (discovered by audit — DO NOT REPEAT THESE BUGS)

### Firebase writes
- **Always** wrap `addDoc`/`setDoc`/`updateDoc`/`deleteDoc` in `try/catch` with `showError()` toast.
- **Always** add `disabled={loading}` + `CircularProgress` to submit buttons.
- **Always** use `serverTimestamp()` (NOT `Timestamp.now()` or `new Date()`).
- **Always** use `writeBatch()` for multi-document atomic operations (member removal, group deletion).
- **Always** validate inputs (non-empty, non-whitespace, positive numbers).
- **Never** use `navigate(-1)` after destructive ops — use `navigate('/')`.

### Hooks
- **Never** put inline functions/arrays in `useEffect`/`useCallback` deps — use `useRef` instead.
- **Never** fire-and-forget async calls in `useEffect` — add `cancelled` flag or `AbortController`.
- **Always** add error callbacks to `onSnapshot()` listeners.
- **Always** expose `loading` and `error` from every hook.

### Colors / Theme
- **Never** hardcode `'white'`, `'#fff'`, `'red'`, hex values in `sx=` — use `theme.palette.*`.
- **Never** use `alpha('#fff', ...)` — use `alpha(theme.palette.common.white, ...)`.
- **Always** define dark-mode palette variants for `error`, `warning`, `success`, `info`.
- Gamification colors (`gold`, `silver`, `bronze`, `level`) live in `web/src/theme/index.ts` as `gamificationColors`.

### Auth
- `useAuth()` returns `{ user, firebaseUser, signIn, signOut, signInWithGoogle, updateUserProfile }`.
- `updateUserProfile()` MUST write to BOTH Firebase Auth (`updateProfile`) AND Firestore (`updateDoc` on `users/{uid}`).
- `onAuthStateChanged` fires on every token refresh — compare UIDs to avoid loading flash.
- `auth/popup-closed-by-user` is NOT an error — silently return.

### CPF validation (critical constraint)
- The CPF check-digit algorithm is implemented in **3 places**: `functions/src/validation/cpf.ts`, `web/src/utils/cpfValidator.ts`, and `shared/.../CpfValidator.kt`.
- **All three MUST stay in sync.** If the algorithm changes, update all three simultaneously.
- The formula `(sum * 10) % 11` (with `10 → 0`) is mathematically equivalent to the standard `11 - (sum % 11)` algorithm.

### States every screen must handle
```typescript
// Loading → ShimmerLoading or LoadingState
// Error   → Alert with retry button
// Empty   → EmptyState with icon + message
// Success → normal render
```

### Toast system
- Only `ToastProvider` from `web/src/contexts/ToastContext.tsx` — ONE toast system.
- Use `const { showSuccess, showError } = useToast();`
- `react-hot-toast` was REMOVED. Do NOT re-add it.

---

## Common gotchas

- **Stale `.tsbuildinfo`**: If TSC reports errors in files that don't exist, delete `web/tsconfig.tsbuildinfo` and `web/dist/`.
- **Firestore `whereIn`**: Limited to 10 items. Batch in chunks.
- **`ListItemSecondaryAction`**: Deprecated in MUI v5. Use `secondaryAction` prop on `ListItem`.
- **`Divider`**: Deprecated. Use `HorizontalDivider` (Compose) or `<Divider />` (MUI — still valid).
- **Lazy imports in `App.tsx`**: All 83 lazy screens (across 93+ routes) use `React.lazy(() => import(...).then(m => ({ default: m.X })))`.
- **Commit conventions**: Conventional Commits (`feat:`, `fix:`, `chore:`, `docs:`). Enforced by `commitlint.config.js`.

---

## Key files (quick find)

| Purpose | Path |
|---------|------|
| Project map | `docs/PROJECT_MAP.md` |
| LM workspace guide | `docs/LLM_WORKSPACE_GUIDE.md` |
| Agent usage | `docs/AGENT_OPERATING_MODEL.md` |
| QA smoke matrix | `docs/QA_SMOKE_MATRIX.md` |
| Requisitos UX/UI mobile (2026–2027) | `REQUISITOS_UX.md` |
| Android entry | `app/src/main/java/com/futebadosparcas/ui/main/MainActivityCompose.kt` |
| Android navigation | `app/src/main/java/com/futebadosparcas/ui/navigation/AppNavGraph.kt` |
| iOS CMP entry | `composeApp/src/commonMain/kotlin/com/futebadosparcas/compose/App.kt` |
| Web entry | `web/src/main.tsx` |
| Web routes | `web/src/App.tsx` (83 lazy screens / 93 routes) |
| Web theme | `web/src/theme/index.ts` |
| Web hooks | `web/src/hooks/` |
| Web types | `web/src/types/` (game, user, group, gamification, location) |
| Web services | `web/src/services/firebase.ts` |
| Spec templates | `specs/_TEMPLATE_FEATURE_MOBILE.md`, `_TEMPLATE_BUGFIX_MOBILE.md` |
| Decision log | `specs/DECISIONS.md` |
| CI workflows | `.github/workflows/` (32 workflows) |
| Cloud Functions | `functions/src/index.ts` (main entry) |
