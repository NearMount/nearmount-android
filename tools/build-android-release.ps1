# Builds the signed Android release APK.
# Requires keystore.properties and a release keystore in NEARMOUNT_SIGNING_DIR (outside the repo).
# Output: dist\android\NearMount-<Version>.apk
param(
    [string]$Version = "0.1.0",
    [switch]$SkipNative
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$android = Join-Path $root "android\android"

# Signing material is stored outside the repository and is never committed.
$signingDir = $env:NEARMOUNT_SIGNING_DIR
if (-not $signingDir) {
    throw "Set NEARMOUNT_SIGNING_DIR to the folder containing keystore.properties."
}
if (-not (Test-Path (Join-Path $signingDir "keystore.properties"))) {
    throw "keystore.properties is missing at $signingDir; configure release signing first."
}
$env:NEARMOUNT_SIGNING_DIR = $signingDir

if (-not $env:JAVA_HOME) {
    $studioJbr = Join-Path ${env:ProgramFiles} "Android\Android Studio\jbr"
    if (Test-Path $studioJbr) { $env:JAVA_HOME = $studioJbr }
}
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
if (-not $env:ANDROID_NDK_HOME) {
    $ndks = Get-ChildItem (Join-Path $sdk "ndk") -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending
    if ($ndks) { $env:ANDROID_NDK_HOME = $ndks[0].FullName }
}
if (-not $env:RUSTC) {
    $rustc = Get-ChildItem (Join-Path $env:USERPROFILE ".rustup\toolchains") -Filter "rustc.exe" -Recurse -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -like "*pc-windows-msvc*" } | Select-Object -First 1
    if ($rustc) { $env:RUSTC = $rustc.FullName }
}
$rustTarget = if ($env:RUST_TARGET_DIR) { $env:RUST_TARGET_DIR } else { Join-Path $env:TEMP "NearMount\rust-target" }

if (-not $SkipNative) {
    Write-Host "Building Android native library (arm64-v8a, x86_64)..."
    Push-Location (Join-Path $root "rust")
    try {
        $env:CARGO_TARGET_DIR = $rustTarget
        # cargo ndk sets linker/AR environment for every Android ABI.
        cargo ndk -t arm64-v8a -t x86_64 --platform 34 build --release -p dc-android-ffi
        if ($LASTEXITCODE -ne 0) { throw "cargo ndk build failed" }
    } finally { Pop-Location }

    $jni = Join-Path $android "app\src\main\jniLibs"
    New-Item -ItemType Directory -Force -Path (Join-Path $jni "arm64-v8a") | Out-Null
    New-Item -ItemType Directory -Force -Path (Join-Path $jni "x86_64") | Out-Null
    Copy-Item (Join-Path $rustTarget "aarch64-linux-android\release\libdc_android_ffi.so") (Join-Path $jni "arm64-v8a\libdc_android_ffi.so") -Force
    Copy-Item (Join-Path $rustTarget "x86_64-linux-android\release\libdc_android_ffi.so") (Join-Path $jni "x86_64\libdc_android_ffi.so") -Force
}

$gradle = $null
if ($env:NEARMOUNT_GRADLE) { $gradle = $env:NEARMOUNT_GRADLE }
elseif ($env:GRADLE_HOME) { $gradle = Join-Path $env:GRADLE_HOME "bin\gradle.bat" }
else {
    $wrapper = Join-Path $env:USERPROFILE ".gradle\wrapper\dists"
    $cand = Get-ChildItem $wrapper -Filter "gradle.bat" -Recurse -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -match "gradle-8\.7" } | Select-Object -First 1
    if ($cand) { $gradle = $cand.FullName }
    else {
        $cmd = Get-Command gradle.bat -ErrorAction SilentlyContinue
        if ($cmd) { $gradle = $cmd.Source }
    }
}
if (-not $gradle -or -not (Test-Path $gradle)) { throw "Gradle 8.7 not found; set NEARMOUNT_GRADLE or install Gradle." }

Push-Location $android
try {
    & $gradle assembleRelease --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle release build failed" }
} finally { Pop-Location }

$built = Join-Path $android "app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $built)) { throw "Release APK was not produced: $built" }
$outDir = Join-Path $root "dist\android"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$output = Join-Path $outDir "NearMount-$Version.apk"
Copy-Item $built $output -Force
Get-Item $output | Select-Object FullName, Length, LastWriteTime
