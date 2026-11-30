# BUGFIX: exclusão de conta falha no app iOS com `INTERNAL` (a callable funciona)

> **Status:** `DOCUMENTED` (causa determinada; correção depende do próximo passo da seção 3)
> **Severidade:** `HIGH` (requisito App Store 5.1.1(v): o usuário do iPhone não consegue excluir a conta pelo app)
> **Autor:** Renan Locatiz Fernandes (via Codex)
> **Data:** 2026-11-29
> **Issue:** #4431

---

## 1. Descrição do Bug

### 1.1 Comportamento Atual (Errado)

No iOS, o fluxo Perfil → Excluir conta → aceite → **Excluir minha conta** → confirmação sempre termina no cartão genérico de erro. O diagnóstico instrumentado em #4690 mostra:

```
cause=FirebaseFunctionsException: An internal error has occurred, print and inspect
      the error details for more information.
| code=unknown reason=- classe=CallableException
```

O `code=unknown` é o mapeamento do GitLive (`e.code.name.lowercase()`), então o app perde a distinção entre os códigos reais.

### 1.2 Comportamento Esperado (Correto)

A conta some do Auth, o app volta para o Welcome/Login e o `audit_logs` ganha um registro `ACCOUNT_DELETED`.

### 1.3 O que já foi descartado com evidência

A mesma requisição, fora do app, **funciona**:

```
POST southamerica-east1-futebadosparcas.cloudfunctions.net/deleteAccount
  Authorization: Bearer <idToken real da conta teste-futeba-20>
  X-Firebase-AppCheck: <appCheckToken real, trocado do debug token registrado>
  {"data":null}
→ HTTP 200 {"result":{"success":true}}
```

Resultado verificado: `contas no Auth: 23/24` (a conta sumiu) e um doc `ACCOUNT_DELETED` em `audit_logs`.

| Hipótese | Como foi testada | Resultado |
|---|---|---|
| App Check não atesta | token de debug lido do app e trocado em `exchangeDebugToken` | **OK, HTTP 200** |
| App Check ausente/ inválido | mesma chamada sem header e com header inválido | JSON `401 UNAUTHENTICATED` — não é o erro visto |
| Corpo da callable inválido | `{}` vs `{"data":null}` | `400 INVALID_ARGUMENT` vs **200 success** |
| Região errada no cliente | klib do GitLive: `objc:functionsForApp:region:` | região **é** aplicada |
| URL default (`us-central1`) | `curl` nessa região | HTML 404 (o SDK mapearia para `INTERNAL`) — hipótese mais próxima, não confirmada |
| Função quebrada em produção | chamada real + `audit_logs` | **funciona** |
| Rate limit | doc `rate_limits/delete_account_<uid>` | nunca criado → a requisição do app não chega ao wrapper |

### 1.4 Passos para Reproduzir

1. `CONFIRMAR=1 scripts/bateria/ios-qa-exclusao-producao.sh 23` (o script cadastra o token de depuração do App Check sozinho).
2. No Simulador: login real → Perfil → Excluir conta → aceite → Excluir minha conta → Excluir.
3. Ver o cartão de erro genérico; a captura `qa-erro-delete_account_error_generic` acompanha o código bruto.

### 1.5 Contexto

| Item | Valor |
|------|-------|
| Camada | App iOS (Compose Multiplatform + GitLive Firebase 2.7.0 + Firebase Apple SDK 12.13.0) |
| Frequência | Sempre no Simulador |
| Backend | `functions/src/auth/delete-account.ts` — **saudável** |
| Relacionado | #4391 (callable), #4431 (QA), #4690 (instrumentação) |

---

## 2. Análise

O erro nativo é `FIRFunctionsErrorCodeInternal` (13). O SDK da Apple produz esse código quando a resposta não é o JSON do protocolo de callables ou quando falha localmente antes de enviar.

O detalhe que fecha o cerco: **o `rate_limits` da conta nunca é criado**. Se a requisição chegasse ao wrapper, o `checkRateLimit` gravaria o bucket mesmo quando nega. Logo, a requisição não chega à função e não é barrada por autenticação (que devolveria JSON `401`). Sobra falha local do SDK ou resposta fora do protocolo.

### 2.1 Causa determinada (2026-11-30): é o **FirebaseAuth**, não o Functions

A mensagem que chega na tela está literalmente no FirebaseAuth:

```
iosApp/Pods/FirebaseAuth/.../Utilities/AuthErrors.swift:904
private let kErrorInternalError =
  "An internal error has occurred, print and inspect the error details for more information."
...
case internalError = 17999
```

E `AuthErrorUtils.error(code: .public(.internalError), underlyingError:)` embrulha um
`NSError(domain: "FIRAuthInternalErrorDomain", code: <interno>)` dentro de
`NSError(domain: "FIRAuthErrorDomain", code: 17999, userInfo: [NSUnderlyingErrorKey: …])`.

O `toException()` do GitLive só reconhece `com.firebase.functions`; qualquer outro domínio vira
`FunctionsExceptionCode.UNKNOWN`. Por isso a tela sempre mostrou `code=unknown`.

Consequência: o `deleteAccount` não falha na callable — falha ao pedir o **ID token ao Auth**, e essa exceção
vaza pelo `awaitResult` do GitLive embrulhada num `FirebaseFunctionsException`. É coerente com o resto:

| Medição | Leitura |
|---|---|
| `rate_limits` nunca criado | a requisição não chega ao wrapper |
| `audit_logs` vazio | idem |
| `{"data":null}` + tokens reais → `200 success` | backend correto |
| App Check troca token com 200 | App Check não é o bloqueio |
| região via `functionsForRegion` | não é a URL |

Hipóteses anteriores (URL `us-central1`, App Check, região) ficam **descartadas**.

---

## 3. Correção Proposta

O que falta é o **código interno** do `FIRAuthInternalErrorDomain`, que distingue keychain, usuário nulo,
token inválido etc. O GitLive não o expõe (`FirebaseFunctionsException` só carrega message/code/details, e o
Auth não preenche `details`). Dois caminhos:

1. **Menor:** em Swift (DEBUG), `Auth.auth().currentUser?.getIDTokenForcingRefresh(true)` e imprimir o `NSError`
   completo. Se falhar com 17999, o problema é o Auth e independe da callable; se passar, é o interop do Functions.
2. **Definitivo:** chamar `deleteAccount` pelo `FIRFunctions` nativo no `iosMain`, o que dá acesso a
   `error.domain`, `error.code` e `NSUnderlyingErrorKey` — exige cinterop do `FirebaseFunctions` no módulo
   `shared`, que hoje não existe (só o GitLive tem).

Independente do código interno, duas melhorias valem por si:

3. `CallableException` deve carregar o código nativo mesmo quando o GitLive devolve `unknown` (o campo `details`
   já viaja desde #4695), para o app classificar e a tela explicar em vez de "erro genérico".
4. Teste de regressão: o QA exige voltar ao Login (feito em #4691), eliminando o falso positivo que existia.

---

## 4. Critérios de Aceite

- [ ] Exclusão pelo app iOS conclui e volta ao Welcome.
- [ ] `contas no Auth` cai de 24/24 para 23/24 durante o QA, e a conta é recriada depois.
- [ ] `audit_logs` recebe `ACCOUNT_DELETED` com `source=deleteAccount`.
- [ ] Nenhum erro `internal` aparece na captura do QA.
