# Run in Windows PowerShell 7 from the downstream checkout. No network or push.
[CmdletBinding()]
param([ValidateSet('doxa','compose-content')][string]$Project = 'doxa')
$ErrorActionPreference = 'Stop'
$parent = Resolve-Path "$PSScriptRoot/../../.."
$branch = if ($Project -eq 'doxa') { 'Doxa' } else { 'master' }
$lock = [Threading.Mutex]::new($false,"Local\DoxaWindowsMirror-$Project")
try { $owned = $lock.WaitOne(0) } catch [Threading.AbandonedMutexException] { $owned = $true }
if (!$owned) { $lock.Dispose(); throw "Another agent is updating $Project." }
Push-Location (Join-Path $parent $Project)
try {
    $base = git rev-parse --verify HEAD
    if ($LASTEXITCODE -or (git branch --show-current) -cne $branch) { throw "Expected Windows $branch" }
    $name = "handoff-$([guid]::NewGuid().ToString('N')).bundle"
    New-Item -ItemType Directory -Force build | Out-Null
    $file = Join-Path (Get-Location) "build/$name"
    $export = @'
set -eu
dest="$PWD/build/$4"
cd "$HOME/src/$1"
test "$(git branch --show-current)" = "$2"
tip=$(git rev-parse HEAD)
if ! git merge-base --is-ancestor "$3" "$tip"; then
    echo "Windows has independent commits. Stop for review." >&2
    exit 1
fi
if [ "$3" != "$tip" ]; then
    git bundle create "$dest" "refs/heads/$2" "^$3"
fi
echo "$tip"
'@
    $tip = $export | wsl.exe -d Ubuntu-Calibre --exec bash -c 'tr -d "\r" | bash -se -- "$@"' handoff $Project $branch $base $name
    if ($LASTEXITCODE -or $tip -notmatch '^[0-9a-f]{40}$') { throw 'WSL export failed' }
    if ($tip -eq $base) { Write-Host "$Project already current at $base"; return }
    git fetch --no-tags --no-recurse-submodules $file "refs/heads/$branch"
    if ($LASTEXITCODE -or (git rev-parse FETCH_HEAD) -ne $tip) { throw 'Unexpected export. Retry.' }
    if ((git branch --show-current) -cne $branch -or (git rev-parse HEAD) -ne $base) {
        throw 'Windows checkout changed during export. Retry.'
    }
    git merge --ff-only --no-autostash --no-overwrite-ignore $tip
    if ($LASTEXITCODE -or (git rev-parse HEAD) -ne $tip) {
        throw 'Fast-forward blocked. Preserve Windows edits and resolve the conflict manually.'
    }
    git status -sb
} finally {
    if ($file -and (Test-Path -LiteralPath $file -PathType Leaf)) { Remove-Item -LiteralPath $file }
    Pop-Location
    $lock.ReleaseMutex()
    $lock.Dispose()
}
