# Build the f7goods-agg Android release APK (signed).
#
# 仓库布局：<repo>/aggapp（本目录）+ <repo>/third_party/FluxTie（submodule，含 library 化改动）
# 环境要求：
#   JDK 21       $env:JAVA_HOME（默认 C:\Users\YShio\android-build\jdk21）
#   Android SDK  $env:ANDROID_HOME 或 ANDROID_SDK_ROOT（默认 C:\Users\YShio\Android\Sdk）
#                需要 platforms;android-37.0 + build-tools;36.0.0 + platform-tools
#   Gradle       仓库自带 wrapper 9.7.1（<repo>/gradlew.bat），不需要手装 Gradle
#   签名         <repo>/keystore.properties（不入库）或环境变量 F7_KEYSTORE_FILE /
#                F7_STORE_PASSWORD / F7_KEY_ALIAS / F7_KEY_PASSWORD
#
# 用法：powershell -ExecutionPolicy Bypass -File .\build-apk.ps1
$ErrorActionPreference = 'Stop'

$root    = Split-Path -Parent $MyInvocation.MyCommand.Path
$repo    = Split-Path -Parent $root
$jdk     = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Users\YShio\android-build\jdk21' }
$sdk     = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { 'C:\Users\YShio\Android\Sdk' }
$gradlew = Join-Path $repo 'gradlew.bat'

foreach ($p in @($jdk, $sdk)) {
    if (-not (Test-Path $p)) { throw "missing: $p" }
}
if (-not (Test-Path $gradlew)) { throw "Gradle wrapper not found: $gradlew" }
if (-not (Test-Path (Join-Path $repo 'third_party\FluxTie\app'))) {
    throw 'third_party/FluxTie 是空的，先执行 git submodule update --init --recursive'
}

$env:JAVA_HOME        = $jdk
$env:ANDROID_HOME     = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:PATH             = "$jdk\bin;$env:PATH"

$localProps = Join-Path $root 'local.properties'
if (-not (Test-Path $localProps)) {
    Set-Content -Path $localProps -Value ("sdk.dir=" + $sdk.Replace('\', '\\')) -Encoding ascii
}

& $gradlew -p $root :app:assembleRelease --no-daemon
if ($LASTEXITCODE -ne 0) { throw "gradle failed with exit code $LASTEXITCODE" }

$apk = Join-Path $root 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $apk)) { throw 'Build finished but the APK was not found.' }

Write-Host ''
Write-Host "APK: $apk" -ForegroundColor Green
