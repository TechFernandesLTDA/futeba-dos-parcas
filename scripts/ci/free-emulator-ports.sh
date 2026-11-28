#!/usr/bin/env bash
# #4670: libera as portas do Firebase Emulator Suite antes do job.
#
# Por que existe: quando um job é cancelado (ou o runner morre no meio), o
# `firebase emulators:start` que ficou em background sobrevive e segura as
# portas fixas. O próximo run morre com `EADDRINUSE` e o log do emulador só
# aparece no fim — foi assim que o E2E Gate falhou em 26/11/2026.
#
# Regras (o contrato de CI proíbe `pkill -f`):
#   - Só encerra processo cujo comando contém `firebase` + `emulators` E cujo
#     diretório de trabalho está DENTRO do workspace deste runner (órfão de um
#     run anterior aqui). Qualquer outra coisa é só reportada.
#   - Encerra por PID, com espera curta; nunca mata em massa.
#
# Uso: scripts/ci/free-emulator-ports.sh
set -euo pipefail

WORKSPACE="${GITHUB_WORKSPACE:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"
PORTAS="${EMULATOR_PORTS:-4400 4500 9099 8085 9199}"
ESPERA="${EMULATOR_PORT_WAIT_SECONDS:-20}"

log() { printf '[free-emulator-ports] %s\n' "$*"; }

dono_da_porta() {
  lsof -nP -tiTCP:"$1" -sTCP:LISTEN 2>/dev/null || true
}

encerrar_orfao() {
  local pid="$1" porta="$2"
  local cmd cwd
  cmd="$(ps -o command= -p "$pid" 2>/dev/null || true)"
  [ -n "$cmd" ] || return 0

  case "$cmd" in
    *firebase*emulators*) ;;
    *)
      log "porta $porta: pid=$pid não é emulador do Firebase — não será encerrado ($cmd)"
      return 0
      ;;
  esac

  cwd="$(lsof -a -p "$pid" -d cwd -Fn 2>/dev/null | sed -n 's/^n//p' | head -1)"
  case "$cwd" in
    "$WORKSPACE"*)
      log "porta $porta: encerrando órfão pid=$pid (cwd=$cwd)"
      kill "$pid" 2>/dev/null || true
      for _ in $(seq 1 "$ESPERA"); do
        [ -z "$(dono_da_porta "$porta")" ] && break
        sleep 1
      done
      ;;
    *)
      log "porta $porta: pid=$pid roda fora deste workspace (cwd=${cwd:-?}) — não será encerrado"
      ;;
  esac
}

for porta in $PORTAS; do
  for pid in $(dono_da_porta "$porta"); do
    encerrar_orfao "$pid" "$porta"
  done
done

# Cerca final: se ainda houver alguém escutando, falha com o dono à vista.
restantes=""
for porta in $PORTAS; do
  pids="$(dono_da_porta "$porta")"
  [ -z "$pids" ] && continue
  restantes="${restantes}${porta}:${pids} "
  log "porta $porta ainda ocupada por:"
  ps -o pid=,command= -p $pids 2>/dev/null || true
done

if [ -n "$restantes" ]; then
  log "ERRO: portas do emulador ocupadas no runner ($restantes). Encerre os PIDs acima e rode de novo."
  exit 1
fi

log "portas livres: $PORTAS"