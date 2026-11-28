# BUGFIX: Android — faixa fantasma da bottom bar, abas ambíguas e FAB sobre a lista

> **Status:** `FIXED`
> **Severidade:** `HIGH`
> **Autor:** Codex (auditoria multi-agente)
> **Data:** 2026-11-28
> **PR:** (a preencher no merge)

---

## 1. Descrição do Bug

### 1.1 Comportamento Atual (Errado)

1. **Faixa branca de ~80dp no rodapé de TODAS as telas secundárias**
   (`GameDetail`, `GroupDetail`, `Cashbox`, `Notifications`, `Preferences`,
   `Ranking`, ...). `MainActivityCompose.kt:551` fazia
   `destinations = if (showNavigation) navDestinations else emptyList()`.
   O `NavigationSuiteScaffold` **sempre** compõe e posiciona a suíte (mesmo com a
   lista de itens vazia) e reserva `navigationPlaceable.height` no conteúdo.
   Resultado: espaço morto na base + último item da lista cortado.

2. **Abas raiz com botão de voltar.** `Groups` é aba da bottom nav
   (`MainActivityCompose.kt:626`) mas renderiza `navigationIcon` de voltar
   (`GroupsScreen.kt:179`). `Ranking` também é aba (`:634`) e é registrado dentro
   do `SecondaryScreenWrapper`, que injeta seta de voltar (`AppNavGraph.kt:620`).
   Home, Jogos e Perfil não têm seta — inconsistência visível.

3. **Metadado `Screen.isRoot` mentindo.** `Players` e `League` marcados
   `isRoot = true` (não são abas); `Groups` e `Ranking` não marcados (são abas).

4. **FAB cobrindo o último item** em Jogos, Grupos e Notificações. O `Scaffold`
   do Material 3 não reserva espaço para o FAB e as listas usavam
   `contentPadding` sem folga inferior.

5. **Rótulos da bottom nav congelados** após troca de idioma em runtime:
   `remember { listOf(...) }` sem chaves capturava os `stringResource`.

### 1.2 Comportamento Esperado (Correto)

- Telas secundárias ocupam 100% da altura útil (sem faixa morta).
- Abas raiz nunca exibem seta de voltar.
- Último item de qualquer lista com FAB permanece visível.
- Rótulos acompanham o idioma do sistema imediatamente.

### 1.3 Passos para Reproduzir

1. Home → abrir um jogo (`GameDetail`) → observar a faixa branca na base e que
   o último card da lista não pode ser totalmente rolado.
2. Tocar na aba "Grupos" → observar a seta de voltar no canto superior esquerdo.
3. Tocar na aba "Ranking" → mesma seta.
4. Aba Jogos → rolar até o fim → o card do último jogo fica sob o FAB "+".
5. Trocar o idioma do sistema com o app aberto → rótulos da bottom nav não mudam.

### 1.4 Contexto

| Item | Valor |
|------|-------|
| Versão do app | 1.46.0 |
| Dispositivo | Qualquer |
| Android version | 10+ |
| Frequência | Sempre |
| Impacto em usuários | 100% (item 1 aparece em toda navegação para detalhe) |

### 1.5 Screenshots / Logs

```
MainActivityCompose.kt:551
        destinations = if (showNavigation) navDestinations else emptyList(),
```

---

## 2. Análise de Causa Raiz

### 2.1 Investigação

Confirmado no fonte da `material3-adaptive-navigation-suite 1.4.0` (`javap`): a
suíte de navegação é composta incondicionalmente e o layout reserva a altura do
`navigationPlaceable`; não existe `isEmpty()` no caminho de render. A API correta
para esconder é `NavigationSuiteScaffoldState` (`hide()`/`show()`), disponível
desde 1.3.0.

### 2.2 Causa Raiz

Esvaziar a lista de destinos foi usado como "desligar a bottom bar", o que a
biblioteca não suporta. Isso deixou uma barra vazia de 80dp montada em todas as
telas não-raiz.

### 2.3 Arquivos Afetados

