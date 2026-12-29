Set-Location $PSScriptRoot
$clang = '../../../.portable-android/sdk/ndk/30.0.16248370/toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
New-Item -ItemType Directory -Force build/hintLibs/arm64-v8a | Out-Null
& $clang --target=aarch64-linux-android33 -O2 -shared -fPIC '-Wl,-z,max-page-size=16384' '-Wl,--no-undefined' hint.c -landroid -ldl -o build/hintLibs/arm64-v8a/libturnhint.so
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& ./build.ps1 assembleRelease -PhintLab
exit $LASTEXITCODE
