#!/usr/bin/env bash
# ==============================================================================
# Runners do futeba-dos-parcas no PC Windows (Ryzen 7 5700X3D, 32 GB), dentro
# de uma distro WSL2 dedicada (Ubuntu-24.04). Roda como root DENTRO do WSL.
#
# Não chame direto: use bootstrap.ps1 no Windows, que gera os tokens de
# registro pelo `gh` e os entrega por stdin (nunca em arquivo nem na tela).
#
# Variáveis esperadas (vindas do bootstrap):
#   REPO_URL                       https://github.com/TechFernandesLTDA/futeba-dos-parcas
#   RUNNER_VERSION                 ex.: 2.330.0
#   REG_TOKEN                      token de registro (vale ~1 h)
#   RUNNERS                        lista "nome|labels|MemoryMax|CPUQuota" separada por ';'
# Opcional:
#   SKIP_PACKAGES=1                pula apt (re-registro rápido)
# ==============================================================================
set -euo pipefail

: "${REPO_URL:?}" "${RUNNER_VERSION:?}" "${REG_TOKEN:?}" "${RUNNERS:?}"

# O wsl.exe herda a pasta do Windows (/mnt/c/... no primeiro boot, antes do
# automount desligar). Lá o npx leria o .npmrc do repo (cache=.npm-cache) e
# usaria o cache do Windows (já deu EINTEGRITY). Sempre a partir do /root.
cd /root

RUNNER_USER=gha
RUNNER_HOME=/home/${RUNNER_USER}
RUNNERS_DIR=${RUNNER_HOME}/runners
CACHE_TGZ=/var/cache/gha/actions-runner-linux-x64-${RUNNER_VERSION}.tar.gz

log() { printf '[pc-wsl] %s\n' "$*"; }

# ---- 1. wsl.conf: systemd ligado e Windows isolado ---------------------------
# automount/interop desligados: um job (ou dependência npm maliciosa) não lê
# C:\Users\renan (chaves SSH, OneDrive) nem executa .exe do Windows.
write_wsl_conf() {
  cat > /etc/wsl.conf <<'EOF'
# Distro dedicada aos runners do GitHub Actions. Não usar para desenvolvimento.
[boot]
systemd=true

[automount]
enabled=false
mountFsTab=false

[interop]
enabled=false
appendWindowsPath=false

[network]
hostname=pc-wsl-runners
EOF
}

# ---- 2. Pacotes base ---------------------------------------------------------
install_packages() {
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -qq
  apt-get install -y -qq --no-install-recommends \
    ca-certificates curl wget git git-lfs jq unzip zip xz-utils tar gzip \
    build-essential python3 python3-venv python3-pip lsof procps file \
    openssl libicu74 libkrb5-3 zlib1g docker.io docker-buildx >/dev/null
  # gh (CLI do GitHub): e2e-gate.js (pollers), version-bump, claude*.yml e
  # deploy-production chamam `gh` direto, contando com ele no runner (o Mac
  # e a prod-01 já têm). Repositório apt oficial; o do Ubuntu é antigo.
  if ! command -v gh >/dev/null; then
    install -d -m 0755 /etc/apt/keyrings
    curl -fsSL https://cli.github.com/packages/githubcli-archive-keyring.gpg \
      -o /etc/apt/keyrings/githubcli-archive-keyring.gpg
    chmod 0644 /etc/apt/keyrings/githubcli-archive-keyring.gpg
    echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/githubcli-archive-keyring.gpg] https://cli.github.com/packages stable main" \
      > /etc/apt/sources.list.d/github-cli.list
    apt-get update -qq
    apt-get install -y -qq gh >/dev/null
  fi
  # Node 22 LTS oficial no host (o nodejs do apt é 18; o Playwright exige >= 20).
  # Os workflows usam o próprio setup-node; este serve ao install-deps abaixo.
  if ! node -v 2>/dev/null | grep -q '^v22\.'; then
    local nv
    nv=$(curl -fsSL https://nodejs.org/dist/index.json | jq -r '[.[] | select(.version | startswith("v22."))][0].version')
    curl -fsSL "https://nodejs.org/dist/${nv}/node-${nv}-linux-x64.tar.xz" \
      | tar -xJ -C /usr/local --strip-components=1 --exclude='*.md' --exclude=LICENSE
  fi
  # Bibliotecas de sistema do Chromium (Playwright/Lighthouse). O workflow só
  # baixa o navegador; as libs exigiriam sudo, que o usuário do runner não tem.
  npx -y playwright@latest install-deps chromium >/dev/null
  systemctl enable --now docker >/dev/null
  log "pacotes ok: $(docker --version)"
}

