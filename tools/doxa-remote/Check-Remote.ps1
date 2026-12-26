# Run from PowerShell on the shared Windows host. Only the observer has a window.
param([switch]$Reproduce, [switch]$NoMonitor)
$ErrorActionPreference = 'Stop'
Push-Location (Resolve-Path "$PSScriptRoot/../..")
try {
    New-Item -ItemType Directory -Force build | Out-Null
    $log = Join-Path (Get-Location) 'build/monitor.log'
    Add-Content -LiteralPath $log -Value ("----- Doxa remote | " + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + " -----")
    if (-not $NoMonitor) {
        $existing = $null
        if ([System.Threading.Mutex]::TryOpenExisting('Local\DoxaHelperBuildMonitor',[ref]$existing)) {
            $existing.Dispose()
        } else {
            $viewer = Join-Path $PSScriptRoot 'Watch-Build.ps1'
            Start-Process -FilePath (Get-Command pwsh).Source -ArgumentList @(
                '-NoProfile','-File', ('"{0}"' -f $viewer), '-Log', ('"{0}"' -f $log)
            ) -WindowStyle Normal
        }
    }
    $mode = if ($Reproduce) { 'all' } else { 'quick' }
    & wsl.exe -d Ubuntu-Calibre -- bash tools/doxa-remote/check.sh $mode
    $code = $LASTEXITCODE
    Get-Content -LiteralPath $log -Tail 25
    if ($code -ne 0) { throw "Helper checks failed ($code). See $log" }
} finally {
    Pop-Location
}
