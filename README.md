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

## 화면(1.5.0 부터 — 공식 홈페이지 모양)
- `Ui.java` — 홈페이지(pirates.notangry.fun) CSS 값을 옮겨 직접 그린다: 크림색 윗줄(해골 문장 · PIRATES SERVER · 공지 사항/뉴스/랭킹/해적단/제보&문의 → 홈페이지 쪽 열기 · 공식 홈페이지 단추),
  달밤 바다 배너(곰 · 용 해적선이 흔들림, 그림은 홈페이지 것 `res/site`), 소식 패널(카드 3장 · 전체 보기), 출항 패널(닉네임 · 게임 시작 · 설정 · 진행 · 서버 상태).
- 글꼴: 한글은 전부 주아체(Jua), 영문 로고는 Cinzel — 둘 다 SIL OFL(`res/fonts`, 배포 zip 의 `licenses/`). 주아체에 없는 기호(· — 「」 …)는 `Ui.t()` 가 비슷한 글자로 바꿔 그린다.
- 소식 카드: `pack.json` 의 `"news": [{"tag","title","body","date"}]` (최대 3장). 배너 글: `"hero": {"kicker","title","red","sub"}` — 비우면 기본 글.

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

## 런처 묶음 올리기 — git push 하면 자동(2026-12-01 부터)
유저 런처가 받는 묶음(릴리스 `pack` · `pack2`)은 **이 저장소의 `pack/` 에서 GitHub Actions 가 만든다**(`.github/workflows/pack.yml`).
`pack/` 를 고친 커밋이 `main` 에 들어가면 묶음이 다시 만들어져 올라가고, 유저는 다음에 런처를 켤 때(게임 중이면 1분 안에) 받는다.

- `pack/client/` — 유저 게임 폴더 모양 그대로(`mods/` · `config/` · `resourcepacks/` · `pirates-live/` · `options.txt`).
  모드를 바꾸려면 **옛 jar 를 지우고 새 jar 를 넣어 커밋**한다(이름에 판 번호를 넣을 것 — 같은 이름이면 옛 파일과 구분이 안 된다).
- `pack/pack.json` — 묶음 설정: 런처 첫 화면 글(`notice` · `hero` · `news`), 런처 판(`launcher`), 처음 한 번만 놓는 파일(`once`),
  그리고 **`externals` = 저장소에 jar 를 넣지 않고 주소만 적는 파일**:
  - 공식 사이트(Modrinth 등) 모드 · 셰이더 — 판을 바꾸려면 그 줄의 `path` · `url` · `sha1` · `size` 를 고친다.
  - 100MB 가 넘는 우리 jar(`pirate_newship` · `pirate_hullproto`) — git 이 못 받는다. 바꿀 땐 jar 를 pack 릴리스에 `<sha1>.jar` 이름으로 먼저 올리고 그 줄을 고친다.
  - 같은 파일을 `pack/client` 와 `externals` 에 **둘 다 넣으면 검사가 막는다.**
- 손으로 돌리기: Actions → 「런처 묶음 배포」 → Run workflow(올리기를 끄면 만들고 지금 것과 비교만 — 결과는 실행 요약에).
- 검사: 겹친 경로 · 받을 곳 없는 파일 · 모드가 20개 아래로 줄어든 커밋(통째로 지운 실수)이면 올리지 않고 실패한다.
- **이제 묶음을 손으로 올리지 않는다** — 손으로 올린 줄은 다음 push 때 저장소 내용으로 덮인다.
- 서버 jar(클라 · 서버 둘 다 쓰는 모드)는 여기서 안 바뀐다 — 서버 교체 · 재시작은 따로 한다(묶음 먼저, 서버 나중).

## 서버 jar 자동 교체 — op 가 게임 안에서 재시작을 고른다(2026-12-01 부터)
- `pack/server/mods/` — 본 서버(로그타운) `mods/` 에 들어가는 **우리 모드** jar. 바꾸려면 옛 jar 를 지우고 새 jar 를 넣어 push 한다.
  클라 · 서버 둘 다 쓰는 모드는 `pack/client/mods` 와 `pack/server/mods` **둘 다** 바꾼다.
- geumu 의 감시 일꾼(`/srv/neoforge/autoupdate`, 1분마다)이 이렇게 한다:
  1. 그 push 의 런처 묶음 배포(Actions)가 **성공**했고, push 한 사람이 **geumu 의 허용 명단**에 있는지 본다(아니면 안 바꾸고 op 에게 알림).
  2. 새 jar 를 받아 검사한다(깨진 zip · NeoForge 모드가 아닌 jar 는 막음).
  3. 접속한 op 에게 채팅 버튼 **[지금 재시작] [30분 뒤]** — 15분마다 다시 묻는다. 누가 「지금」 을 누르면 30초 예고 뒤 재시작하며 jar 를 바꾼다.
  4. 서버가 안 켜지거나 켜진 뒤 1분 안에 죽으면 **옛 jar 로 되돌리고** 다시 켠다.
- 바꾸는 것은 jar 뿐 — 설정 · 월드는 안 건드린다. 저장소에서 jar 를 빼도 서버에서는 안 지운다. 같은 모드는 「판 번호 앞 이름」 으로 찾는다(`piratepvp-0.18.4.jar` → `piratepvp-*.jar` 를 바꿈).
- 100MB 넘는 jar · 바깥 모드(LuckPerms 등) · 대기실 서버는 대상이 아니다.
- **업데이트 허용 아이디**: `.github/pack-allowed.txt`(런처 묶음)와 geumu `/srv/neoforge/autoupdate/allowed.txt`(서버 — git 으로 못 고침) 두 곳. 오너가 정한 사람만 넣는다.
