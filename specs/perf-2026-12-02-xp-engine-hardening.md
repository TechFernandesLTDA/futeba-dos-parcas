# Spec: Hardening do motor de XP (otimização, layout, banco de dados)

- **Status:** APPROVED (pedido explícito do dono do projeto em 2026-12-02)
- **Tipo:** melhoria transversal (functions, rules/indexes, web, KMP/Android)
- **Escopo:** ≥ 20 otimizações, ≥ 100 micro-otimizações, ≥ 30 correções de layout, ≥ 40 reestruturações de banco.

## 1. Requirements
Tornar o motor de XP mais robusto, eficiente, controlável e seguro, sem alterar a fórmula de XP
(`shared/xp-constants.json` permanece a fonte da verdade). Os 16 cenários golden
(`functions/test/xp-golden`) devem continuar idênticos.

## 2. Invariantes de dados
1. XP nunca é pago duas vezes (`xp_logs/game_{gameId}_user_{uid}` continua como marcador idempotente).
2. Locks de processamento (`xp_processing`, `league_processing`) ganham token de fencing e são limpos ao finalizar.
3. `xp_logs` de jogo (`source: game_finished`) alimentam o League Rating; bônus de votação/convite usam
   `game_status` próprio (`VOTING_AWARDED`, `INVITE_AWARDED`) e não contaminam a janela de 10 jogos.
4. Coleções derivadas de gamificação só são escritas pelo servidor (Admin SDK).
5. Clientes não podem apagar (`FieldValue.delete()`) campos protegidos nem pré-injetar MVP/Bola Murcha.

## 3. Design técnico
- Utilitários `functions/src/utils/firestore-batch.ts` (`batchGetDocs`, `txGetAll`, `withSelect`, `runWithConcurrency`)
  com fallback para mocks de teste.
- Triggers só reagem a mudanças relevantes (diff de campos).
- Regras: `fieldUnchanged` passa a usar `affectedKeys()`; `games` ganha proteção de campos de servidor e
  imutabilidade pós-`FINISHED`.
- Índices: adicionar os que faltam às queries reais; remover órfãos; `fieldOverrides` para campos de alta escrita.
- Web/Android: contraste WCAG (texto de divisão), touch targets, estados de erro, `semantics`, clamps de progresso.

## 4. Verificação
`functions`: build + lint + jest. `firestore-rules-tests`: emulator. `web`: lint + build + vitest.
Gradle: `:shared:testDebugUnitTest`, `:app:compileDebugKotlin`, `:composeApp:compileDebugKotlinAndroid`.
