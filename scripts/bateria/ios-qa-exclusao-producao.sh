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

aviso "rodando o fluxo de exclusão (produção)"
TEST_RUNNER_FUTEBA_QA_EXCLUSAO=1 \
TEST_RUNNER_FUTEBA_QA_EMAIL="$EMAIL" \
TEST_RUNNER_FUTEBA_QA_SENHA="$SENHA" \
xcodebuild test \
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