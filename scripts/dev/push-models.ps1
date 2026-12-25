<#
.SYNOPSIS
  개발 중 모델 묶음을 adb 로 기기에 넣는다(디버그 빌드 전용, ADR-0010). 네트워크를 쓰지 않는다.

.DESCRIPTION
  models/<Bundle>/ 아래 파일을 폴더 구조 그대로 앱의 외부 파일 폴더 model-inbox/ 로 보낸 뒤
  진단 명령 `model sideload`(DiagReceiver, ADR-0012)로 디버그 사이드로더를 깨운다.
  사이드로더가 ModelManifest 의 크기·SHA-256 으로 검증해 noBackupFilesDir/models/<Bundle>/ 로 옮긴다.
  결과는 logcat 태그 Potoq/Sideload 로 확인한다.

.EXAMPLE
  ./scripts/dev/push-models.ps1                      # 기본: s23u:42661, models/potoq-models-v1
  ./scripts/dev/push-models.ps1 -Serial emulator-5554 -Bundle potoq-models-v1 -WhatIf
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [string] $Serial = 's23u:42661',
    [string] $Bundle = 'potoq-models-v1',
    [string] $Package = 'com.ouor.potoq.debug'
)
$ErrorActionPreference = 'Stop'
$repo = Resolve-Path (Join-Path $PSScriptRoot '../..')
$source = Join-Path $repo "models/$Bundle"
if (-not (Test-Path $source)) { throw "모델 묶음 폴더가 없습니다: $source (코어 A 의 tools/model-bundle 결과를 models/ 에 둡니다)" }

$devices = & adb devices | Select-String -SimpleMatch "$Serial`tdevice"
if (-not $devices) { throw "adb 기기 $Serial 가 연결돼 있지 않습니다 (adb connect $Serial)" }

$installed = & adb -s $Serial shell pm list packages $Package
if (-not ($installed -match "package:$Package`$")) { throw "$Package 가 설치돼 있지 않습니다. ./gradlew :app:installDebug 먼저." }

$inbox = "/sdcard/Android/data/$Package/files/model-inbox"
$files = Get-ChildItem $source -Recurse -File
if ($files.Count -eq 0) { throw "보낼 파일이 없습니다: $source" }

foreach ($f in $files) {
    $rel = [IO.Path]::GetRelativePath($source, $f.FullName).Replace('\', '/')
    $dest = "$inbox/$rel"
    if ($PSCmdlet.ShouldProcess("$Serial $dest", "push $([math]::Round($f.Length / 1MB, 1)) MB")) {
        & adb -s $Serial shell mkdir -p ($dest.Substring(0, $dest.LastIndexOf('/')))
        & adb -s $Serial push $f.FullName $dest
        if ($LASTEXITCODE -ne 0) { throw "push 실패: $rel" }
    }
}

if ($PSCmdlet.ShouldProcess($Serial, 'diag: model sideload')) {
    & adb -s $Serial shell am broadcast -a app.potoq.debug.DIAG -p $Package --es cmd "'model sideload'"
    Write-Host "결과: adb -s $Serial logcat -s Potoq/Sideload"
}
