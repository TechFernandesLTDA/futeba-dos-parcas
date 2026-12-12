<#
  Runners do futeba-dos-parcas no PC Windows, numa distro WSL2 dedicada.
  Roda no Windows, sem admin (o WSL já precisa estar instalado; ver docs/CI_RUNNERS.md).

  Uso:
    powershell -ExecutionPolicy Bypass -File scripts\ci\runners\pc-wsl\bootstrap.ps1
    ... -SkipPackages      # só registra/ajusta runners
    ... -Status            # mostra estado local e no GitHub

  O token de registro é gerado pelo `gh` (conta admin do repo) e vai por stdin
  para o setup.sh dentro do WSL. Nunca é impresso nem gravado em arquivo.
#>
param(
  [switch]$SkipPackages,
  [switch]$Status,
  [string]$Distro = 'Ubuntu-24.04'
)
$ErrorActionPreference = 'Stop'
$Repo = 'TechFernandesLTDA/futeba-dos-parcas'
$env:WSL_UTF8 = '1'

# nome | labels | MemoryMax | CPUQuota (100% = 1 thread; o WSL tem 12)
# pc-futeba-1: pesado (Gradle, docker, deploy) + emuladores. Host próprio, então as
#              portas fixas dos emuladores não colidem com o mac-futeba-1.
#              11G: com 9G o java do Gradle (-Xmx6144m + daemon Kotlin) levou
#              OOM-kill em builds de release (03/12 e 2x em 11/12/2026).
# pc-futeba-2: segundo pesado (futeba-general, sem emuladores: portas fixas) + pool leve.
#              Desde 12/12/2026; antes só o pc-futeba-1 pegava futeba-general e a fila
#              de release/deploy andava em série. Pede .wslconfig com memory=22GB.
# pc-futeba-poller-1: só polling do E2E Gate.
$Runners = @(
  'pc-futeba-1|futeba-general,futeba-emulators,futeba-linux,pc-wsl|11G|800%'
  'pc-futeba-2|futeba-general,futeba-linux,pc-wsl|10G|600%'
  'pc-futeba-3|futeba-linux,pc-wsl|3G|300%'
  'pc-futeba-poller-1|futeba-poller,pc-wsl|1G|50%'
) -join ';'

function Invoke-Wsl([string]$Script) {
  $psi = New-Object System.Diagnostics.ProcessStartInfo 'wsl.exe'
  $psi.Arguments = "-d $Distro -u root -- bash -s"
  $psi.UseShellExecute = $false
  $psi.RedirectStandardInput = $true
  # No PowerShell 5.1 o StandardInput usa Console.InputEncoding e, se for UTF-8 com
  # preâmbulo, grava um BOM antes do script (o bash lê "﻿export"). Sem BOM aqui.
  $prevEnc = [Console]::InputEncoding
  [Console]::InputEncoding = New-Object System.Text.UTF8Encoding $false
  try { $p = [System.Diagnostics.Process]::Start($psi) } finally { [Console]::InputEncoding = $prevEnc }
  $bytes = (New-Object System.Text.UTF8Encoding $false).GetBytes(($Script -replace "`r`n", "`n"))
  $p.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
  $p.StandardInput.Close()
  $p.WaitForExit()
  if ($p.ExitCode -ne 0) { throw "setup dentro do WSL falhou (exit $($p.ExitCode))" }
}

if ($Status) {
  wsl -d $Distro -u root -- systemctl list-units 'actions.runner.*' --no-legend --plain
  # Sem aspas duplas no jq: o PowerShell 5.1 as remove ao chamar um .exe.
  gh api "repos/$Repo/actions/runners" --jq '.runners[] | [.name, .status, (.busy|tostring), (.labels|map(.name)|tostring)] | @tsv'
  return
}

if (-not ((wsl -l -q) -match [regex]::Escape($Distro))) {
  Write-Host "Instalando a distro $Distro..."
  wsl --install -d $Distro --no-launch --web-download
  wsl -d $Distro -u root -- true
}

$version = gh api repos/actions/runner/releases/latest --jq '.tag_name' | ForEach-Object { $_.TrimStart('v') }
$token = gh api --method POST "repos/$Repo/actions/runners/registration-token" --jq '.token'
if (-not $token) { throw 'gh não gerou o token de registro (precisa ser admin do repo)' }

# Distro já com systemd e sem /mnt/c: o wsl.conf vale e não há motivo para reiniciá-la
# (o terminate mataria jobs em andamento só para acrescentar um runner).
$jaConfigurada = (wsl -d $Distro -u root -- sh -c 'test -d /run/systemd/system && ! mountpoint -q /mnt/c && echo ok') -eq 'ok'

$setup = Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot 'setup.sh')
$header = @"
export REPO_URL='https://github.com/$Repo'
export RUNNER_VERSION='$version'
export REG_TOKEN='$token'
export RUNNERS='$Runners'
export SKIP_PACKAGES='$([int][bool]$SkipPackages)'
"@
Invoke-Wsl ($header + "`n" + $setup)
Remove-Variable token, header

# Primeira vez (systemd, automount off): reinicia só esta distro para o wsl.conf valer.
if (-not $jaConfigurada) { wsl --terminate $Distro | Out-Null }

# Mantém a distro (e os runners) de pé enquanto o Renan estiver logado.
$taskName = 'GitHub Runners WSL (futeba)'
$existing = Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
if ($existing -and $existing.Principal.LogonType -eq 'S4U') {
  # Já trocada pelo autostart.ps1 (inicialização, sem logon): não rebaixar para a de logon.
  Start-ScheduledTask -TaskName $taskName
  Start-Sleep -Seconds 20
  & $PSCommandPath -Status -Distro $Distro
  return
}
$action = New-ScheduledTaskAction -Execute 'conhost.exe' -Argument "--headless wsl.exe -d $Distro -u root -- sleep infinity"
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1)
Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Settings $settings -Force | Out-Null
Start-ScheduledTask -TaskName $taskName
Start-Sleep -Seconds 20
& $PSCommandPath -Status -Distro $Distro
