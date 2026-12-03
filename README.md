# N Performance Dash

[English](#english) · [한국어판 다운로드](https://github.com/L3V3L-Z3R0/N-Performance-Dash/releases/tag/v1.0.36) · [Download in English](https://github.com/L3V3L-Z3R0/N-Performance-Dash/releases/tag/v1.0.36-en)

**현재는 N ASS와 마찬가지로 그랜저 전용입니다.** 제가 타던 2020년형 더 뉴 그랜저 IGPE 3.0 LPI의 한국형 Gen5W에 맞춰 만들었습니다. 그랜저의 해외 판매명은 아제라(Azera)입니다.

순정 내비 화면을 보조 계기판으로 쓸 수 있게 만든 앱입니다. 기어를 D에 두고 달려도 지금 몇 단이 물려 있는지 볼 수 있고, 냉각수와 엔진오일, 변속기 오일 온도를 한눈에 비교할 수 있습니다. 차를 SPORT 모드로 바꾸면 이 화면이 자동으로 열립니다.

N 액티브 사운드 스튜디오(N ASS)를 쓰고 있다면 아래 화면에서 **사운드를 바로 켜고 끌 수 있습니다.** 스위치 옆 톱니바퀴를 누르면 N ASS가 열립니다.

![N 카본 테마에서 N ASS를 켠 모습](docs/themes/carbon-ko.png)

위 화면은 **N 카본**입니다. 카본 무늬에 빨간색 분할 게이지를 썼습니다. 테마별 차이를 보기 쉽도록 모든 화면에 같은 예시 값(SPORT 3단, 84 km/h, 3,420 rpm)을 넣었습니다.

[설치 방법](#설치) · [N ASS 연결](#n-ass-연결) · [다른 테마 보기](#테마-바꾸기) · [다른 차종으로 옮기기](#다른-차종에서-쓰려면)

## 설치

같은 그랜저라도 헤드유닛이나 펌웨어가 다르면 차량 데이터를 읽지 못할 수 있습니다. 설치 전에 아래 사양을 확인해 주세요. 영문판도 같은 한국형 차량용입니다.

| 항목 | 1.0.36 개발 기준 |
| --- | --- |
| 차량 | 2020 더 뉴 그랜저 IGPE 3.0 LPI, 6단 자동 |
| 순정 내비게이션 | 한국형 Gen5W, 품번 `96560G8JA0` |
| 소프트웨어 | `IGPE21.KOR.S5W_M.V039.001.260902` |

릴리스의 **Assets**에서 이름이 `-Nemesis.zip`으로 끝나는 파일을 받으세요. 대시보드는 이 파일 하나로 쓸 수 있습니다. N ASS도 함께 쓸 분은 아래 연결 순서대로 N ASS를 먼저 설치해 주세요.

- **NEMESIS Manager로 설치할 때**는 ZIP을 그대로 USB 최상위에 복사합니다. 주차 후 차량에서 NEMESIS Manager를 열고 해당 ZIP을 선택합니다.
- **ADB로 설치할 때**는 ZIP을 풀고 압축을 푼 폴더에서 아래 명령을 실행합니다.

```sh
adb install -r app/N-Performance-Dash.apk
```

앱 목록에서 **N 퍼포먼스 대시**를 열면 됩니다. 공개판끼리는 다른 언어판을 덮어 설치해도 설정이 이어집니다. 예전 개인 개발판은 서명이 달라 덮어 설치할 수 없습니다.

## N ASS 연결

1. [N ASS 0.11.0 한국어판](https://github.com/L3V3L-Z3R0/N-Active-Sound-Studio/releases/tag/v0.11.0)이나 [영문판](https://github.com/L3V3L-Z3R0/N-Active-Sound-Studio/releases/tag/v0.11.0-en)을 설치합니다. N ASS에서 음원팩을 준비하고 원하는 차와 음량을 골라 두세요.
2. N 퍼포먼스 대시를 설치하고 엽니다. 하단 **N 액티브 사운드** 스위치에 현재 상태가 표시됩니다. 누르면 사운드가 켜지고 다시 누르면 꺼집니다.
3. 소리를 바꾸고 싶을 때는 **스위치 옆 톱니바퀴**를 누르세요. N ASS로 바로 넘어가서 프리셋을 불러오거나 엔진음, 배기음, 터보, 변속음 등을 조절할 수 있습니다.

화면에 톱니바퀴가 두 개 있습니다. 아래쪽은 N ASS를 열고, **오른쪽 위 톱니바퀴**는 대시보드 설정을 엽니다. 왼쪽 위 N 로고로 화면을 나가도 사운드는 계속 켜져 있습니다.

스위치에 `—`가 계속 뜨면 N ASS가 설치되어 있는지, 두 앱을 같은 배포 서명으로 설치했는지 확인해 주세요. 여기 올린 두 언어판은 N ASS 0.11.0 공개판과 같은 인증서로 서명했습니다. 한국어 대시보드에 영문 N ASS를 연결해도 됩니다.

## 화면에 표시되는 값

- **기어**는 실제 단수가 들어오면 ECO와 COMFORT에서 D1–D6, SPORT에서 S1–S6로 표시합니다. 수동 모드에서는 숫자만 표시합니다. D만 보인다면 아직 유효한 단수 값이 들어오지 않은 상태입니다.
- **RPM** 아래 표시등은 회전수가 올라가면서 하나씩 켜집니다. 4,500 rpm부터 색이 바뀌고 6,000 rpm에서 빨간색으로, 6,200 rpm부터는 SHIFT가 깜빡입니다.
- **온도와 전압**은 외기온, 변속기 오일, 냉각수, 엔진오일, 배터리 전압을 볼 수 있습니다. 두 오일 온도는 단위와 정확도를 더 확인해야 해서 참고용으로 봐주세요.
- **THROTTLE**은 가속 페달을 밟은 정도입니다. **BRAKE**는 압력(bar)이고, 막대가 가득 차는 기준은 설정에서 바꿀 수 있습니다. 기본값은 164 bar입니다. 압력이 1 bar 이상이면 화면 속 차의 브레이크등이 켜집니다.
- **G 미터**에는 앞뒤와 좌우 가속도가 표시됩니다. 오른쪽에는 핸들을 돌리는 방향에 따라 휘는 가이드와 네 바퀴의 공기압(psi)이 나옵니다. 조향 가이드, G 값, 제동 압력은 참고용입니다.

**SPORT 자동 표시**는 처음에 켜져 있습니다. 차를 SPORT로 바꾸면 대시보드가 자동으로 열립니다. 내비 화면을 계속 보고 싶다면 오른쪽 위 설정에서 꺼두세요.

## 테마 바꾸기

**설정 → 테마**에서 고르면 다음에 앱을 열 때도 그대로 적용됩니다. 맨 위의 N 카본 외에 네 가지가 더 있습니다.

### N 오리지널

짙은 청회색 바탕에 아이스 블루를 썼고, RPM은 반원 모양으로 이어집니다.

![N 오리지널](docs/themes/original-ko.png)

### 아크틱 화이트

다섯 가지 중 유일한 밝은 테마입니다. 흰색 패널에 짙은 숫자와 파란색 게이지를 배치했습니다.

![아크틱 화이트](docs/themes/arctic-ko.png)

### 블랙 퓨어

밤에 밝은 화면이 부담스러울 때 쓰기 좋습니다. 배경을 검게 두고 숫자와 게이지를 흰색으로 맞췄습니다.

![블랙 퓨어](docs/themes/pure-black-ko.png)

### N 블랙 아이스

블랙 퓨어와 같은 검은 배경에 퍼포먼스 블루를 넣었습니다. RPM은 N 카본처럼 칸이 하나씩 차오릅니다.

![N 블랙 아이스](docs/themes/black-ice-ko.png)

## 다른 차종에서 쓰려면

개발에 쓰던 그랜저를 폐차하게 되어 이제 제 차에서 테스트를 이어가기는 어렵습니다. 다른 차종에서 써보고 싶은 분은 이 저장소를 포크해서 이어가 주세요. 차량 신호를 읽는 부분과 빌드 방법은 [개발 가이드](docs/build.md)에 정리했습니다.

이 앱은 개인 프로젝트입니다. 제 차에서 쓰던 1.0.35를 바탕으로 한국어판과 영문판을 만들었습니다. 1.0.36은 PC에서 두 앱의 언어를 바꿔 가며 N ASS를 켜고 끄는 기능과 바로가기를 확인했습니다. 이번 공개판의 실차 설치와 스피커 출력은 아직 확인하지 못했습니다.

---

## English

[한국어](#n-performance-dash) · [Download in English](https://github.com/L3V3L-Z3R0/N-Performance-Dash/releases/tag/v1.0.36-en) · [Korean release](https://github.com/L3V3L-Z3R0/N-Performance-Dash/releases/tag/v1.0.36)

**Like N Active Sound Studio, N Performance Dash currently supports the Grandeur only.** I built it for my 2020 Hyundai Grandeur IGPE 3.0 LPI with a Korean Gen5W head unit. The Grandeur is also sold as the Azera in some markets.

I built this app to use the factory navigation screen as a second instrument cluster. You can leave the shifter in D and still see which gear is engaged. Coolant, engine oil and transmission fluid temperatures sit side by side. Switch to SPORT and the dashboard opens automatically.

If you use **N Active Sound Studio (N ASS)**, you can turn the sound on and off from the dashboard. Tap the gear icon next to the switch to open N ASS.

![N Carbon with N ASS switched on](docs/themes/carbon-en.png)

This is **N Carbon**, with a red segmented tachometer against a carbon pattern. I used the same sample readings in every screenshot so you can compare the themes. The car is in third gear in SPORT at 84 km/h and 3,420 rpm.

[Installation](#installation) · [Connecting N ASS](#connecting-n-ass) · [More themes](#changing-the-theme) · [Porting to another car](#porting-to-another-car)

### Installation

Check your head unit and firmware before installing. Both language editions target the same Korean hardware. I haven’t verified compatibility with export-market Azera head units.

| | Reference vehicle for 1.0.36 |
| --- | --- |
| Car | 2020 Grandeur IGPE 3.0 LPI, six-speed automatic |
| Head unit | Korean Gen5W, part number `96560G8JA0` |
| Software | `IGPE21.KOR.S5W_M.V039.001.260902` |

Under **Assets**, download the file ending in `-Nemesis.zip`. That’s all you need for the dashboard. If you plan to use the sound controls, install N ASS first as described below.

- **NEMESIS Manager** — Copy the ZIP to the root of a USB drive. With the car parked, open NEMESIS Manager on the head unit and select the ZIP.
- **ADB** — Extract the ZIP, open a terminal in the extracted folder and run the following command.

```sh
adb install -r app/N-Performance-Dash.apk
```

Open **N Performance Dash** from the app list. You can install either public edition over the other and keep your settings. Older private builds use a different certificate and cannot be updated in place.

### Connecting N ASS

1. Install [N ASS 0.11.0 in English](https://github.com/L3V3L-Z3R0/N-Active-Sound-Studio/releases/tag/v0.11.0-en) or [Korean](https://github.com/L3V3L-Z3R0/N-Active-Sound-Studio/releases/tag/v0.11.0). Set up the sound packs, pick a car and set the volume in N ASS.
2. Install and open N Performance Dash. The **N Active Sound** switch near the bottom shows the current playback state. Tap it to turn the sound on or off.
3. Tap the **gear icon beside the switch** to go straight to N ASS. From there you can load a preset or adjust the engine, exhaust, turbo and shift sounds.

There are two gear icons on the screen. The lower one opens N ASS. The one in the top right opens dashboard settings. You can leave the dashboard by tapping the N logo in the top left. The sound keeps playing.

If the switch stays at `—`, check that N ASS is installed and that both apps share a signing certificate. I signed both dashboard editions with the same certificate as the public N ASS 0.11.0 builds. You can use either language in each app.

### What the gauges show

- **Gear** shows D1–D6 in ECO and COMFORT, S1–S6 in SPORT and just the number in manual mode. A plain D means the app is waiting for a valid gear reading.
- **Shift lights** fill in below the tachometer as RPM rises. The gauge changes color at 4,500 rpm, turns red at 6,000 rpm and flashes SHIFT from 6,200 rpm.
- **Temperatures and voltage** include ambient air, transmission fluid, coolant, engine oil and battery voltage. I still need to verify the units and accuracy of both oil readings.
- **THROTTLE** shows accelerator pedal position. **BRAKE** shows pressure in bar. You can set the pressure that fills the bar graph. The default is 164 bar. The brake lights on the car graphic come on at 1 bar.
- **The G meter** shows longitudinal and lateral acceleration. On the right, the guide bends as you turn the wheel. Tire pressures appear beside each wheel in psi. Treat the steering guide, G readings and brake pressure as approximate.

**Auto-open in SPORT mode** is on by default. Switch the car to SPORT and the dashboard opens. If you prefer to leave the map on screen, turn this off in the top-right settings menu.

### Changing the theme

Open **Settings → Theme**. The app remembers your choice. The screenshot above shows N Carbon. Here are the other four themes.

#### N Original

The ice-blue tachometer fills in a continuous arc against a dark blue-gray background.

![N Original](docs/themes/original-en.png)

#### Arctic White

The only light theme. White panels, dark numbers and a steel-blue gauge.

![Arctic White](docs/themes/arctic-en.png)

#### Pure Black

White numbers and gauges on black keep the bright areas of the screen small at night.

![Pure Black](docs/themes/pure-black-en.png)

#### N Black Ice

The same black background with Performance Blue accents and the segmented tachometer from N Carbon.

![N Black Ice](docs/themes/black-ice-en.png)

### Porting to another car

My Grandeur was totaled, so I can’t continue testing on that car. If you want to use the dashboard in another model, please fork the repository. The [developer guide](docs/build.md#english) covers the build and where to start with vehicle inputs.

This is a personal project. I based both editions on 1.0.35, the version I used in my car. I tested power control and the N ASS shortcut in a desktop simulation with all four language combinations. Installation and speaker output with the signed 1.0.36 release still need testing in a car.
