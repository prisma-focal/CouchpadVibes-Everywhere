# Builds the CouchpadVibes Everywhere Android app and puts CouchpadVibes.apk next to the server (so phones can download it)
# and in .\dist.  Safe to run again at any time.
#
# On first run it downloads Java 17 and the Android SDK if they're missing, and shows Google's
# Android SDK license for you to accept (type y).  If a phone with USB debugging is plugged in,
# the app is installed on it too.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$android = Join-Path $root 'android'
$tools = Join-Path $env:LOCALAPPDATA 'CouchpadVibes-tools'
$oldTools = Join-Path $env:LOCALAPPDATA 'Vibekeys-tools'   # from before the rename: reuse, don't download again
if (-not (Test-Path $tools) -and (Test-Path $oldTools)) { $tools = $oldTools }
$arch = if ($env:PROCESSOR_ARCHITECTURE -eq 'ARM64') { 'aarch64' } else { 'x64' }
New-Item -ItemType Directory -Force (Join-Path $tools 'dl') | Out-Null

function Step($m) { Write-Host "`n==> $m" -ForegroundColor Cyan }

# ---------------------------------------------------------------- Java 17
Step 'Java 17'
$jdkDir = Join-Path $tools 'jdk-x'
$jdk = Get-ChildItem $jdkDir -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $jdk) {
    Write-Host 'Downloading Microsoft Build of OpenJDK 17...'
    $zip = Join-Path $tools 'dl\jdk.zip'
    Invoke-WebRequest "https://aka.ms/download-jdk/microsoft-jdk-17-windows-$arch.zip" -OutFile $zip -UseBasicParsing
    New-Item -ItemType Directory -Force $jdkDir | Out-Null
    tar -xf $zip -C $jdkDir
    $jdk = Get-ChildItem $jdkDir -Directory -Filter 'jdk-17*' | Select-Object -First 1
}
$env:JAVA_HOME = $jdk.FullName
$env:Path = (Join-Path $jdk.FullName 'bin') + ';' + $env:Path
Write-Host "Using $($jdk.FullName)"

# ---------------------------------------------------------------- Android SDK
Step 'Android SDK'
$sdk = if ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$sdkm = Join-Path $sdk 'cmdline-tools\latest\bin\sdkmanager.bat'
if (-not (Test-Path $sdkm)) {
    Write-Host 'Downloading Android command-line tools...'
    $zip = Join-Path $tools 'dl\cmdtools.zip'
    Invoke-WebRequest 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' -OutFile $zip -UseBasicParsing
    $tmp = Join-Path $sdk 'cmdline-tools\tmp'
    New-Item -ItemType Directory -Force $tmp | Out-Null
    tar -xf $zip -C $tmp
    Move-Item (Join-Path $tmp 'cmdline-tools') (Join-Path $sdk 'cmdline-tools\latest')
    Remove-Item $tmp -Recurse -Force
}
if (-not (Test-Path (Join-Path $sdk 'licenses\android-sdk-license'))) {
    Write-Host ''
    Write-Host 'Google requires you to accept the Android SDK license before building.' -ForegroundColor Yellow
    Write-Host 'Read each license and type  y  then Enter to accept.' -ForegroundColor Yellow
    & $sdkm "--sdk_root=$sdk" --licenses
    if (-not (Test-Path (Join-Path $sdk 'licenses\android-sdk-license'))) { throw 'The Android SDK license was not accepted, so the app cannot be built.' }
}
$need = @('platforms;android-35', 'build-tools;35.0.0', 'platform-tools') |
        Where-Object { -not (Test-Path (Join-Path $sdk ($_ -replace ';', '\'))) }
if ($need) {
    Write-Host "Installing: $($need -join ', ')"
    & $sdkm "--sdk_root=$sdk" @need
    if ($LASTEXITCODE -ne 0) { throw 'Installing Android SDK packages failed.' }
}
$escaped = $sdk.Replace('\', '\\').Replace(':', '\:')
Set-Content -Path (Join-Path $android 'local.properties') -Value "sdk.dir=$escaped" -Encoding ASCII

# ---------------------------------------------------------------- signing key
Step 'Signing key'
$ksProps = Join-Path $android 'keystore.properties'
$ksFile = 'couchpadvibes-release.jks'
if (Test-Path $ksProps) {   # an existing key (any file name) always wins: updates must keep the same signature
    $line = Get-Content $ksProps | Where-Object { $_ -like 'storeFile=*' } | Select-Object -First 1
    if ($line) { $ksFile = $line.Substring(10) }
}
$ks = Join-Path $android $ksFile
if (-not (Test-Path $ks) -or -not (Test-Path $ksProps)) {
    $bytes = New-Object byte[] 18
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $pw = [Convert]::ToBase64String($bytes).Replace('+', 'A').Replace('/', 'B').Replace('=', '')
    & keytool -genkeypair -keystore $ks -alias couchpadvibes -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass $pw -keypass $pw -dname 'CN=CouchpadVibes, O=CouchpadVibes' -storetype PKCS12
    if ($LASTEXITCODE -ne 0) { throw 'Creating the signing key failed.' }
    Set-Content -Path $ksProps -Encoding ASCII -Value @("storeFile=$ksFile", "storePassword=$pw", "keyAlias=couchpadvibes", "keyPassword=$pw")
    Write-Host "Created a new signing key. Back up android\$ksFile and keystore.properties."
} else {
    Write-Host "Using existing key android\$ksFile"
}

# ---------------------------------------------------------------- build
Step 'Building the app (first build downloads Gradle and takes a few minutes)'
Push-Location $android
try {
    & .\gradlew.bat assembleRelease --no-daemon
    if ($LASTEXITCODE -ne 0) { throw 'Gradle build failed (see the messages above).' }
} finally {
    Pop-Location
}
$apk = Join-Path $android 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $apk)) { throw "Build finished but $apk is missing." }
$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force $dist | Out-Null
Copy-Item $apk (Join-Path $dist 'CouchpadVibes.apk') -Force
Copy-Item $apk (Join-Path $root 'server\CouchpadVibes.apk') -Force
$size = [math]::Round((Get-Item $apk).Length / 1KB)
Write-Host "`nBuilt CouchpadVibes.apk ($size KB)" -ForegroundColor Green
Write-Host "  $dist\CouchpadVibes.apk"
Write-Host "  $root\server\CouchpadVibes.apk  (served to phones by CouchpadVibes Server)"

# ---------------------------------------------------------------- optional USB install
$adb = Join-Path $sdk 'platform-tools\adb.exe'
if (Test-Path $adb) {
    $devices = & $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\tdevice$' }
    if ($devices) {
        Step 'Installing on the connected phone'
        & $adb install -r $apk
    }
}

Write-Host "`nNext: start CouchpadVibes Server on the PC, then on the phone open the address it shows" -ForegroundColor Green
Write-Host "(http://<PC address>:47800) in the browser to download and install the app." -ForegroundColor Green
