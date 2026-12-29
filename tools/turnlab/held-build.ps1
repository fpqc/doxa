Set-Location $PSScriptRoot
$sdk = (Resolve-Path '../../../.portable-android/sdk').Path
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-24'
$platform = "$sdk/platforms/android-37.0/android.jar"
New-Item -ItemType Directory -Force build/held | Out-Null
& "$env:JAVA_HOME/bin/javac.exe" --release 11 -cp $platform -d build/held HeldTap.java
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& "$sdk/build-tools/36.0.0/d8.bat" --min-api 33 --lib $platform --output build/held/taps.jar build/held/HeldTap.class
exit $LASTEXITCODE
