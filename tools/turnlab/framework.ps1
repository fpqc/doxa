# Build both lab variants against the same private SDK, without changing defaults.
param([switch]$Online)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$env:JAVA_HOME='C:\Program Files\Java\jdk-24'
$env:GRADLE_USER_HOME=(Resolve-Path ../../../.portable-android/gradle-user-home).Path
$env:ANDROID_HOME=(Resolve-Path build/framework/sdk).Path
$env:Path="$env:JAVA_HOME\bin;$env:Path"
$flags = @('--console=plain','-PlabSdkMinor=1')
if (!$Online) { $flags += '--offline' }
foreach ($variant in 'stable','original') {
    $bom = if ($variant -eq 'stable') {'2026.12.00'} else {'2026.06.01'}
    & .\gradlew.bat assembleDebug "-Pbom=$bom" @flags *> "build/framework/$variant.log"
    if ($LASTEXITCODE) { Get-Content "build/framework/$variant.log" -Tail 35; exit $LASTEXITCODE }
    Copy-Item build/outputs/apk/debug/*.apk "build/framework/$variant.apk"
    Get-FileHash "build/framework/$variant.apk"
}
