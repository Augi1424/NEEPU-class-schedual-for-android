param(
    [string]$JdkHome = "C:\Users\YourName\AppData\Local\Programs\jdk-17",
    [string]$SdkDir = "C:\Users\YourName\AppData\Local\Android\Sdk",
    [string]$AsciiBuildDir = "C:\kebiao-build"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (Test-Path $JdkHome) { $env:JAVA_HOME = $JdkHome }
$env:ANDROID_HOME = $SdkDir

# Windows 下中文工程路径会导致测试类加载失败，自动切到纯英文目录构建
$workDir = $root
if ($root -match '[^\x00-\x7F]') {
    $workDir = $AsciiBuildDir
    Write-Host "工程路径含中文，自动在纯英文目录构建：$workDir" -ForegroundColor Yellow
    if (-not (Test-Path $workDir)) { New-Item -ItemType Directory -Path $workDir | Out-Null }

    $excludeDirs = @('build', '.gradle', '.kotlin', '.idea')
    Get-ChildItem -LiteralPath $root -Recurse -File -Force | Where-Object {
        $rel = $_.FullName.Substring($root.Length).TrimStart('\')
        $parts = $rel -split '\\'
        -not ($parts | Where-Object { $excludeDirs -contains $_ }) -and
        $_.Name -ne 'local.properties' -and
        $_.Extension -notin @('.xls', '.xlsx', '.apk')
    } | ForEach-Object {
        $rel = $_.FullName.Substring($root.Length).TrimStart('\')
        $target = Join-Path $workDir $rel
        $parent = Split-Path $target
        if (-not (Test-Path $parent)) { New-Item -ItemType Directory -Path $parent -Force | Out-Null }
        Copy-Item -LiteralPath $_.FullName -Destination $target -Force
    }
}

$sdkForProps = ($SdkDir -replace '\\', '/')
Set-Content -LiteralPath (Join-Path $workDir "local.properties") -Value "sdk.dir=$sdkForProps" -Encoding ASCII

$localGradle = "C:\Users\YourName\AppData\Local\Programs\gradle-8.9\bin\gradle.bat"
$gradleExe = if (Test-Path $localGradle) { $localGradle } else { Join-Path $workDir "gradlew.bat" }

Write-Host "JAVA_HOME = $env:JAVA_HOME" -ForegroundColor Cyan
Write-Host "使用构建器：$gradleExe" -ForegroundColor Cyan

Set-Location $workDir
& $gradleExe :app:assembleDebug :app:testDebugUnitTest --console=plain
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed ($LASTEXITCODE)" }

$builtApk = Join-Path $workDir "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $builtApk)) { throw "APK not found: $builtApk" }

# 同步回项目目录方便查找（APK 文件名跟随 build.gradle.kts 中的 versionName）
$gradleBuildText = Get-Content -LiteralPath (Join-Path $root "app\build.gradle.kts") -Raw
$vm = [regex]::Match($gradleBuildText, 'versionName\s*=\s*"([^"]+)"')
$versionName = if ($vm.Success) { $vm.Groups[1].Value } else { "debug" }
$destRootApk = Join-Path $root "我的课表-v$versionName.apk"
$destStdApkDir = Join-Path $root "app\build\outputs\apk\debug"
if (-not (Test-Path $destStdApkDir)) { New-Item -ItemType Directory -Path $destStdApkDir -Force | Out-Null }
Copy-Item -LiteralPath $builtApk -Destination (Join-Path $destStdApkDir "app-debug.apk") -Force
Copy-Item -LiteralPath $builtApk -Destination $destRootApk -Force

$sizeMb = [math]::Round((Get-Item $destRootApk).Length / 1MB, 2)
Write-Host "构建成功！APK 已放到：$destRootApk ($sizeMb MB)" -ForegroundColor Green