# ---- 3. Usuário do runner ----------------------------------------------------
ensure_user() {
  if ! id "$RUNNER_USER" >/dev/null 2>&1; then
    useradd --create-home --shell /bin/bash "$RUNNER_USER"
  fi
  # docker: functions-ci (media gate) roda `docker run`. Sem sudo.
  usermod -aG docker "$RUNNER_USER"
  # kvm: emulador Android do macrobenchmark (nestedVirtualization no .wslconfig).
  getent group kvm >/dev/null && usermod -aG kvm "$RUNNER_USER"
  chmod 0750 "$RUNNER_HOME"
  install -d -o "$RUNNER_USER" -g "$RUNNER_USER" "$RUNNERS_DIR" "$RUNNER_HOME/.gradle-ci"
}

# ---- 4. Binário do runner (cache local) --------------------------------------
fetch_runner() {
  install -d /var/cache/gha
  if [[ ! -s "$CACHE_TGZ" ]]; then
    curl -fsSL -o "$CACHE_TGZ.part" \
      "https://github.com/actions/runner/releases/download/v${RUNNER_VERSION}/actions-runner-linux-x64-${RUNNER_VERSION}.tar.gz"
    mv "$CACHE_TGZ.part" "$CACHE_TGZ"
  fi
}

# ---- 5. Registrar cada runner como serviço systemd ---------------------------
register_runner() {
  local name=$1 labels=$2 mem=$3 cpu=$4
  local dir=$RUNNERS_DIR/$name
  if [[ -f "$dir/.runner" ]]; then
    log "$name já registrado; mantendo (use --replace removendo $dir para refazer)"
  else
    install -d -o "$RUNNER_USER" -g "$RUNNER_USER" "$dir"
    sudo -u "$RUNNER_USER" tar xzf "$CACHE_TGZ" -C "$dir"
    # Token só no ambiente deste processo.
    sudo -u "$RUNNER_USER" env RUNNER_TOKEN="$REG_TOKEN" bash -c '
      cd "$0" && ./config.sh --unattended --replace \
        --url "$1" --token "$RUNNER_TOKEN" --name "$2" \
        --labels "$3" --work _work >/dev/null' \
      "$dir" "$REPO_URL" "$name" "$labels"
    log "$name registrado [$labels]"
  fi

  # Ambiente do runner: Gradle isolado, sem daemon persistente entre jobs.
  cat > "$dir/.env" <<EOF
LANG=C.UTF-8
GRADLE_USER_HOME=$RUNNER_HOME/.gradle-ci
GRADLE_OPTS=-Dorg.gradle.daemon=false -Dorg.gradle.workers.max=4
EOF
  chown "$RUNNER_USER:$RUNNER_USER" "$dir/.env"

  (cd "$dir" && ./svc.sh install "$RUNNER_USER" >/dev/null 2>&1 || true)
  local unit
  unit=$(cat "$dir/.service")
  install -d "/etc/systemd/system/${unit}.d"
  cat > "/etc/systemd/system/${unit}.d/10-limites.conf" <<EOF
[Service]
# O PC é de uso pessoal: o runner cede CPU/IO a tudo que for interativo.
MemoryMax=${mem}
MemorySwapMax=2G
CPUQuota=${cpu}
CPUWeight=50
IOWeight=50
Nice=10
NoNewPrivileges=yes
PrivateTmp=yes
Restart=always
RestartSec=10
EOF
  systemctl daemon-reload
  systemctl enable --now "$unit" >/dev/null
  log "$name ativo ($unit, MemoryMax=$mem CPUQuota=$cpu)"
}

# ---- 6. Limpeza semanal de workspaces e imagens docker -----------------------
install_cleanup() {
  cat > /etc/systemd/system/gha-cleanup.service <<EOF
[Unit]
Description=Limpa workspaces e cache docker dos runners

[Service]
Type=oneshot
ExecStart=/usr/bin/docker system prune -af --filter until=168h
ExecStart=/usr/bin/find $RUNNERS_DIR -mindepth 3 -maxdepth 3 -path '*/_work/*' -type d -mtime +7 -not -name '_*' -exec rm -rf {} +
EOF
  cat > /etc/systemd/system/gha-cleanup.timer <<'EOF'
[Unit]
Description=Limpeza semanal dos runners

[Timer]
OnCalendar=Sun 04:00
Persistent=true

[Install]
WantedBy=timers.target
EOF
  systemctl daemon-reload
  systemctl enable --now gha-cleanup.timer >/dev/null
}

write_wsl_conf
[[ "${SKIP_PACKAGES:-0}" == 1 ]] || install_packages
ensure_user
fetch_runner
IFS=';' read -ra specs <<< "$RUNNERS"
for spec in "${specs[@]}"; do
  IFS='|' read -r n l m c <<< "$spec"
  register_runner "$n" "$l" "$m" "$c"
done
install_cleanup
log "pronto"
