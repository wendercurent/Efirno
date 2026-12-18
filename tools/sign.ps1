# Sign a local release with a per-project key. Keep .tools/signing private and backed up.
param(
    [ValidateSet('Efirno.apk','Efirno-arm64.apk','Efirno-armv7.apk')]
    [string]$OutputName = 'Efirno.apk'
)
$ErrorActionPreference = 'Stop'
if (!$env:ANDROID_HOME -or !$env:JAVA_HOME) { throw 'Set ANDROID_HOME and JAVA_HOME first.' }
$root = Split-Path -Parent $PSScriptRoot
$unsigned = Join-Path $root 'app\build\outputs\apk\release\app-release-unsigned.apk'
if (!(Test-Path -LiteralPath $unsigned)) { throw 'Run gradlew.bat assembleRelease first.' }
$private = Join-Path $root '.tools\signing'
New-Item -ItemType Directory -Path $private -Force | Out-Null
$key = Join-Path $private 'volna.p12'
$secret = Join-Path $private 'store.pass'
if (!(Test-Path -LiteralPath $key)) {
    if (!(Test-Path -LiteralPath $secret)) {
        $bytes = New-Object byte[] 32
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        $rng.GetBytes($bytes)
        $rng.Dispose()
        [Convert]::ToBase64String($bytes) | Set-Content -LiteralPath $secret -Encoding ascii
    }
    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore $key -storetype PKCS12 -storepass:file $secret -alias volna -keyalg RSA -keysize 3072 -validity 12000 -dname "CN=Volna Android"
    if ($LASTEXITCODE) { throw 'Could not generate key' }
}
$signer = Join-Path $env:ANDROID_HOME 'build-tools\36.1.0\apksigner.bat'
$apk = Join-Path $root $OutputName
& $signer sign --ks $key --ks-pass "file:$secret" --ks-key-alias volna --out $apk $unsigned
if ($LASTEXITCODE) { throw 'Signing failed' }
& $signer verify --verbose --print-certs $apk
if ($LASTEXITCODE) { throw 'Verification failed' }
Get-FileHash -LiteralPath $apk -Algorithm SHA256
