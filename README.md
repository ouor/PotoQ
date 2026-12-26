# PotoQ

말로 찾는 안드로이드 갤러리입니다. "작년 바다에서 찍은 강아지", "영수증"처럼 치면 사진을 찾아 줍니다.
분석은 모두 폰 안에서 하고, 사진은 밖으로 나가지 않습니다.

<table>
<tr>
<td align="center"><img src="docs/images/photos.webp" width="200"><br>사진</td>
<td align="center"><img src="docs/images/search.webp" width="200"><br>찾기: 사진 속 글자까지</td>
<td align="center"><img src="docs/images/similar.webp" width="200"><br>비슷한 사진</td>
</tr>
<tr>
<td align="center"><img src="docs/images/cleanup.webp" width="200"><br>정리: 비울 수 있는 공간</td>
<td align="center"><img src="docs/images/review.webp" width="200"><br>비슷한 컷 골라 지우기</td>
<td align="center"><img src="docs/images/privacy.webp" width="200"><br>보낸 데이터 확인</td>
</tr>
</table>

<sub>화면 속 사진은 테스트용 합성 이미지입니다.</sub>

## 설치

1. [Releases](https://github.com/ouor/PotoQ/releases/latest)에서 `PotoQ-0.9.2.apk`를 받아 설치합니다.
2. 처음 실행하면 찾기 기능 파일(약 370MB)을 한 번 받습니다. 받는 동안에도 갤러리와 정리는 쓸 수 있습니다.

Android 14 이상, 64비트 ARM 폰에서 동작합니다. Snapdragon 폰은 NPU로 분석하고, 그 밖의 폰은 CPU로 분석해 더 느립니다.
갤럭시 S23 Ultra와 S25에서 확인했습니다.

## 할 수 있는 것

| | |
|---|---|
| 말로 찾기 | 장면이나 사물을 문장으로 찾습니다. 기간·종류로 좁힐 수 있습니다. |
| 글자 찾기 | 영수증, 캡처, 문서 사진 속 한글·영문 글자로 찾습니다. |
| 비슷한 사진 | 한 장을 열면 닮은 사진이 이어서 나옵니다. |
| 정리 | 큰 동영상, 비슷한 컷, 오래된 캡처, 흐린 사진, 중복을 모아 보여 줍니다. 지운 사진은 30일 동안 휴지통에 남습니다. |
| 분석할 폴더 | 설정 › 사진 분석에서 분석할 폴더만 고를 수 있습니다. 뺀 폴더는 사진 탭·찾기·정리에서 숨고, 앨범 탭의 그 폴더 안에서는 보입니다. 다시 켜면 바로 돌아옵니다. |

얼굴이나 인물로 찾는 기능은 아직 없습니다.

## 사진은 밖으로 나가지 않습니다

인터넷은 찾기 기능 파일을 GitHub에서 받을 때만 씁니다. 업로드, 로그인, 광고, 사용 통계 수집이 없습니다.
앱이 보낸 요청은 **설정 › 개인정보 › 네트워크 사용 기록**에서 한 줄씩 볼 수 있습니다.

## 받은 APK가 맞는지 확인

릴리스 APK의 서명 인증서 SHA-256은 아래와 같습니다.

```
b1a41b5e2a943ef45d6a1f077cae18059b80b32d0bdc87e88005d2e0b1e75e11
```

```sh
apksigner verify --print-certs PotoQ-0.9.2.apk
```

## 직접 빌드

JDK 21과 Android SDK가 필요합니다.

```sh
./gradlew assembleDebug
```

디버그 빌드는 `com.ouor.potoq.debug`로 따로 설치됩니다. 찾기 기능 파일은 `scripts/dev/push-models.ps1`로 adb를 통해 넣을 수 있고, 파일 묶음은 `tools/model-bundle`로 다시 만들 수 있습니다.

## 라이선스

앱 코드는 [MIT](LICENSE)입니다. 모델은 아래 라이선스를 따릅니다.

| 용도 | 모델 | 라이선스 |
|---|---|---|
| 말로 찾기, 비슷한 사진 | [SigLIP 2](https://huggingface.co/google/siglip2-base-patch16-224) (Google), [Qualcomm AI Hub](https://aihub.qualcomm.com/) w8a16 양자화 | Apache-2.0 |
| 글자 찾기 | [PP-OCRv5](https://github.com/PaddlePaddle/PaddleOCR) 검출 + 한국어 인식 (PaddlePaddle) | Apache-2.0 |

바꾼 부분은 [NOTICE](tools/model-bundle/licenses/NOTICE.txt)에 적었습니다.
