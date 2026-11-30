<#
  Faz os runners do PC subirem na inicialização do Windows, sem ninguém logado
  (depois de um reinício do Windows Update, por exemplo). Roda UMA vez, como
  administrador: tarefas S4U ("executar mesmo sem usuário conectado") exigem admin
  para registrar. Depois disso nada mais pede UAC.

    powershell -ExecutionPolicy Bypass -File scripts\ci\runners\pc-wsl\autostart.ps1

  Substitui a tarefa de logon criada pelo bootstrap.ps1 (mesmo nome). A tarefa roda
  com o usuário do Renan (a distro WSL é dele), sem privilégios elevados e sem
  senha guardada (S4U).
#>
param(
  [string]$Distro = 'Ubuntu-24.04',
  [string]$User = "$env:USERDOMAIN\$env:USERNAME"
)
$ErrorActionPreference = 'Stop'
$taskName = 'GitHub Runners WSL (futeba)'

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)  # 'Administrators' falha no Windows em pt-BR
if (-not $isAdmin) { throw 'Rode como administrador (uma vez só).' }

# Na sessão 0 não há console: wsl.exe direto, sem conhost.
$action = New-ScheduledTaskAction -Execute "$env:WINDIR\System32\wsl.exe" -Argument "-d $Distro -u root -- sleep infinity"
$boot = New-ScheduledTaskTrigger -AtStartup
$boot.Delay = 'PT1M'   # deixa a rede e o serviço do WSL subirem
$logon = New-ScheduledTaskTrigger -AtLogOn -User $User
$principal = New-ScheduledTaskPrincipal -UserId $User -LogonType S4U -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
  -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1) `
  -MultipleInstances IgnoreNew -StartWhenAvailable
Register-ScheduledTask -TaskName $taskName -Action $action -Trigger @($boot, $logon) `
  -Principal $principal -Settings $settings -Force | Out-Null
Write-Host "Tarefa '$taskName' registrada (inicialização + logon, S4U, sem elevação)."
