<#
.SYNOPSIS
  디버그 빌드 진단 명령(ADR-0012)을 adb 로 보내고 결과를 보여 준다. 네트워크를 쓰지 않는다.

.DESCRIPTION
  명령 줄을 DiagReceiver(action app.potoq.debug.DIAG, DUMP 권한)로 보낸다. 결과 한 줄(ok … / err …)은 바로 출력하고,
  긴 출력은 logcat Potoq/Diag 에서 이번 명령 이후 줄만 모아 보여 준다.

.EXAMPLE
  ./scripts/dev/potoq.ps1 help
  ./scripts/dev/potoq.ps1 state
  ./scripts/dev/potoq.ps1 usage dump 50
  ./scripts/dev/potoq.ps1 search '"고양이 사진"' --k 20
  ./scripts/dev/potoq.ps1 log level i
  ./scripts/dev/potoq.ps1 -Tail Analysis            # logcat Potoq/Analysis 를 계속 본다
#>
# 이름 있는 인자만 이름으로 받고, 나머지 낱말은 모두 명령 줄로(첫 낱말이 -Serial 로 묶이지 않게).
[CmdletBinding(PositionalBinding = $false)]
param(
    [string] $Serial = 's23u:42661',
    [string] $Package = 'com.ouor.potoq.debug',
    [string] $Tail,
    [int] $WaitMs = 600,
    [Parameter(ValueFromRemainingArguments)] [string[]] $Command
)
$ErrorActionPreference = 'Stop'

if ($Tail) {
    & adb -s $Serial logcat -v time -s "Potoq/$Tail"
    return
}

$line = if ($Command) { $Command -join ' ' } else { 'help' }
# 기기 sh 에 넘길 때 작은따옴표로 감싼다(안의 ' 는 '\'' 로).
$quoted = "'" + $line.Replace("'", "'\''") + "'"
# 명령 직전 기기 시각(밀리초까지). 그 뒤 logcat 줄만 보여 준다.
$since = (& adb -s $Serial shell "date '+%m-%d %H:%M:%S.%N'").Trim()
$since = $since.Substring(0, [Math]::Min($since.Length, 18))

$out = & adb -s $Serial shell am broadcast -a app.potoq.debug.DIAG -p $Package --es cmd $quoted
if ($LASTEXITCODE -ne 0) { throw "adb 실패 ($Serial)" }
$data = ($out | Select-String -Pattern 'data="(.*)"' | ForEach-Object { $_.Matches[0].Groups[1].Value }) -join ''
if (-not $data) {
    Write-Host ($out -join "`n")
    Write-Warning "결과가 없습니다: $Package 디버그 빌드가 설치돼 있나요?"
} else {
    Write-Host $data
}

Start-Sleep -Milliseconds $WaitMs
& adb -s $Serial logcat -d -v time -T $since -s 'Potoq/Diag' | Select-Object -Skip 1
if ($data -like 'err*') { exit 1 }
