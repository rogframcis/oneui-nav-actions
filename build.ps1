param(
    [string]$JavaHome = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "" }),
    [string]$AndroidHome = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "" }),
    [string]$BuildToolsVersion = "36.0.0",
    [string]$CompileSdk = "36",
    [string]$XposedApiJar = $(if ($env:XPOSED_API_JAR) { $env:XPOSED_API_JAR } else { "" }),
    [string]$KeystorePath = $(if ($env:KEYSTORE_PATH) { $env:KEYSTORE_PATH } else { "" }),
    [string]$KeystorePass = $(if ($env:KEYSTORE_PASS) { $env:KEYSTORE_PASS } else { "" }),
    [string]$KeyPass = $(if ($env:KEY_PASS) { $env:KEY_PASS } else { "" }),
    [string]$KeyAlias = $(if ($env:KEY_ALIAS) { $env:KEY_ALIAS } else { "" }),
    [switch]$Unsigned
)

$ErrorActionPreference = "Stop"

$ProjDir = $PSScriptRoot
if (-not $JavaHome -or -not (Test-Path $JavaHome)) {
    throw "JAVA_HOME is not set or does not exist. Pass -JavaHome or set `$env:JAVA_HOME."
}
if (-not $AndroidHome -or -not (Test-Path $AndroidHome)) {
    throw "ANDROID_HOME is not set or does not exist. Pass -AndroidHome or set `$env:ANDROID_HOME."
}
if (-not $XposedApiJar) {
    $XposedApiJar = Join-Path $ProjDir "libs\xposed-api-82.jar"
}
if (-not (Test-Path $XposedApiJar)) {
    throw "xposed-api-82.jar not found at '$XposedApiJar'. Pass -XposedApiJar or set `$env:XPOSED_API_JAR."
}

$BuildTools = Join-Path $AndroidHome "build-tools\$BuildToolsVersion"
$AndroidJar = Join-Path $AndroidHome "platforms\android-$CompileSdk\android.jar"
if (-not (Test-Path $BuildTools)) { throw "Build-tools not found: $BuildTools" }
if (-not (Test-Path $AndroidJar)) { throw "android.jar not found: $AndroidJar" }

if (-not $Unsigned) {
    if (-not $KeystorePath -or -not (Test-Path $KeystorePath)) {
        throw "KEYSTORE_PATH is missing or not found. Provide signing env vars/params or pass -Unsigned."
    }
    if (-not $KeystorePass) { throw "KEYSTORE_PASS is required for signing." }
    if (-not $KeyAlias) { throw "KEY_ALIAS is required for signing." }
    if (-not $KeyPass) { $KeyPass = $KeystorePass }
}

$BuildDir   = Join-Path $ProjDir "build"
$ResFlatDir = Join-Path $BuildDir "res_flat"
$GenDir     = Join-Path $BuildDir "gen"
$ClassesDir = Join-Path $BuildDir "classes"
$DexDir     = Join-Path $BuildDir "dex"
$OutApk     = if ($Unsigned) { Join-Path $BuildDir "OneUINavActions-v1.0.0-unsigned.apk" } else { Join-Path $BuildDir "OneUINavActions-v1.0.0.apk" }

foreach ($d in @($BuildDir, $ResFlatDir, $GenDir, $ClassesDir, $DexDir)) {
    if (Test-Path $d) { Remove-Item -Recurse -Force $d }
    New-Item -ItemType Directory -Force -Path $d | Out-Null
}

Write-Host "[1/6] aapt2 compile resources..."
& "$BuildTools\aapt2.exe" compile --dir "$ProjDir\app\src\main\res" -o "$ResFlatDir\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] aapt2 link..."
& "$BuildTools\aapt2.exe" link `
    -I $AndroidJar `
    --manifest "$ProjDir\app\src\main\AndroidManifest.xml" `
    -A "$ProjDir\app\src\main\assets" `
    --java $GenDir `
    -o "$BuildDir\unaligned.apk" `
    "$ResFlatDir\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] javac compile..."
$javaFiles = @(Get-ChildItem -Recurse -Filter *.java "$ProjDir\app\src\main\java", $GenDir | ForEach-Object { $_.FullName })
& "$JavaHome\bin\javac.exe" `
    --release 11 `
    -encoding UTF-8 `
    -cp "$AndroidJar;$XposedApiJar" `
    -d $ClassesDir `
    $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] d8 dex..."
$classFiles = @(Get-ChildItem -Recurse -Filter *.class $ClassesDir | ForEach-Object { $_.FullName })
$env:JAVA_HOME = $JavaHome
& "$BuildTools\d8.bat" --release --min-api 33 --lib $AndroidJar --output $DexDir $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] package classes.dex & zipalign..."
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$BuildDir\unaligned.apk", [System.IO.Compression.ZipArchiveMode]::Update)
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$DexDir\classes.dex", "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
$zip.Dispose()

& "$BuildTools\zipalign.exe" -f -p 4 "$BuildDir\unaligned.apk" "$BuildDir\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

if ($Unsigned) {
    Copy-Item "$BuildDir\aligned.apk" $OutApk -Force
    Write-Host "[6/6] skipped signing (-Unsigned)"
} else {
    Write-Host "[6/6] sign APK..."
    & "$BuildTools\apksigner.bat" sign `
        --ks $KeystorePath --ks-pass "pass:$KeystorePass" --key-pass "pass:$KeyPass" --ks-key-alias $KeyAlias `
        --out $OutApk "$BuildDir\aligned.apk"
    if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }
    & "$BuildTools\apksigner.bat" verify --verbose $OutApk | Select-Object -First 8
}

$sizeKb = [Math]::Round((Get-Item $OutApk).Length / 1KB, 1)
Write-Host "SUCCESS: $OutApk ($sizeKb KB)"