| Arquivo | Motivo |
|---------|--------|
| `ui/components/modern/AdaptiveNavigation.kt` | esconder via `state` em vez de lista vazia |
| `ui/main/MainActivityCompose.kt` | passar `visible = showNavigation`; chaves do `remember` dos rótulos |
| `ui/navigation/AppNavGraph.kt` | `isRoot` correto; `showBackButton`; remover `onBackClick` de Groups |
| `ui/groups/GroupsScreen.kt` | sem `navigationIcon` de voltar; padding do FAB |
| `ui/games/GamesScreen.kt` | padding inferior do FAB nas duas listas |
| `ui/notifications/NotificationsScreen.kt` | padding inferior do FAB "Limpar tudo" |
| `ui/theme/AppDimensions.kt` | token `fab_clearance` (88dp) |

---

## 3. Solução Proposta

### 3.1 Abordagem

`AdaptiveNavigationScaffold` ganha `visible: Boolean = true` e dirige
`rememberNavigationSuiteScaffoldState()` com `show()`/`hide()` em
`LaunchedEffect`. Os destinos são **sempre** passados.
Token `fab_clearance` centraliza a folga de 88dp usada pelas listas com FAB.

### 3.2 Código Antes/Depois

```kotlin
// ANTES — barra vazia de 80dp montada em toda tela secundária
destinations = if (showNavigation) navDestinations else emptyList(),

// DEPOIS
destinations = navDestinations,
visible = showNavigation,
```

```kotlin
// ANTES
contentPadding = PaddingValues(vertical = 8.dp) // FAB já é posicionado pelo Scaffold

// DEPOIS
contentPadding = PaddingValues(top = 8.dp, bottom = AppDimensions.fab_clearance)
```

### 3.3 Riscos e Mitigações

| Risco | Mitigação |
|-------|-----------|
| Animação de esconder/mostrar a barra a cada navegação | `initialValue` já nasce `Hidden` em telas secundárias (sem flash) |
| `hide()` não liberar espaço na versão da lib | Validado contra o fonte 1.4.0 (`isVisible` decide a reserva) |
| Remover seta de Groups quebrar fluxo vindo da Home | Bottom nav continua visível; voltar do sistema funciona |
| `AppDimensions.fab_clearance` divergir do tamanho real do FAB | 88dp = 56dp FAB + 16dp margem + 16dp folga |

---

## 4. Verificação

### 4.1 Testes Adicionados

- [ ] n/a — mudança de layout/navegação

### 4.2 Testes de Regressão

- [x] `./gradlew :app:compileDebugKotlin`
- [ ] Smoke: Home ↔ Jogos ↔ Grupos ↔ Ranking ↔ Perfil (barra aparece/some corretamente)
- [ ] Smoke: GameDetail/GroupDetail/Cashbox sem faixa morta na base
- [ ] Smoke: rolar até o fim em Jogos, Grupos e Notificações (>20 itens)
- [ ] Smoke: trocar idioma com o app aberto

### 4.3 Checklist

- [x] Bug não reproduz mais (validado por código)
- [x] Build passa
- [ ] Testes passam
- [ ] Sem novos warnings no lint
- [ ] Testado em múltiplos dispositivos/versões Android

---

## 5. Prevenção Futura

### 5.1 Por que não foi pego antes?

Não há teste de UI de navegação; o `emptyList()` parecia uma solução óbvia e o
espaço reservado não aparecia em screenshot estático.

### 5.2 Ações para evitar bugs similares

- [ ] Teste instrumentado: altura do conteúdo == altura da tela em rota secundária
- [ ] Regra de revisão: nunca usar `destinations = emptyList()` para esconder chrome
- [ ] Documentar `fab_clearance` no `docs/PROJECT_MAP.md`

---

## Histórico

| Data | Autor | Alteração |
|------|-------|-----------|
| 2026-11-28 | Codex | Bug reportado (auditoria multi-agente) |
| 2026-11-28 | Codex | Análise concluída |
| 2026-11-28 | Codex | Fix implementado |