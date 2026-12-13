# BUGFIX: Regra de criação de jogos para donos/admins de grupos e hidratação do espelho de grupos

> **Status:** `VERIFIED`
> **Severidade:** `CRITICAL`
> **Autor:** Antigravity / Renan Fernandes
> **Data:** 2026-12-13
> **PR:** Em aberto (`fix/game-creation-group-owner-rules`)

---

## 1. Descrição do Bug

### 1.1 Comportamento Atual (Errado)
1. No Android (`CreateGameScreen`), usuários que são **Donos** de grupos (incluindo grupos com 7+ membros, como `Clube das quintas`, e grupos recém-criados como `Futeba de segunda`) veem o aviso `"Você precisa ser Dono ou Administrador de um grupo para criar jogos"`, ficam sem o seletor de grupos e com o botão `Agendar` desabilitado.
2. Na aba `Grupos` no Android (`GroupsScreen`), `Clube das quintas` aparece com `1 membro` em vez de `7 membros`, e ao abrir `GroupDetailScreen`, o logo do grupo desaparece e os botões `Convidar`, `Caixinha`, `Criar Jogo`, `Chamar pelada` e `Convite WhatsApp` ficam truncados.
3. Mesmo quando um grupo passava pelo filtro antigo, o `createGame` no Android e no iOS/KMP falhava por ausência de `dateTime: Timestamp`, envio de strings vazias em `location_id`/`field_id`, e por incluir o próprio organizador no lote `summonPlayers`.
4. As regras entre plataformas estavam desalinhadas:
   - `firestore.rules` e Web exigiam `OWNER` + `member_count >= 5` (bloqueando `ADMIN` e grupos menores de 5 membros).
   - Android exigia `OWNER || ADMIN` + `memberCount >= 2` lido apenas do espelho `users/{uid}/groups/{gid}` (defasado).
   - iOS/KMP consultava `.where { "status" equalTo "ACTIVE" }` (campo errado: o espelho usa `group_status`) e `CreateGameRoute` carregava grupos sem filtrar `MEMBER`.
   - Web `GroupDetailScreen` exibia `"Criar Jogo"` para qualquer `isMember`.

### 1.2 Comportamento Esperado (Correto)
- **Regra canônica unificada** entre `firestore.rules`, Android (`:app`), iOS/KMP (`:shared` + `:composeApp`) e Web (`web/`):
  - **Agendar jogo (`status == 'SCHEDULED'`)** exige um grupo **`ACTIVE`** (não deletado) onde o usuário atual seja **`OWNER` ou `ADMIN` ativo**, sem exigência artificial de 2 ou 5 membros para agendamento.
  - **Anti-fraude de XP e placares** continua 100% server-authoritative (`status == 'SCHEDULED'`, placar `0/null`, janela `dateTime` futura, ausência de `validation_*`/`xp_*`, confirmação própria apenas via callable `confirmGamePresence`, encerramento/XP exigindo `MIN_PLAYERS_FOR_XP = 6` confirmados).
- O Android e o iOS/KMP hidratam `users/{uid}/groups/{gid}` contra `groups/{groupId}` (contagem real, foto, nome, status, fallback `owner_id == uid`) e `getGroupById`/`getGroupFlow` no Android lê corretamente campos `snake_case`.
- `GroupDetailScreen` no Android exibe botões completos sem truncamento.

---

## 2. Análise de Causa Raiz

### 2.1 Causa Raiz
1. `functions/src/groups/member-counter.ts` (`onMemberWritten`) atualiza `groups/{groupId}.member_count`, mas `users/{uid}/groups/{gid}.member_count` fica congelado com o valor da criação (`1` ou `0`). Android `GroupRepository.getMyGroups()` não hidratava de `groups/{groupId}`, e `getValidGroupsForGame()` barrava `it.memberCount >= 2`.
2. `firestore.rules` (`isQualifiedOwnedGroup`) e Web (`MIN_GROUP_MEMBERS_TO_CREATE_GAME = 5`) exigiam `member_count >= 5` e apenas `owner_id`, bloqueando `ADMIN` e impedindo donos de grupos novos de agendar jogos para chamar jogadores.
3. `GroupRepository.getGroupById`/`getGroupFlow` no Android usavam `domain.model.Group` (`@SerialName` ignorado pelo SDK Firestore Android) em vez de `data.model.Group` (`@PropertyName`), perdendo `photo_url`, `owner_id`, `member_count`, etc.
4. `GameRepositoryImpl.gameToClientWriteMap` e `FirebaseGamesDataSource.createGame` não gravavam payload compatível com `allow create` / `allow update` do `firestore.rules`, e `CreateGameViewModel.summonGroupMembers` incluía o próprio dono no batch `summonPlayers`.

### 2.2 Arquivos Afetados
| Arquivo | Motivo |
|---------|--------|
| `firestore.rules` | Unificar `isQualifiedOwnedGroup` / `canCreateGameForQualifiedOwnedGroup` para `OWNER` ou `ADMIN` ativo em grupo `ACTIVE` não deletado (sem piso de 5 membros no agendamento) |
| `firestore-rules-tests/src/games.test.ts` | Atualizar cenários de criação de jogo (`< 5` membros, `ADMIN`, `MEMBER`, removido, deletado) |
| `firestore-rules-tests/src/permissions-games.test.ts` | Atualizar cenários de criação de jogo por dono de grupo pequeno, admin e membro comum |
| `app/.../data/model/Group.kt` | Atualizar `UserGroup.isValidForGame()` e completar `toDomainGroup()` |
| `app/.../data/repository/GroupRepository.kt` | Hidratar `users/{uid}/groups` com `groups/{gid}`, corrigir `getValidGroupsForGame()` e leitura `snake_case` em `getGroupById`/`getGroupFlow` |
| `app/.../data/repository/GameRepositoryImpl.kt` | Gravar `dateTime: Timestamp`, normalizar IDs vazios para `null` e omitir chaves imutáveis em `updateGame` |
| `app/.../ui/games/CreateGameViewModel.kt` & `CreateGameScreen.kt` | Loading de grupos, auto-seleção do primeiro grupo, exclusão do próprio usuário de `summonPlayers` + auto-confirmação |
| `app/.../ui/groups/GroupDetailScreen.kt` | Corrigir truncamento em `GroupActionButtons` e botões de WhatsApp |
| `shared/.../FirebaseGroupsDataSource.kt` & `FirebaseGamesDataSource.kt` & `composeApp/.../App.kt` | Corrigir filtro `group_status`, hidratação de grupos e escrita `snake_case` + `dateTime` no `createGame` KMP/iOS |
| `web/src/pages/game/*`, `web/src/hooks/useGames.ts`, `web/src/pages/group/GroupDetailScreen.tsx`, `web/src/i18n/locales/*.json` | Alinhar Web à regra `OWNER || ADMIN` em grupo `ACTIVE` sem trava de 5 membros |

---

## 3. Verificação

- [x] `cd firestore-rules-tests && npm test`
- [x] `cd web && npm run lint && npm run build && npx vitest run ...`
- [x] `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest ...`
- [x] `./gradlew :composeApp:linkDebugFrameworkIosSimulatorArm64`
