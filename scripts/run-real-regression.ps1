param(
    [string]$CurrentXls = "C:\Users\YourName\Desktop\大学文件\学生个人课表_2025000000000_2026-2027-1.xls",
    [string]$OldXls = "C:\Users\YourName\Desktop\大学文件\学生个人课表_2025000000000.xls",
    [string]$PlanXls = "D:\课表app\2025级培养方案及完成情况.xls",
    [string]$JdkHome = "C:\Users\YourName\AppData\Local\Programs\jdk-17",
    [string]$SdkDir = "C:\Users\YourName\AppData\Local\Android\Sdk",
    [string]$AsciiBuildDir = "C:\kebiao-build"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
foreach ($p in @($CurrentXls, $OldXls, $PlanXls)) {
    if (-not (Test-Path -LiteralPath $p)) { throw "文件不存在：$p" }
}
if (Test-Path $JdkHome) { $env:JAVA_HOME = $JdkHome }
$env:ANDROID_HOME = $SdkDir

# 自动把含中文路径的源码暂存到纯英文目录跑测试
$workDir = $root
if ($root -match '[^\x00-\x7F]') {
    $workDir = $AsciiBuildDir
    Write-Host "工程路径含中文，自动暂存到纯英文目录运行测试：$workDir" -ForegroundColor Yellow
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

Write-Host "开始只读解析你的 3 份真实 .xls 原件（不会把文件复制进项目）..." -ForegroundColor Cyan
Set-Location $workDir
& $gradleExe :app:testDebugUnitTest --tests "com.augi.schedule.RealFixtureRegressionTest" `
    "-PcourseappCurrentSchedule=$CurrentXls" `
    "-PcourseappOldSchedule=$OldXls" `
    "-PcourseappPlan=$PlanXls" `
    --console=plain

$xml = Join-Path $workDir "app\build\test-results\testDebugUnitTest\TEST-com.augi.schedule.RealFixtureRegressionTest.xml"
if (Test-Path -LiteralPath $xml) {
    [xml]$doc = Get-Content -LiteralPath $xml -Encoding UTF8
    foreach ($tc in $doc.testsuite.testcase) {
        if ($tc.failure) {
            Write-Host "失败：$($tc.name) -> $($tc.failure.message)" -ForegroundColor Red
        } else {
            Write-Host "通过：$($tc.name)" -ForegroundColor Green
        }
    }
}
if ($LASTEXITCODE -ne 0) { throw "真文件回归测试存在失败" }
Write-Host "真实文件回归测试全部通过！" -ForegroundColor Green
