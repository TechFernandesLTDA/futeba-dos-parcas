#!/usr/bin/env bash
# #4431: QA da exclusão de conta com Firebase REAL (produção).
#
# APAGA uma conta de verdade — por isso é um script separado, com confirmação
# explícita. Use SEMPRE uma conta da bateria de produção (`teste-futeba-NN`,
# `isTestData: true`), que pode ser recriada depois com:
#   NODE_PATH=functions/node_modules web/node_modules/.bin/tsx \
#     scripts/bateria/contas-producao.ts criar --aplicar
#
# Uso:
#   scripts/bateria/ios-qa-exclusao-producao.sh 20        # apaga a conta 20
#   CONFIRMAR=1 scripts/bateria/ios-qa-exclusao-producao.sh 20
#
# As senhas ficam em ~/.config/futeba/contas-teste.env (0600) e nunca são
# impressas por este script.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$RAIZ"

CONTA="${1:-}"
DISPOSITIVO="${DISPOSITIVO:-Futeba SE}"
SAIDA="${SAIDA:-/tmp/futeba-qa-exclusao}"
ARQUIVO_SENHAS="$HOME/.config/futeba/contas-teste.env"
DERIVADOS="$RAIZ/build/bateria-ios-exclusao"

aviso() { printf '[qa-exclusao] %s\n' "$*"; }
erro() { printf '[qa-exclusao] ERRO: %s\n' "$*" >&2; exit 1; }

[ -n "$CONTA" ] || erro "informe o número da conta de teste (ex.: 20)"
[ -f "$ARQUIVO_SENHAS" ] || erro "sem $ARQUIVO_SENHAS (senhas das contas de teste)"

NN="$(printf '%02d' "$CONTA")"
VAR_EMAIL="FUTEBA_TESTE_${NN}_EMAIL"
VAR_SENHA="FUTEBA_TESTE_${NN}_SENHA"
# shellcheck disable=SC1090
set -a; . "$ARQUIVO_SENHAS"; set +a
EMAIL="${!VAR_EMAIL:-}"
SENHA="${!VAR_SENHA:-}"
[ -n "$EMAIL" ] || erro "$VAR_EMAIL ausente em $ARQUIVO_SENHAS"
[ -n "$SENHA" ] || erro "$VAR_SENHA ausente em $ARQUIVO_SENHAS"

aviso "conta: $EMAIL (teste-futeba-$NN)"
if [ "${CONFIRMAR:-}" != "1" ]; then
  aviso "DRY-RUN: isto APAGA a conta em produção."
  aviso "Para executar: CONFIRMAR=1 $0 $CONTA"
  exit 0
fi

# Cadastro do token no App Check: usa a App Check Admin API via service account.
PROJETO_APPCHECK="${APPCHECK_PROJECT:-futebadosparcas}"
APP_ID_APPCHECK="${APPCHECK_APP_ID:-1:490094091078:ios:e51b069afe7aefa3b5a347}"
SA_APPCHECK="${APPCHECK_SERVICE_ACCOUNT:-firebase-adminsdk-fbsvc@futebadosparcas.iam.gserviceaccount.com}"

registrar_token_appcheck() {
  local token="$1" acesso http
  command -v gcloud >/dev/null || {
    aviso "gcloud ausente: cadastre manualmente o token $token no App Check"
    return 1
  }
  acesso="$(gcloud auth print-access-token --account="$SA_APPCHECK" 2>/dev/null)" || {
    aviso "sem token de acesso para $SA_APPCHECK"
    return 1
  }
  http="$(curl -s -o "$SAIDA/appcheck.json" -w '%{http_code}' -X POST \
    "https://firebaseappcheck.googleapis.com/v1beta/projects/$PROJETO_APPCHECK/apps/$APP_ID_APPCHECK/debugTokens" \
    -H "Authorization: Bearer $acesso" -H "Content-Type: application/json" \
    -d "{\"displayName\":\"QA exclusao (script)\",\"token\":\"$token\"}")"
  # 409 = já cadastrado, que também serve.
  case "$http" in
    200|409) aviso "token de depuração cadastrado no App Check ($http)" ;;
    *) aviso "App Check recusou o cadastro (HTTP $http)"; return 1 ;;
  esac
}

command -v xcodebuild >/dev/null || erro "xcodebuild ausente"
mkdir -p "$SAIDA"

(cd iosApp && xcodegen generate >/dev/null)
(cd iosApp && LANG=en_US.UTF-8 LC_ALL=en_US.UTF-8 pod install --no-repo-update >/dev/null)
./gradlew --max-workers=3 :composeApp:linkDebugFrameworkIosSimulatorArm64 -q

