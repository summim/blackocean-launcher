# 해적 서버 런처 (PiratesLauncher)

켜면 업데이트를 맞추고 마인크래프트 1.21.1 + NeoForge 를 띄워 서버에 바로 들어가는 전용 런처입니다.
자바를 같이 담아 유저는 아무것도 따로 깔지 않습니다.

## 유저
[릴리스](../../releases/latest) 에서 `PiratesLauncher-<판>.zip` 을 받아 풀고 `PiratesLauncher.exe` 를 실행합니다.
exe 가 막히면 같은 폴더의 `PiratesLauncher-run.bat` 을 씁니다.

## 구조
- `src/pirates/launcher/Launcher.java` — 화면 · 순서(업데이트 확인 → 바닐라 · NeoForge 설치 → 파일 맞추기 → 실행)
- `Game.java` — 바닐라 · NeoForge 설치와 실행(공식 런처와 같은 폴더 모양, 데이터는 `%APPDATA%\PiratesLauncher`)
- `Pack.java` — 업데이트 목록(manifest.json) 맞추기. `sync` = 늘 서버와 같게 · `once` = 없을 때만 · `managedDirs` 의 낯선 파일은 `<폴더>-removed` 로
- `PackBuilder.java` — 묶음 원본 폴더 → manifest.json + 올릴 파일. Modrinth 에 같은 확인값이 있으면 그 주소를 씀
- `GhPublish.java` — GitHub 릴리스(`pack` 태그)에 올리기
- `SelfUpdate.java` — 런처 스스로 바꾸기(1.1.0 부터). 목록의 `launcher.jar` 가 지금보다 새 판이면 받아서 확인값을 맞춰 보고,
  런처가 꺼진 뒤 일꾼이 `app/PiratesLauncher.jar` 를 바꾸고 같은 방법(exe 면 exe)으로 다시 켭니다. 자바 런타임은 안 바꿉니다.

## 화면(1.3.0 부터)
- `Ui.java` — 테두리 없는 창을 직접 그린다: 해 질 녘 로그타운 항구 배경(`res/hero.jpg`, 천천히 흐름) · 금색 로고 · 서버 상태(목록 핑으로 열림 · 접속자 수, 20초마다) ·
  소식 카드 · 금색 「게임 시작」 · 진행 막대 · 오른쪽에서 밀려 나오는 설정(메모리 · 바로 접속 · 폴더).
- 글꼴: Pretendard(한글) · Cinzel Decorative(로고), 둘 다 SIL OFL — `res/fonts`, 배포 zip 의 `licenses/`.
- 소식 카드: `pack.json` 에 `"news": [{"tag": "업데이트|이벤트|점검|공지", "title": "...", "body": "...", "date": "2026.11.29"}]` 를 넣고
  묶음을 다시 올리면 런처 첫 화면에 최대 3장 뜬다. 없으면 공지 · 묶음 판으로 자동으로 만든다.

## 게임을 끄지 않는 업데이트(1.4.0 부터)
게임 중인 런처가 1분마다 목록을 보고, 새 묶음이 올라오면 바뀐 파일을 둘로 나눈다.
- **`pirates-live/` 아래 파일(그림 · 소리 · 모델 · 번역 · 글꼴 — 리소스팩 모양)** → 게임 폴더에 바로 받고 `pirates-live.signal` 을 쓴다.
  클라 모드 `pirates_live`(묶음 `mods/`, 소스 `live-mod/`)가 그 폴더를 늘 켜진 리소스팩(맨 위)으로 쓰고, 신호가 바뀌면 게임 안에서 리소스를 다시 읽는다.
  **서버에서 아무것도 안 해도 되고 게임도 안 꺼진다.**
- **나머지(모드 jar · 설정)** → `cache/staged/<sha1>` 에 미리 받아 둔다. 서버가 `[PIRATES-UPDATE]` 로 내보내면 받는 시간 없이 옮겨 쓰고 바로 다시 켠다.

운영자: 리소스만 바꿀 때는 `pack-src/pirates-live/assets/<이름공간>/...` 에 넣고 「업데이트 올리기」만 하면 된다(1~2분 안에 접속자 화면에 적용).
모드 jar 가 바뀌면 지금처럼 묶음을 올린 뒤 서버에서 `update_restart.sh --client`.

## 게임 중 업데이트(1.2.0 부터)
게임을 켜도 런처는 트레이에 남아 1분마다 목록을 확인합니다. 운영자가 새 묶음을 올린 뒤
`/kick @a [PIRATES-UPDATE] 업데이트 적용` 처럼 이유에 `[PIRATES-UPDATE]` 를 달아 내보내면,
런처가 클라 기록에서 그 줄을 보고 게임을 닫고 → 업데이트(런처 새 판이면 런처까지) → 다시 켜서 자동 접속합니다.

## 런처 새 판 내기
1. `Launcher.java` 의 `VERSION` 을 올리고 `bash build.sh <목록 주소>`
2. `pack.json` 의 `launcher.version` 을 같은 판으로, `jarFile` 은 `build/jar/PiratesLauncher.jar`
3. 새 zip 을 `v<판>` 릴리스로 올린 뒤(새로 까는 사람용) 아래 「업데이트 올리기」 — 이미 깐 런처는 다음에 켤 때 스스로 바뀝니다.
   (1.0.0 런처는 스스로 바꾸기가 없어 「새 런처」 창만 뜹니다 — 한 번만 손으로 받으면 그 뒤로는 자동)

## 업데이트 올리기
    javac -encoding UTF-8 -d build/classes src/pirates/launcher/*.java
    java -cp build/classes pirates.launcher.PackBuilder pack-src pack.json pack-gh
    java -cp build/classes pirates.launcher.GhPublish upload <토큰파일> summim/blackocean-launcher pack pack-gh

## 런처 빌드
    bash build.sh https://github.com/summim/blackocean-launcher/releases/download/pack/manifest.json
