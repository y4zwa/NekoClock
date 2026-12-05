#requires -Version 7
$ErrorActionPreference = 'Stop'

$root = $PSScriptRoot
$sdk  = $env:ANDROID_SDK_ROOT
if (-not $sdk) { $sdk = $env:ANDROID_HOME }
if (-not $sdk) { throw 'Set ANDROID_SDK_ROOT (or ANDROID_HOME) to your Android SDK.' }

$bt   = Join-Path $sdk 'build-tools\36.0.0'
$jar  = Join-Path $sdk 'platforms\android-36\android.jar'
$jdk  = $env:JAVA_HOME
if (-not $jdk) { throw 'Set JAVA_HOME to a JDK 17 installation.' }
$py   = if ($env:PYTHON) { $env:PYTHON } else { 'python' }

$app = Join-Path $root 'app'
$out = Join-Path $root 'build'

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"

if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force (Join-Path $out 'gen'), (Join-Path $out 'classes'), (Join-Path $out 'dex') | Out-Null

Write-Host '[1/6] aapt2 compile'
& (Join-Path $bt 'aapt2.exe') compile --dir (Join-Path $app 'res') -o (Join-Path $out 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '[2/6] aapt2 link'
& (Join-Path $bt 'aapt2.exe') link -o (Join-Path $out 'base.apk') -I $jar `
    --manifest (Join-Path $app 'AndroidManifest.xml') `
    -R (Join-Path $out 'res.zip') `
    --java (Join-Path $out 'gen') `
    --auto-add-overlay `
    --min-sdk-version 26 --target-sdk-version 36
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

# aapt2 on Windows packs assets with backslashes; AssetManager needs forward slashes
& $py (Join-Path $root 'tools\inject_assets.py') (Join-Path $out 'base.apk') (Join-Path $app 'assets')
if ($LASTEXITCODE -ne 0) { throw 'asset injection failed' }

Write-Host '[3/6] javac'
$srcs = @()
$srcs += (Get-ChildItem -Recurse -Filter *.java (Join-Path $app 'src')).FullName
$srcs += (Get-ChildItem -Recurse -Filter *.java (Join-Path $out 'gen')).FullName
& (Join-Path $jdk 'bin\javac.exe') -encoding UTF-8 --release 17 -nowarn `
    -classpath $jar -d (Join-Path $out 'classes') $srcs
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '[4/6] d8'
$classes = (Get-ChildItem -Recurse -Filter *.class (Join-Path $out 'classes') | ForEach-Object FullName)
& (Join-Path $bt 'd8.bat') --min-api 26 --lib $jar --output (Join-Path $out 'dex') $classes
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '[5/6] package'
Copy-Item (Join-Path $out 'base.apk') (Join-Path $out 'unsigned.apk') -Force
& (Join-Path $jdk 'bin\jar.exe') uf (Join-Path $out 'unsigned.apk') -C (Join-Path $out 'dex') classes.dex
& (Join-Path $bt 'zipalign.exe') -f 4 (Join-Path $out 'unsigned.apk') (Join-Path $out 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host '[6/6] sign'
# The release key is local (gitignored). A fresh clone generates a dev key on first build.
$ks = Join-Path $root 'nekocount.keystore'
if (-not (Test-Path $ks)) {
    & (Join-Path $jdk 'bin\keytool.exe') -genkeypair -keystore $ks -alias nekocount `
        -storepass nekocount -keypass nekocount -keyalg RSA -keysize 2048 -validity 10000 `
        -dname 'CN=NekoCounter, O=yazwa, C=RU'
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
}
& (Join-Path $bt 'apksigner.bat') sign --ks $ks --ks-pass pass:nekocount --key-pass pass:nekocount `
    --ks-key-alias nekocount --out (Join-Path $out 'nekoclock.apk') (Join-Path $out 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

Write-Host ('APK: ' + (Join-Path $out 'nekoclock.apk') + ' (' + [math]::Round((Get-Item (Join-Path $out 'nekoclock.apk')).Length/1KB,1) + ' KB)')