ID_DISPOSITIVO="$(xcrun simctl list devices available |
  awk -v nome="$DISPOSITIVO" '$0 ~ nome && /\([0-9A-F-]{36}\)/ { match($0, /[0-9A-F-]{36}/); print substr($0, RSTART, RLENGTH); exit }')"
[ -n "$ID_DISPOSITIVO" ] || erro "simulador \"$DISPOSITIVO\" não encontrado"
xcrun simctl boot "$ID_DISPOSITIVO" 2>/dev/null || true
# Estado limpo para o fluxo começar no Welcome.
xcrun simctl uninstall "$ID_DISPOSITIVO" com.futebadosparcas 2>/dev/null || true

RESULTADO="$SAIDA/exclusao.xcresult"
rm -rf "$RESULTADO" "$SAIDA/capturas"
mkdir -p "$SAIDA/capturas"

aviso "compilando o pacote de teste"
xcodebuild build-for-testing \
  -workspace iosApp/iosApp.xcworkspace \
  -scheme iosAppUITests \
  -destination "platform=iOS Simulator,id=$ID_DISPOSITIVO" \
  -configuration Debug \
  -derivedDataPath "$DERIVADOS" \
  >"$SAIDA/build.log" 2>&1 || erro "build falhou (veja $SAIDA/build.log)"

# O AppCheckDebugProviderFactory grava o token gerado em GACAppCheckDebugToken
# nos user defaults do app. Lemos de lá (o log do simulador não é confiável
# para isso) e cadastramos antes de rodar o teste, porque o token muda a cada
# instalação limpa. O `xcodebuild test` reinstala por cima e preserva o
# container, então o token continua o mesmo durante o teste.
APP_BUNDLE="$DERIVADOS/Build/Products/Debug-iphonesimulator/iosApp.app"
[ -d "$APP_BUNDLE" ] || erro "bundle do app não encontrado em $APP_BUNDLE"
xcrun simctl install "$ID_DISPOSITIVO" "$APP_BUNDLE" >/dev/null 2>&1 || true

aviso "gerando o token de depuração do App Check"
xcrun simctl launch "$ID_DISPOSITIVO" com.futebadosparcas >/dev/null 2>&1 || true
TOKEN_APPCHECK=""
PLIST_APP="$(xcrun simctl get_app_container "$ID_DISPOSITIVO" com.futebadosparcas data 2>/dev/null)/Library/Preferences/com.futebadosparcas.plist"
for _ in $(seq 1 20); do
  TOKEN_APPCHECK="$(plutil -extract GACAppCheckDebugToken raw -o - "$PLIST_APP" 2>/dev/null || true)"
  [ -n "$TOKEN_APPCHECK" ] && break
  sleep 1
done
xcrun simctl terminate "$ID_DISPOSITIVO" com.futebadosparcas >/dev/null 2>&1 || true
[ -n "$TOKEN_APPCHECK" ] || erro "o app não gerou o token de depuração (plist: $PLIST_APP)"
aviso "token do app: ${TOKEN_APPCHECK:0:8}…"

# Idempotente: 409 significa que o token já estava cadastrado.
if [ "${PULAR_REGISTRO_APPCHECK:-}" != "1" ]; then
  registrar_token_appcheck "$TOKEN_APPCHECK" ||
    aviso "o token não está cadastrado; o teste vai se auto-pular"
fi

aviso "rodando o fluxo de exclusão (produção)"
TEST_RUNNER_FUTEBA_QA_EXCLUSAO=1 \
TEST_RUNNER_FUTEBA_QA_EMAIL="$EMAIL" \
TEST_RUNNER_FUTEBA_QA_SENHA="$SENHA" \
xcodebuild test-without-building \
  -workspace iosApp/iosApp.xcworkspace \
  -scheme iosAppUITests \
  -only-testing:iosAppUITests/ExclusaoProducaoUITests \
  -destination "platform=iOS Simulator,id=$ID_DISPOSITIVO" \
  -configuration Debug \
  -derivedDataPath "$DERIVADOS" \
  -resultBundlePath "$RESULTADO" \
  >"$SAIDA/exclusao.log" 2>&1 || aviso "o teste falhou (veja $SAIDA/exclusao.log)"

xcrun xcresulttool export attachments --path "$RESULTADO" \
  --output-path "$SAIDA/capturas" >/dev/null 2>&1 || true

aviso "concluído. Capturas:"
find "$SAIDA/capturas" -name '*.png' | sort | sed 's/^/  /'