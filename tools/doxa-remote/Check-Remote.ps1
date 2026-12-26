# Run from PowerShell on the shared Windows host. Only the observer has a window.
param(
    [switch]$Reproduce, [switch]$NoMonitor,
    [ValidatePattern('^[a-zA-Z0-9_-]{1,48}$')][string]$MonitorId
)
$ErrorActionPreference = 'Stop'
if (-not $MonitorId -and $env:CODEX_THREAD_ID) {
    $bytes = [Text.Encoding]::UTF8.GetBytes($env:CODEX_THREAD_ID)
    $MonitorId = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).Substring(0,12)
}
$stem = if ($MonitorId) { "monitor-$MonitorId" } else { 'monitor' }
$monitorRun = $null
Push-Location (Resolve-Path "$PSScriptRoot/../..")
try {
    New-Item -ItemType Directory -Force build | Out-Null
    $log = Join-Path (Get-Location) "build/$stem.log"
    Add-Content -LiteralPath $log -Value ("----- Doxa remote | " + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + " -----")
    if (-not $NoMonitor) {
        $existing = $null
        if ([System.Threading.Mutex]::TryOpenExisting("Local\DoxaHelperBuildMonitor-$stem",[ref]$existing)) {
            $existing.Dispose()
        } else {
            $viewer = Join-Path $PSScriptRoot 'Watch-Build.ps1'
            $monitorRun = & $viewer -Log $log -StartMinimized
        }
    }
    $mode = if ($Reproduce) { 'all' } else { 'quick' }
    & wsl.exe -d Ubuntu-Calibre --exec bash -c 'export DOXA_MONITOR_DIR="$PWD/build"; cd "$HOME/src/doxa" && exec flock "$HOME/src/.doxa-build.lock" bash tools/doxa-remote/check.sh "$@"' helper $mode $stem
    $code = $LASTEXITCODE
    Get-Content -LiteralPath $log -Tail 25
    if ($code -ne 0) { throw "Helper checks failed ($code). See $log" }
} finally {
    if ($monitorRun) {
        Add-Content -LiteralPath $log -Value "----- monitor closed $monitorRun -----" -ErrorAction Continue
    }
    Pop-Location
}
