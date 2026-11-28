#!/usr/bin/env bash
# 런처 빌드: 컴파일 → jar → 자바 실행기(jlink) → exe 폴더(jpackage) → zip
#   쓰는 법:  bash build.sh <업데이트 목록 주소>   (예: http://주소:포트/manifest.json)
set -euo pipefail
cd "$(dirname "$0")"
URL="${1:?업데이트 목록 주소(manifest.json)를 주세요}"
VER=$(grep -o 'VERSION = "[^"]*"' src/pirates/launcher/Launcher.java | cut -d'"' -f2)

rm -rf build && mkdir -p build/classes build/jar build/dist
javac -encoding UTF-8 --release 21 -d build/classes src/pirates/launcher/*.java
printf '%s' "$URL" > build/classes/pack-url.txt
[ -f res/icon.png ] && cp res/icon.png build/classes/
cp res/hero.jpg build/classes/                      # 첫 화면 배경(해 질 녘 로그타운 항구)
mkdir -p build/classes/fonts && cp res/fonts/*.otf res/fonts/*.ttf build/classes/fonts/   # Pretendard · Cinzel Decorative (OFL)
jar --create --file build/jar/PiratesLauncher.jar --main-class pirates.launcher.Launcher -C build/classes .

# 마인크래프트까지 이 자바로 돌리므로 JDK 모듈을 통째로 담는다(개발 도구 · 디버그 정보는 뺌)
jlink --add-modules ALL-MODULE-PATH --strip-debug --no-header-files --no-man-pages \
      --compress zip-6 --output build/runtime

ICON=()
[ -f res/icon.ico ] && ICON=(--icon res/icon.ico)
jpackage --type app-image --name PiratesLauncher --app-version "$VER" \
         --input build/jar --main-jar PiratesLauncher.jar --main-class pirates.launcher.Launcher \
         --runtime-image build/runtime --dest build/dist "${ICON[@]}" \
         --java-options "-Dfile.encoding=UTF-8" --java-options "-Dstdout.encoding=UTF-8"

D=build/dist/PiratesLauncher
# exe 가 Windows 앱 제어(서명 없음)에 막힐 때 쓰는 길 — 서명된 자바 실행기로 띄운다
printf '@echo off\r\ncd /d "%%~dp0"\r\nstart "" "runtime\\bin\\javaw.exe" -Dfile.encoding=UTF-8 -jar "app\\PiratesLauncher.jar"\r\n' > "$D/PiratesLauncher-run.bat"
cp res/readme.txt "$D/읽어주세요.txt"
mkdir -p "$D/licenses" && cp res/fonts/OFL-*.txt "$D/licenses/"
(cd build/dist && powershell.exe -NoProfile -Command "Compress-Archive -Force -Path PiratesLauncher -DestinationPath PiratesLauncher-$VER.zip")
ls -la build/dist
