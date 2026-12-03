# 빌드와 차종 추가

[English ↓](#english) · [대시보드 소개](../README.md)

현재 차량 입력은 한국형 더 뉴 그랜저 IGPE 3.0 LPI에 맞춰져 있습니다. 두 언어판은 같은 차량 입력 코드를 씁니다.

## 앱 빌드

Python 3.9 이상, JDK 17, Android SDK Platform 19와 Build-Tools 35.0.0을 준비합니다. `ANDROID_HOME`은 SDK 폴더, `JAVA_HOME`은 JDK 폴더로 설정하세요. 저장소 루트에서 아래 명령을 실행합니다.

```sh
python3 build.py --language ko
python3 build.py --language en
```

결과물은 `build/N-Performance-Dash-ko-unsigned.apk`와 `build/N-Performance-Dash-en-unsigned.apk`입니다. SDK 위치는 `--sdk`, Build-Tools 폴더는 `--build-tools`로 지정할 수 있습니다. 설치 전 Android SDK의 zipalign과 apksigner로 정렬하고 서명하세요. Android 4.4 설치에는 v1 서명이 필요합니다.

한국어 원본은 `app/`에 있습니다. 영문판 빌드는 임시 복사본에 `english/strings.json`의 번역과 영문 테마 배경 및 미리보기를 적용합니다. 화면에 새 문구를 추가할 때는 영어 번역도 넣어 주세요.

## 차량 신호를 연결할 때

아래 파일은 `app/src/com/grandeur5w/` 아래에 있습니다.

- `performance/Profile.java`, `systemcompat/FrameworkApprovals.java`, `performance/CanProfile.java`에서 제품, 펌웨어, 차량 입력 조건을 확인합니다. 포크할 때 대상 차량의 실제 정보와 맞는 설정을 추가하세요.
- `performance/LiveClient.java`와 `performance/CanFrameRouter.java`에서 입력을 읽고, `performance/LiveModel.java`에서 값과 유효 시간을 관리합니다. 새 차종에서는 실제 단수와 기어 레버 위치를 따로 대조하고, 수신이 끊겼을 때 지난 값이 사라지는지도 확인하세요.
- `performance/UiPayload.java`가 대시보드에 값을 전달합니다. 화면은 `app/assets/dashboard.html`, 표시 로직은 `app/assets/live.js`에 있습니다.
- `performance/ActiveSoundLink.java`가 N ASS 전원 상태를 조회하고 켜기·끄기 요청을 보냅니다. 직접 빌드한 앱끼리 연동하려면 양쪽 패키지와 통신 규약을 맞추고 두 앱 모두 본인의 같은 인증서로 서명하세요. N ASS의 차량 입력도 별도로 맞춰야 합니다. [N ASS 소스](https://github.com/L3V3L-Z3R0/N-Active-Sound-Studio)

JDK와 Node.js 18 이상을 실행 경로에 두고 `python3 tests/check_dashboard.py`를 실행하면 기어 표시와 신호 만료, 초기 모드, 화면 갱신, 표시 영역과 사운드 버튼 처리를 PC에서 검사합니다. 실차에서는 정차 상태에서 테마 저장과 신호 표시, 사운드 전원과 바로 열기를 확인하세요.

## English

Both editions read vehicle data using the same profile for the Korean Grandeur IGPE 3.0 LPI.

Use Python 3.9 or later, JDK 17, Android SDK Platform 19 and Build-Tools 35.0.0. Set `ANDROID_HOME` to the SDK directory and `JAVA_HOME` to the JDK directory. From the repository root, run either command.

```sh
python3 build.py --language en
python3 build.py --language ko
```

The unsigned APKs appear under `build/`. Use `--sdk` and `--build-tools` to override the SDK and tool paths. Align and sign the APK with zipalign and apksigner. Keep v1 signing enabled for Android 4.4.

The Korean sources live in `app/`. The English build applies `english/strings.json` and the translated theme images to a temporary copy. Add translations when introducing new labels.

### Porting the dashboard

Start in `app/src/com/grandeur5w/`.

- Check the target product, firmware and vehicle features in `performance/Profile.java`, `systemcompat/FrameworkApprovals.java` and `performance/CanProfile.java`. Add the verified values for your vehicle.
- Follow the input path through `performance/LiveClient.java` and `performance/CanFrameRouter.java` to `performance/LiveModel.java`. Check the engaged gear separately from the selector position and verify that stale readings expire.
- `performance/UiPayload.java` sends readings to the dashboard in `app/assets/dashboard.html` and `app/assets/live.js`.
- `performance/ActiveSoundLink.java` queries playback state and sends power requests to N ASS. For a custom pair, keep the package names and message contract compatible, adapt the vehicle inputs in both apps and sign both with your own certificate. [N ASS source](https://github.com/L3V3L-Z3R0/N-Active-Sound-Studio)

With the JDK and Node.js 18 or later on your path, run `python3 tests/check_dashboard.py` to check gear freshness, initial mode, display updates, viewport sizing and sound controls. With the car parked, check live readings, theme persistence, power switching and opening N ASS.
