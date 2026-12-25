<#
.SYNOPSIS
  Macrobenchmark 측정 또는 Baseline Profile 생성(코어 C). 대상은 com.ouor.potoq.bench(디버그 아님). 네트워크를 쓰지 않는다.

.DESCRIPTION
  -Profile 이면 BaselineProfileGenerator 만 돌리고 결과를 app/src/main/baseline-prof.txt 로 복사한다.
  아니면 PotoqBenchmarks 를 돌리고 결과 JSON 경로를 알려 준다.
  끝나면 항상: 시험 폴더(Pictures/PotoqBench) 삭제, 측정 앱 두 개 제거, stayon 끄기. 화면은 찍지 않는다.

.EXAMPLE
  ./scripts/dev/bench.ps1                                  # 측정, 프로필 없이(potoq.compilation=none)
  ./scripts/dev/bench.ps1 -Compilation partial             # 앱에 든 프로필 적용 상태로 측정
  ./scripts/dev/bench.ps1 -Profile                         # 프로필 생성 → app/src/main/baseline-prof.txt
  ./scripts/dev/bench.ps1 -Compilation partial -Test gridFling   # 측정 하나만
#>
param(
    [string] $Serial = 's23u:42661',
    [switch] $Profile,
    [ValidateSet('none', 'partial')] [string] $Compilation = 'none',
    [int] $Photos = 0,
    # 측정 하나만(예: gridFling). 비우면 전부.
    [string] $Test = '',
    # 여러 번 이어 돌릴 때: 끝나도 stayon 을 끄지 않는다(사이에 화면이 꺼져 잠기지 않게). 마지막에 직접 끈다.
    [switch] $KeepAwake
)
$ErrorActionPreference = 'Stop'
$repo = Resolve-Path (Join-Path $PSScriptRoot '../..')
$class = if ($Profile) { 'app.potoq.benchmark.BaselineProfileGenerator' } else { 'app.potoq.benchmark.PotoqBenchmarks' }
if ($Test -and -not $Profile) { $class = "$class#$Test" }
$gradleArgs = @(':benchmark:connectedBenchmarkAndroidTest', '--no-parallel',
    "-Pandroid.testInstrumentationRunnerArguments.class=$class",
    "-Pandroid.testInstrumentationRunnerArguments.potoq.compilation=$Compilation",
    # 테스트 안 MediaStore 삭제는 4만 장에 25분 걸리고 파일이 남기도 했다. 끝의 폴더 삭제(rm -rf, MediaStore 도 따라 지워짐)로 대신한다.
    '-Pandroid.testInstrumentationRunnerArguments.potoq.keepPhotos=true')
if ($Photos -gt 0) { $gradleArgs += "-Pandroid.testInstrumentationRunnerArguments.potoq.photos=$Photos" }

# 발열 상태에서 잰 숫자는 쓸 수 없다(2026-12-25: Thermal Status 3 에서 플링 79%). 1 이하가 될 때까지 기다린다(최대 40분).
function Get-ThermalStatus {
    $line = & adb -s $Serial shell 'dumpsys thermalservice | grep "Thermal Status"'
    [int](($line -replace '[^0-9]', '') | Select-Object -First 1)
}
# svc power stayon true 는 충전기에 꽂혀 있을 때만 화면을 켜 둔다. 배터리면 화면이 꺼져 잠긴다(2026-12-26). 꽂혀 있어야 시작한다.
if (-not ((& adb -s $Serial shell 'dumpsys battery') -match '(AC|USB|Wireless) powered: true')) {
    throw '충전기에 연결돼 있지 않습니다. stayon 이 듣지 않아 측정 중 잠깁니다. 연결 후 다시 실행하세요.'
}
# 기다리는 동안 화면이 꺼지면 잠금(보안 잠금)이 걸려 측정이 시작되지 않는다(2026-12-25). 깨워 둔 채 기다린다.
& adb -s $Serial shell svc power stayon true
$deadline = (Get-Date).AddMinutes(40)
while (($t = Get-ThermalStatus) -gt 1) {
    if ((Get-Date) -gt $deadline) { throw "기기가 식지 않습니다(Thermal Status $t)" }
    Write-Host "thermal status $t, waiting..."
    Start-Sleep -Seconds 60
}
Write-Host "thermal status $t"
& adb -s $Serial shell svc power stayon true
& adb -s $Serial shell 'input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard'
if ((& adb -s $Serial shell 'dumpsys window | grep isKeyguardShowing') -match 'true') {
    & adb -s $Serial shell svc power stayon false
    throw '기기가 잠겨 있습니다. 직접 잠금을 풀고 다시 실행하세요(스크립트는 잠금을 풀지 않습니다).'
}
$env:ANDROID_SERIAL = $Serial
try {
    Push-Location $repo
    & ./gradlew @gradleArgs
    $ok = $LASTEXITCODE -eq 0
} finally {
    Pop-Location
    # MediaStore 행을 지워도 파일이 남는 일이 있었다(2026-12-25). 폴더째 지우고 확인한다.
    & adb -s $Serial shell rm -rf /sdcard/Pictures/PotoqBench
    & adb -s $Serial uninstall com.ouor.potoq.bench 2>$null | Out-Null
    & adb -s $Serial uninstall app.potoq.benchmark 2>$null | Out-Null
    if (-not $KeepAwake) { & adb -s $Serial shell svc power stayon false }
    $left = (& adb -s $Serial shell 'ls /sdcard/Pictures/PotoqBench 2>/dev/null | wc -l').Trim()
    Write-Host "cleanup: Pictures/PotoqBench files left = $left"
}
if (-not $ok) { throw 'benchmark 실패' }

$out = Get-ChildItem (Join-Path $repo 'benchmark/build/outputs/connected_android_test_additional_output') -Recurse -File
# AGP 는 실행마다 출력 폴더를 비운다. 추적·JSON 을 실행별 폴더(build/bench-runs, git 무시)에 남겨 다음 실행에 지워지지 않게 한다.
$mode = if ($Profile) { 'profile' } else { $Compilation }
$keep = Join-Path $repo ("build/bench-runs/{0}-{1}" -f (Get-Date -Format 'yyyyMMdd-HHmmss'), $mode)
New-Item -ItemType Directory -Force $keep | Out-Null
$out | Where-Object { $_.Name -like '*.perfetto-trace' -or $_.Name -like '*benchmarkData.json' } | Copy-Item -Destination $keep
Write-Host "kept: $keep"
if ($Profile) {
    # includeInStartupProfile=true 면 benchmark 1.5 는 startup-prof 만 남긴다(같은 형식, 시작 경로 포함). baseline-prof 가 있으면 그것을.
    $prof = $out | Where-Object { $_.Name -like '*startupGridViewer-baseline-prof*.txt' -or $_.Name -like '*startupGridViewer-startup-prof*.txt' } |
        Sort-Object @{ Expression = { $_.Name -like '*baseline-prof*' } ; Descending = $true }, LastWriteTime -Descending | Select-Object -First 1
    if (-not $prof) { throw 'baseline-prof 결과 파일이 없습니다' }
    Copy-Item $prof.FullName (Join-Path $repo 'app/src/main/baseline-prof.txt') -Force
    Write-Host "app/src/main/baseline-prof.txt <- $($prof.Name) ($((Get-Content $prof.FullName).Count) rules)"
} else {
    $out | Where-Object { $_.Name -like '*benchmarkData.json' } | ForEach-Object { Write-Host $_.FullName }
}
