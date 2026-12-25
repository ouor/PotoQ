<#
.SYNOPSIS
  Hit@10 측정 자료를 :core:data 기기 테스트 APK 의 외부 파일 폴더에만 넣는다(CocoHit10Test).

.DESCRIPTION
  models/qa/coco-val2017/val2017/*.jpg → files/coco/val2017/ (tar 한 번으로)
  tools/qa/coco-val2017-queries.json    → files/coco/queries.json
  models/potoq-models-v1/               → files/potoq-models-v1/
  MediaStore·Pictures·DCIM 에는 아무것도 넣지 않는다. 테스트 APK 를 지우면(adb uninstall) 폴더째 사라진다.
  먼저 ./gradlew :core:data:installDebugAndroidTest.

.EXAMPLE
  ./tools/qa/push-coco.ps1
  adb -s s23u:42661 shell am instrument -w -e class app.potoq.core.data.qa.CocoHit10Test app.potoq.core.data.test/androidx.test.runner.AndroidJUnitRunner
  adb -s s23u:42661 pull /sdcard/Android/data/app.potoq.core.data.test/files/coco/result-npu.json models/qa/
  adb -s s23u:42661 uninstall app.potoq.core.data.test
#>
[CmdletBinding()]
param(
    [string] $Serial = 's23u:42661',
    [string] $Package = 'app.potoq.core.data.test',
    [switch] $SkipModels
)
$ErrorActionPreference = 'Stop'
$repo = Resolve-Path (Join-Path $PSScriptRoot '../..')
$images = Join-Path $repo 'models/qa/coco-val2017/val2017'
$queries = Join-Path $repo 'tools/qa/coco-val2017-queries.json'
$models = Join-Path $repo 'models/potoq-models-v1'
if (-not (Test-Path $images)) { throw "COCO 사진 없음: $images" }

$installed = & adb -s $Serial shell pm list packages $Package
if (-not ($installed -match "package:$Package`$")) { throw "$Package 가 없습니다. ./gradlew :core:data:installDebugAndroidTest 먼저." }

$files = "/sdcard/Android/data/$Package/files"
& adb -s $Serial shell mkdir -p "$files/coco"
$tar = Join-Path ([IO.Path]::GetTempPath()) 'potoq-coco-val2017.tar'
& tar -cf $tar -C (Split-Path $images) (Split-Path $images -Leaf)
& adb -s $Serial push $tar "$files/coco/val2017.tar"
& adb -s $Serial shell "cd $files/coco && tar -xf val2017.tar && rm val2017.tar"
Remove-Item $tar
& adb -s $Serial push $queries "$files/coco/queries.json"
if (-not $SkipModels) {
    & adb -s $Serial push $models "$files/"
    $manifest = Join-Path $repo 'models/potoq-models-v1.manifest.json'
    if (Test-Path $manifest) { & adb -s $Serial push $manifest "$files/" }
}
& adb -s $Serial shell "ls $files/coco/val2017 | wc -l"
