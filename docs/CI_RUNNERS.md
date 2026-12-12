# CI: runners, workflows e como reativar

> Atualizado em 29/11/2026 (runners do PC Windows). Antes: 06/11/2026 (Onda H). Este documento é a fonte de verdade da topologia de CI.
> Guias históricos de instalação de runners (`SELF_HOSTED_RUNNER.md` e `wsl2-self-hosted-runner.md`) foram arquivados em `docs/archive/`.

## Estado atual (importante)

- **Actions voltou a funcionar (07/10/2026)**: o billing lock da organização (issue #4203) foi
  resolvido ao regularizar o cartão. O GHAS pago foi desligado nos repos privados — ver
  "Custos e GitHub Advanced Security" abaixo.
- Validação local (lint, typecheck, testes, build, `actionlint` e os contratos de workflow:
  `node --test scripts/*.test.js scripts/ci/*.test.js`) continua útil antes de abrir PR.

## Topologia de runners

> Desde 31/10/2026 o CI roda no Mac (`mac-futeba-1`, `mac-futeba-poller-1`, `mac-futeba-poller-2`) e na VM `tf-atendimento-prod-01` (OCI, E5.Flex — `oci-prod01-futeba`).
> Desde 29/11/2026 o PC Windows do Renan (Ryzen 7 5700X3D, 32 GB) entra no pool com quatro runners numa distro WSL2 dedicada (`pc-futeba-1`, `pc-futeba-2`, `pc-futeba-3`, `pc-futeba-poller-1`). Ele **soma** capacidade: nenhuma label é exclusiva do PC, então com o PC desligado tudo continua no Mac e na prod-01.

| Runner (repo) | Labels | Papel | Variável |
| --- | --- | --- | --- |
| `mac-futeba-1` (`~/actions-runner-2`) | `futeba`, `futeba-general`, `futeba-emulators`, `futeba-linux` | Único runner pesado: Gradle (Android, KMP), emuladores Firebase, Lighthouse, docker (Colima), deploys com segredo, iOS | `RUNNER_LABELS_HEAVY`, `RUNNER_LABELS_EMULATORS` e parte do pool leve |
| `oci-prod01-futeba` (prod-01, usuário `gha-futeba`) | `Linux`, `X64`, `futeba-linux` | Pool leve: Functions (build, lint, testes), Web (shards e gate), Semgrep, gitleaks, padrões, automações | `RUNNER_LABELS_LINUX` (junto com o Mac) |
| `mac-futeba-poller-1`, `mac-futeba-poller-2` | `futeba-poller` | Polling do E2E Gate, issue pós-merge, classificação de escopo | `RUNNER_LABELS_POLLER` |
| `pc-futeba-1` (PC, WSL2 `Ubuntu-24.04`, usuário `gha`) | `Linux`, `X64`, `futeba-general`, `futeba-emulators`, `futeba-linux`, `pc-wsl` | Segundo runner pesado: Gradle (Android, KMP-Android), docker, Lighthouse, deploys com segredo e emuladores Firebase. **Não** tem `futeba`/`macOS`: iOS e TestFlight continuam só no Mac | `RUNNER_LABELS_HEAVY`, `RUNNER_LABELS_EMULATORS`, `RUNNER_LABELS_LINUX` |
| `pc-futeba-2` (PC) | `Linux`, `X64`, `futeba-general`, `futeba-linux`, `pc-wsl` | Terceiro runner pesado (desde 12/12/2026): Gradle, docker, Lighthouse, deploys. **Sem** `futeba-emulators` (portas fixas colidiriam com o `pc-futeba-1`). Também atende o pool leve | `RUNNER_LABELS_HEAVY`, `RUNNER_LABELS_LINUX` |
| `pc-futeba-3` (PC) | `Linux`, `X64`, `futeba-linux`, `pc-wsl` | Pool leve (o de mais fila) | `RUNNER_LABELS_LINUX` |
| `pc-futeba-poller-1` (PC) | `Linux`, `X64`, `futeba-poller`, `pc-wsl` | Polling do E2E Gate | `RUNNER_LABELS_POLLER` |

Valores das variáveis do repositório:

| Variável | Valor | Runners |
| --- | --- | --- |
| `RUNNER_LABELS_HEAVY` | `["self-hosted","futeba-general"]` | Mac, `pc-futeba-1` e `pc-futeba-2` |
| `RUNNER_LABELS_EMULATORS` | `["self-hosted","futeba-emulators"]` | Mac e `pc-futeba-1` |
| `RUNNER_LABELS_LINUX` | `["self-hosted","futeba-linux"]` | Mac, prod-01, `pc-futeba-1`, `pc-futeba-2` e `pc-futeba-3` |
| `RUNNER_LABELS_POLLER` | `["self-hosted","futeba-poller"]` | pollers do Mac e `pc-futeba-poller-1` |

### Isolamento do runner da prod-01

A prod-01 também roda o runtime de produção da TF. O runner é um convidado e não pode enxergá-lo:

- Usuário próprio `gha-futeba`, sem `sudo`, fora do grupo `docker`, home `0750`. As pastas do
  runtime (`/run/tf*`, `/etc/tf-studio`, `/usr/local/lib/tf`) são `root` 0700/0750.
- Rede (`/usr/local/sbin/gha-futeba-egress` + `gha-futeba-egress.service`): regra `owner` no
  `OUTPUT` bloqueia metadados da OCI (169.254.0.0/16, token de instance principal), VCN, WireGuard,
  bridges dos containers e serviços locais. No loopback só passam DNS e portas efêmeras (≥32768),
  onde os próprios testes do job sobem servidores.
- systemd (`actions.runner...oci-prod01-futeba.service.d/10-limites.conf`): `MemoryMax=6G` sem
  swap, `CPUQuota=200%` (2 das 4 vCPUs), pesos de CPU e IO baixos, `Nice=10`, `NoNewPrivileges`,
  `ProtectSystem=full`, `PrivateTmp`.
- Por isso nada de Gradle, docker ou segredo de deploy na prod-01: esses jobs usam `RUNNER_LABELS_HEAVY`.
- Não ampliar CPU nem memória da VM sem autorização do Renan.

### Como cada workflow escolhe o runner

Todo `runs-on` segue o contrato de `scripts/ci/runner-selector.js`, verificado por
`scripts/ci/runner-selector-workflow-contract.test.js`:

```yaml
runs-on: ${{ fromJSON(<EVENTO_CONFIAVEL> && (vars.RUNNER_LABELS_X || '["ubuntu-24.04"]') || '"ubuntu-24.04"') }}
```

- **Evento confiável** = `push`, `schedule`, `workflow_dispatch` ou `pull_request` de branch do
  próprio repositório que não seja do Dependabot. Só quem tem escrita no repo gera esses eventos.
- **Todo o resto** (PR de fork, Dependabot, `issues`, `issue_comment`, reviews, `workflow_run`)
  vai para o runner hospedado `ubuntu-24.04`. Com o repositório público, os runners hospedados
  padrão (Linux e macOS) são gratuitos e descartáveis; código de fora nunca toca o Mac nem a prod-01.
- Jobs iOS (`ios-build`) usam o Mac próprio em evento confiável e `macos-15` hospedado no resto.
  `ios-testflight` é só `workflow_dispatch` e continua fixo no Mac.
- Se a variável sumir, o fallback é o hospedado.
- **O filtro é defesa em profundidade, não a barreira.** Num PR de fork o YAML vem do fork, que
  pode reescrever o `runs-on`. A barreira é a configuração do repositório *Require approval for all
  external contributors* (`actions/permissions/fork-pr-contributor-approval` =
  `all_external_contributors`). **Antes de aprovar um run de fork, leia o diff de `.github/`** e de
  qualquer script que o workflow execute; se o PR mexe em workflow, não aprove.
- `pr-review-to-issues` só cria issue para comentário de `OWNER`/`MEMBER`/`COLLABORATOR` ou do
  `github-actions[bot]`; `issue-automation` só rotula e comenta, com `GITHUB_TOKEN`.

## Regras de workflow (aplicadas e auditadas por `actionlint`)

- **`concurrency`** em todo workflow acionável: `cancel-in-progress: true` em PR/branch para
  descartar runs obsoletos; **`false`** em `deploy-beta`, `deploy-production` e `release`
  (um deploy ou release nunca é cancelado no meio; runs do mesmo ref entram em fila).
- **`timeout-minutes`** em todo job (hoje: 5 a 60 min).
- **Permissões mínimas**: todo workflow declara `permissions: contents: read` no topo; jobs
  que precisam de mais (`release`: `contents: write`; `version-bump`; `sync-labels`: `issues: write`) declaram no próprio job. O default
  do repositório também é `read`.
- **Escopo por mudança**: `change-scope.yml` + `.github/ci/change-scopes-v1.json` classificam os
  arquivos alterados (`web`, `functions`, `android`, `ios`, `rules`...). Os jobs de Web, Functions,
  Desde 02/12/2026, os jobs Android/JVM de `android-ci` e `pr-check` e os mutation tests de Web/Functions usam `ubuntu-24.04` hospedado, gratuito neste repositório público. O Mac fica reservado a iOS e a jobs que exigem recursos locais.

  Android (`android-ci`, `pr-check`) e Lighthouse (em PR) só executam quando o escopo muda (job
  pulado conta como sucesso para checks obrigatórios). `ios-build`, `firestore-rules-ci`,
  `semgrep` e `realtime-load-ci` usam filtros `paths`. Assim, mudança só em `web/**` não dispara
  Android nem iOS; docs/markdown são ignorados.
- **Cache**: `setup-node` com `cache: npm` (e `cache-dependency-path` por subprojeto) e
  `gradle/actions/setup-gradle` nos jobs Gradle.
- **Dependabot** (`.github/dependabot.yml`): agrupado por ecossistema, mensal, majors de
  toolchain (Kotlin/Compose/AGP, React, MUI, firebase-admin/functions) ignorados e tratados em
  issues próprias.
- `claude-code-review` não roda em PRs do Dependabot (não recebem secrets).
- `sync-labels` usa `prune: false`: o manifesto `.github/labels.yml` cria/atualiza labels mas
  nunca apaga as que não estão nele.

## Custos e GitHub Advanced Security (GHAS)

A organização está no plano **Free** e o GHAS (Code Security + Secret Protection, ~US$ 49/mês)
foi desligado em todos os repositórios privados. Consequências e substitutos gratuitos:

| Antes (pago em repo privado) | Agora (gratuito) |
| --- | --- |
| CodeQL (`codeql.yml`) — removido | `semgrep.yml` (SAST TypeScript) falhando em achados **ERROR** |
| `github/codeql-action/upload-sarif` (Semgrep, Detekt) — falha com "Advanced Security must be enabled" | Relatório como **artifact** (`semgrep-report`, `detekt-report`) + Job Summary; sem SARIF, sem `security-events: write` |
| Secret Protection / push protection | `secret-scan.yml`: **binário CLI** do gitleaks (a `gitleaks-action` v2 exige licença paga em org), `--redact`, config em `.gitleaks.toml` |

Regras para novos workflows neste repo:

- **Não** usar `github/codeql-action/*` nem `security-events: write` (falha ou cobra GHAS).
- Ferramentas de segurança devem gerar JSON/texto, subir como artifact e **falhar o job** em
  achados de severidade alta (o gate mora no workflow, não na aba Security).
- Falso positivo do gitleaks: ajustar a allowlist em `.gitleaks.toml` com a menor abrangência
  possível (regra + caminho/regex) e comentar o motivo.
- CodeQL só volta se o repositório for **público** (gratuito): condicionar o job a
  `github.event.repository.private == false`.

### Minutos de Actions (limite de 2.000 min/mês no Free)

- Os budgets de Actions/Packages/LFS/Codespaces da org são US$ 0 **com bloqueio**: nunca há
  cobrança, mas os jobs **hospedados** param ao estourar os minutos incluídos.
- Minutos de runner **self-hosted não contam**. Hosted Linux (`ubuntu-24.04`) conta 1x;
  **macOS hospedado conta 10x** — por isso todo job macOS usa o Mac self-hosted (`futeba`).
- Hosted hoje: PRs de fork, Dependabot e eventos sem escrita no repo caem em `ubuntu-24.04` ou `macos-15`; os jobs Android/JVM e mutation tests indicados acima também usam Linux hospedado por serem gratuitos neste repositório público. iOS e os demais jobs confiáveis que precisam de recursos locais continuam nos runners self-hosted (`mac-futeba-1`, `mac-futeba-poller-1`, `mac-futeba-poller-2`, PC e `oci-prod01-futeba`).

## Operação e verificação dos runners atuais

- Conferir status via GitHub CLI:
  ```bash
  gh api repos/TechFernandesLTDA/futeba-dos-parcas/actions/runners --jq '.runners[]|"\(.name) \(.status) busy=\(.busy)"'
  ```
- No Mac (`mac-futeba-1`, `mac-futeba-poller-1`, `mac-futeba-poller-2`):
  - Serviços gerenciados via `launchd` (`~/actions-runner-2/svc.sh status|start|stop` e diretórios equivalentes dos pollers).
  - O runner pesado (`mac-futeba-1`) usa `GRADLE_USER_HOME=~/.gradle-ci` com `-Xmx4g` e 4 workers para isolar daemons de sessões locais.
- Na OCI (`oci-prod01-futeba`):
  - Serviço systemd `actions.runner.TechFernandesLTDA-futeba-dos-parcas.oci-prod01-futeba.service` rodando sob o usuário isolado `gha-futeba`.

## Runners do PC Windows (WSL2)

Distro WSL2 `Ubuntu-24.04` **dedicada** aos runners (não usar para desenvolvimento). Provisionamento
versionado em `scripts/ci/runners/pc-wsl/`:

```powershell
# No Windows, sem admin (com o WSL já instalado). Gera o token pelo gh e registra os 3 runners.
powershell -ExecutionPolicy Bypass -File scripts\ci\runners\pc-wsl\bootstrap.ps1
powershell -ExecutionPolicy Bypass -File scripts\ci\runners\pc-wsl\bootstrap.ps1 -Status
```

- **Recursos**: `%USERPROFILE%\.wslconfig` limita o WSL a 12 threads e 22 GB (sobram 4 threads e
  ~10 GB para o Windows e o HashPilot, que usa a GPU; eram 14 GB até 12/12/2026). Por runner (systemd `10-limites.conf`):
  `pc-futeba-1` 11 GB (9 GB dava OOM no Gradle de release) / 8 CPUs, `pc-futeba-2` 10 GB / 6 CPUs (segundo runner `futeba-general`, sem emuladores, desde 12/12/2026), `pc-futeba-3` 3 GB / 3 CPUs, poller 1 GB / 0,5 CPU; `Nice=10`,
  pesos de CPU/IO baixos para o PC continuar responsivo.
- **Isolamento**: `/etc/wsl.conf` desliga `automount` e `interop`. Um job não enxerga `C:\` (chaves
  SSH, OneDrive) nem executa `.exe` do Windows. Usuário `gha` sem `sudo`; está no grupo `docker`
  (o media gate do `functions-ci` precisa), o que dá root só dentro da VM do WSL.
- **Disponibilidade**: tarefa agendada `GitHub Runners WSL (futeba)` mantém a distro de pé;
  `vmIdleTimeout=-1`. O `bootstrap.ps1` a cria só com gatilho de logon (sem admin); o
  `autostart.ps1`, rodado **uma vez como administrador**, a troca por S4U com gatilhos de
  inicialização e logon: os runners voltam sozinhos depois de um reinício (Windows Update), sem
  ninguém logado, sem senha guardada e sem elevação. Com o PC desligado os runners ficam offline e os jobs vão para o Mac e a
  prod-01, sem mudança de variável.
- **Limpeza**: `gha-cleanup.timer` (domingo 04:00) faz `docker system prune` e apaga workspaces com
  mais de 7 dias.
- Gradle: `GRADLE_USER_HOME=/home/gha/.gradle-ci`, sem daemon, 4 workers.
- `gh` (repositório apt oficial do GitHub): `e2e-gate.js`, `version-bump`, `claude*.yml` e `deploy-production` o chamam direto. Sem ele o E2E Gate falhou com `spawnSync gh ENOENT` (29/11/2026).
- Node 22 LTS oficial em `/usr/local` (o `nodejs` do apt do 24.04 é 18 e o Playwright exige >= 20);
  os workflows continuam usando o próprio `setup-node`.
- Armadilhas já resolvidas no bootstrap: o PowerShell 5.1 punha um BOM no stdin do `wsl.exe`
  (`\uFEFFexport: command not found`) e removia as aspas duplas do `gh --jq`; o `setup.sh` roda a
  partir do `/root` porque, no primeiro boot, herdava a pasta do repo e usava o `.npm-cache` do Windows.

## Runner dedicado a emuladores (futeba-emulators)

Os jobs que sobem emuladores Firebase (Web E2E, Functions Integration, Test Harness, Realtime Load) usam `vars.RUNNER_LABELS_EMULATORS = ["self-hosted","futeba-emulators"]`. Têm essa label o `mac-futeba-1` e o `pc-futeba-1`: **um runner por host**. Os runners de um mesmo host compartilham 127.0.0.1 (9099/8085/5001), então cada host serializa esses jobs pela fila nativa do GitHub, sem cancelar nada; com dois hosts, dois jobs de emulador rodam em paralelo. Para adicionar capacidade, use portas dinâmicas por job antes de pôr a label em outro runner.

## Runners do E2E Gate (futeba-poller)

O job `E2E Gate` só faz polling por até 45 min. Ele roda em `vars.RUNNER_LABELS_POLLER = ["self-hosted","futeba-poller"]`, nos runners leves `mac-futeba-poller-1` e `mac-futeba-poller-2` (sem labels de trabalho pesado). Assim o runner pesado fica livre para Android, emuladores e Lighthouse.
