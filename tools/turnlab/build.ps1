Set-Location $PSScriptRoot
$portable = (Resolve-Path '..\..\..\.portable-android').Path
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-24'
$env:GRADLE_USER_HOME = "$portable\gradle-user-home"
$env:ANDROID_HOME = "$portable\sdk"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& .\gradlew.bat assembleDebug --offline --console=plain @args
exit $LASTEXITCODE
