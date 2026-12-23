param(
    [string]$CurrentXls = "",
    [string]$OldXls = "",
    [string]$PlanXls = "",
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
foreach ($p in @($CurrentXls, $OldXls, $PlanXls)) {
    if ($p -and -not (Test-Path -LiteralPath $p)) { throw "指定的文件不存在：$p" }
}
if (-not $CurrentXls -and -not $OldXls -and -not $PlanXls) {
    Write-Host "未传入真实 .xls 路径：本次只跑合成数据单元测试（3 项真实文件回归会自动跳过）。" -ForegroundColor Yellow
    Write-Host "如需跑真表回归：pwsh -File .\scripts\run-real-regression.ps1 -CurrentXls <本学期.xls> -OldXls <旧学期.xls> -PlanXls <培养方案.xls>" -ForegroundColor Yellow
}

if ($JdkHome -and (Test-Path $JdkHome)) { $env:JAVA_HOME = $JdkHome }
if ($SdkDir) { $env:ANDROID_HOME = $SdkDir }

$workDir = $root
if ($root -match '[^\x00-\x7F]') {
    $workDir = $AsciiBuildDir
    Write-Host "工程路径含中文，自动暂存到纯英文目录运行测试：$workDir" -ForegroundColor Yellow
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

$gradArgs = @(":app:testDebugUnitTest", "--console=plain")
if ($CurrentXls -or $OldXls -or $PlanXls) {
    Write-Host "开始只读解析你指定的真实 .xls 原件（不会把文件复制进项目目录）..." -ForegroundColor Cyan
    if ($CurrentXls) { $gradArgs += "-PcourseappCurrentSchedule=$CurrentXls" }
    if ($OldXls) { $gradArgs += "-PcourseappOldSchedule=$OldXls" }
    if ($PlanXls) { $gradArgs += "-PcourseappPlan=$PlanXls" }
} else {
    $gradArgs += "--tests"
    $gradArgs += "com.augi.schedule.*"
}

Set-Location $workDir
& $gradleExe @gradArgs
if ($LASTEXITCODE -ne 0) { throw "单元测试执行失败" }

$resultDir = Join-Path $workDir "app\build\test-results\testDebugUnitTest"
$xmlFiles = Get-ChildItem -LiteralPath $resultDir -Filter "TEST-*.xml" -ErrorAction SilentlyContinue
$total = 0; $failed = 0; $skipped = 0
foreach ($xf in $xmlFiles) {
    [xml]$doc = Get-Content -LiteralPath $xf.FullName -Encoding UTF8
    $total += [int]$doc.testsuite.tests
    $failed += [int]$doc.testsuite.failures + [int]$doc.testsuite.errors
    $skipped += [int]$doc.testsuite.skipped
}
Write-Host ("测试汇总：共 {0} 项，通过 {1} 项，失败 {2} 项，跳过 {3} 项" -f $total, ($total - $failed - $skipped), $failed, $skipped) -ForegroundColor Green
if ($failed -gt 0) { throw "存在测试失败，请查看上方详情" }
