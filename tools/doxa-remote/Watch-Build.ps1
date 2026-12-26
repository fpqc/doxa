# One observer per log name. Closing the terminal cannot signal the build.
param(
    [Parameter(Mandatory)][string]$Log,
    [string]$RunId,
    [switch]$StartMinimized
)
if ($StartMinimized) {
    $id = [guid]::NewGuid().ToString('N')
    $exe = (Get-Command pwsh -CommandType Application | Select-Object -First 1).Source
    $path = (Resolve-Path -LiteralPath $Log).Path
    $command = '"{0}" -NoProfile -File "{1}" -Log "{2}" -RunId {3}' -f $exe, $PSCommandPath, $path, $id
    # SW_SHOWMINNOACTIVE. The caller owns only this run's completion marker.
    $shell = New-Object -ComObject WScript.Shell
    [void]$shell.Run($command, 7, $false)
    return $id
}
$stem = [IO.Path]::GetFileNameWithoutExtension($Log)
$mutex = [System.Threading.Mutex]::new($false,"Local\DoxaHelperBuildMonitor-$stem")
try {
    try { $owns = $mutex.WaitOne(0) }
    catch [System.Threading.AbandonedMutexException] { $owns = $true }
    if (-not $owns) { return }
    $Host.UI.RawUI.WindowTitle = if ($stem -eq 'monitor') { 'monitor' } else { 'monitor | ' + ($stem -replace '^monitor-', '') }
    Write-Host 'Doxa    Closing this monitor does not stop the build.' -ForegroundColor Cyan
    Write-Host $Log -ForegroundColor DarkGray
    Get-Content -LiteralPath $Log -Tail 20 -Wait -Encoding UTF8 | ForEach-Object {
        if ($RunId -and $_ -eq "----- monitor closed $RunId -----") { exit 0 }
        if ($_ -match '^\[(\d+)/(\d+)\] (.+)') {
            $done = 100 * ([int]$Matches[1] - 1) / [int]$Matches[2]
            Write-Progress -Activity 'Doxa build phases' -Status $Matches[3] -PercentComplete $done
            Write-Host $_ -ForegroundColor Cyan
        } elseif ($_ -match '^BUILD (PASSED|FAILED)') {
            Write-Progress -Activity 'Doxa build phases' -Completed
            Write-Host $_ -ForegroundColor $(if ($Matches[1] -eq 'PASSED') { 'Green' } else { 'Red' })
        } else { Write-Host $_ }
    }
} finally {
    if ($owns) { $mutex.ReleaseMutex() }
    $mutex.Dispose()
}
