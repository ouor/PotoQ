<#
.SYNOPSIS
  Macrobenchmark 측정 또는 Baseline Profile 생성(코어 C). 대상은 app.potoq.bench(디버그 아님). 네트워크를 쓰지 않는다.

.DESCRIPTION
  -Profile 이면 BaselineProfileGenerator 만 돌리고 결과를 app/src/main/baseline-prof.txt 로 복사한다.
  아니면 PotoqBenchmarks 를 돌리고 결과 JSON 경로를 알려 준다.
  끝나면 항상: 시험 폴더(Pictures/PotoqBench) 삭제, 측정 앱 두 개 제거, stayon 끄기. 화면은 찍지 않는다.

.EXAMPLE
  ./scripts/dev/bench.ps1                                  # 측정, 프로필 없이(potoq.compilation=none)
  ./scripts/dev/bench.ps1 -Compilation partial             # 앱에 든 프로필 적용 상태로 측정
  ./scripts/dev/bench.ps1 -Profile                         # 프로필 생성 → app/src/main/baseline-prof.txt
#>
param(
    [string] $Serial = 's23u:42661',
    [switch] $Profile,
    [ValidateSet('none', 'partial')] [string] $Compilation = 'none',
    [int] $Photos = 0
)
$ErrorActionPreference = 'Stop'
$repo = Resolve-Path (Join-Path $PSScriptRoot '../..')
$class = if ($Profile) { 'app.potoq.benchmark.BaselineProfileGenerator' } else { 'app.potoq.benchmark.PotoqBenchmarks' }
$gradleArgs = @(':benchmark:connectedBenchmarkAndroidTest', '--no-parallel',
    "-Pandroid.testInstrumentationRunnerArguments.class=$class",
    "-Pandroid.testInstrumentationRunnerArguments.potoq.compilation=$Compilation")
if ($Photos -gt 0) { $gradleArgs += "-Pandroid.testInstrumentationRunnerArguments.potoq.photos=$Photos" }

& adb -s $Serial shell svc power stayon true
$env:ANDROID_SERIAL = $Serial
try {
    Push-Location $repo
    & ./gradlew @gradleArgs
    $ok = $LASTEXITCODE -eq 0
} finally {
    Pop-Location
    # MediaStore 행을 지워도 파일이 남는 일이 있었다(2026-12-25). 폴더째 지우고 확인한다.
    & adb -s $Serial shell rm -rf /sdcard/Pictures/PotoqBench
    & adb -s $Serial uninstall app.potoq.bench 2>$null | Out-Null
    & adb -s $Serial uninstall app.potoq.benchmark 2>$null | Out-Null
    & adb -s $Serial shell svc power stayon false
    $left = (& adb -s $Serial shell 'ls /sdcard/Pictures/PotoqBench 2>/dev/null | wc -l').Trim()
    Write-Host "cleanup: Pictures/PotoqBench files left = $left"
}
if (-not $ok) { throw 'benchmark 실패' }

$out = Get-ChildItem (Join-Path $repo 'benchmark/build/outputs/connected_android_test_additional_output') -Recurse -File
if ($Profile) {
    $prof = $out | Where-Object { $_.Name -like '*startupGridViewer-baseline-prof*.txt' } | Sort-Object LastWriteTime | Select-Object -Last 1
    if (-not $prof) { throw 'baseline-prof 결과 파일이 없습니다' }
    Copy-Item $prof.FullName (Join-Path $repo 'app/src/main/baseline-prof.txt') -Force
    Write-Host "app/src/main/baseline-prof.txt <- $($prof.Name) ($((Get-Content $prof.FullName).Count) rules)"
} else {
    $out | Where-Object { $_.Name -like '*benchmarkData.json' } | ForEach-Object { Write-Host $_.FullName }
}
