param(
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$SdkDir = $env:ANDROID_HOME,
    [string]$AsciiBuildDir = "C:\kebiao-build"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $SdkDir) { $SdkDir = $env:ANDROID_SDK_ROOT }
if (-not $SdkDir) {
    $propsFile = Join-Path $root "local.properties"
    if (Test-Path $propsFile) {
        $line = Get-Content -LiteralPath $propsFile | Where-Object { $_ -match '^\s*sdk\.dir\s*=' } | Select-Object -First 1
        if ($line) { $SdkDir = ($line -replace '^\s*sdk\.dir\s*=\s*', '').Trim() }
    }
}
if (-not $SdkDir -and -not (Test-Path (Join-Path $root "local.properties"))) {
    throw "未找到 Android SDK 路径：请设置环境变量 ANDROID_HOME，或传入 -SdkDir，或在项目根目录创建 local.properties 写入 sdk.dir。"
}
if ($JdkHome -and (Test-Path $JdkHome)) { $env:JAVA_HOME = $JdkHome }
if ($SdkDir) { $env:ANDROID_HOME = $SdkDir }

# Windows 下中文工程路径可能导致单测类加载失败，自动镜像到纯英文目录构建（排除 .git 与个人表格）
$workDir = $root
if ($root -match '[^\x00-\x7F]') {
    $workDir = $AsciiBuildDir
    Write-Host "工程路径含中文，自动镜像到纯英文目录构建：$workDir" -ForegroundColor Yellow
    robocopy $root $workDir /E /XD build .gradle .kotlin .idea .git /XF local.properties *.xls *.xlsx *.apk *.zip | Out-Null
    if ($LASTEXITCODE -ge 8) { throw "源码镜像失败 (robocopy exit code: $LASTEXITCODE)" }
    $global:LASTEXITCODE = 0
}

if ($SdkDir) {
    $sdkForProps = ($SdkDir -replace '\\', '/')
    Set-Content -LiteralPath (Join-Path $workDir "local.properties") -Value "sdk.dir=$sdkForProps" -Encoding ASCII
}

$gradleCmd = Get-Command gradle -ErrorAction SilentlyContinue
$gradleExe = if ($gradleCmd) { $gradleCmd.Source } else { Join-Path $workDir "gradlew.bat" }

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
