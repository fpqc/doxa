# Run in PowerShell 7. Without tasks, check the WSL environment only.
[CmdletBinding()]
param(
    [ValidatePattern('^[a-z0-9][a-z0-9_-]{0,47}$')][string]$Label,
    [switch]$Offline,
    [string[]]$Tasks = @()
)
$ErrorActionPreference = 'Stop'
if (!$Label -and $env:CODEX_THREAD_ID) {
    $bytes = [Text.Encoding]::UTF8.GetBytes($env:CODEX_THREAD_ID)
    $Label = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).Substring(0,12).ToLowerInvariant()
}
if (!$Label) { throw 'Supply a stable, unique -Label for this agent.' }
$stem = "monitor-$Label"
$guard = [Threading.Mutex]::new($false, "Local\DoxaBuild-$Label")
try { $owned = $guard.WaitOne(0) } catch [Threading.AbandonedMutexException] { $owned = $true }
if (!$owned) { $guard.Dispose(); throw "Monitor $Label is busy." }
$monitorRun = $null
Push-Location (Resolve-Path "$PSScriptRoot/../..")
try {
    New-Item -ItemType Directory -Force build | Out-Null
    $log = Join-Path (Get-Location) "build/$stem.log"
    Add-Content -LiteralPath $log -Value "----- $(Get-Date) | WSL $Label | $Tasks -----"
    $viewer = Resolve-Path 'tools/doxa-remote/Watch-Build.ps1'
    $monitorRun = & $viewer -Log $log -StartMinimized
    $minimum = if ($Tasks.Count) { 12GB } else { 2GB }
    $ram = (Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory * 1KB
    Get-PSDrive C,Y *>> $log
    Add-Content -LiteralPath $log -Value "Available physical memory $ram bytes"
    if ((Get-PSDrive Y).Free -lt $minimum) { throw 'Low space on Y' }
    if ($Tasks.Count -and $ram -lt 2.5GB) { throw 'Gradle needs at least 2.5 GiB of free Windows RAM' }
    $mode = if ($Offline) { 'offline' } else { 'normal' }
    foreach ($task in $Tasks) {
        if ($task -cnotmatch '^:[a-zA-Z0-9_:-]+$') { throw "Invalid task name $task" }
    }
    & wsl.exe -d Ubuntu-Calibre --exec bash -c 'cd "$HOME/src/doxa" && exec bash tools/wsl/build.sh "$@"' doxa $mode @Tasks *>> $log
    $rc = $LASTEXITCODE
    if ($rc) { throw "WSL preflight or build failed ($rc). See $log" }
    Add-Content -LiteralPath $log -Value $(if ($Tasks.Count) { 'BUILD PASSED' } else { 'PREFLIGHT PASSED' })
} catch {
    Add-Content -LiteralPath $log -Value "FAILED $_"
    throw
} finally {
    if ($monitorRun) {
        Add-Content -LiteralPath $log -Value "----- monitor closed $monitorRun -----" -ErrorAction Continue
    }
    if ($log) { Get-Content -LiteralPath $log -Tail 12 }
    Pop-Location
    $guard.ReleaseMutex()
    $guard.Dispose()
}
