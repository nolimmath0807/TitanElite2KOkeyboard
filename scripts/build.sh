#!/usr/bin/env bash
# [2단계] jc.Hangul과 jc.Tail을 컴파일해 classes2.dex로 묶고 서명된 한국어판 APK를 빌드한다.
set -euo pipefail
source "$(dirname "$0")/common.sh"
cd "$ROOT"

setup_java
ensure_apktool
ensure_build_tools

BUILD_DIR="$ROOT/build/kika-ko"
KEYSTORE="$ROOT/build/titan-ko.keystore"
KEYPASS="$ROOT/build/titan-ko.pass"
OUT_APK="$ROOT/dist/kika-ko.apk"
UNSIGNED_APK="$ROOT/build/kika-ko-unsigned.apk"
ALIGNED_APK="$ROOT/build/kika-ko-aligned.apk"
BUILD_LOG="$ROOT/build/apktool-build.log"

[ -d "$BUILD_DIR" ] || { echo "[오류] build/kika-ko가 없습니다. 먼저 scripts/decode-patch.sh를 실행하세요." >&2; exit 1; }
[ -f "$KEYSTORE" ] && [ -f "$KEYPASS" ] || { echo "[오류] 서명 키스토어가 없습니다. 먼저 scripts/decode-patch.sh를 실행하세요." >&2; exit 1; }

mkdir -p "$ROOT/dist" "$ROOT/build"

# 1. Hangul.java와 Tail.java를 컴파일해 classes2.dex를 생성한다.
rm -rf "$ROOT/tailsrc/out" "$ROOT/tailsrc/classes.dex" "$ROOT/tailsrc/classes2.dex"
mkdir -p "$ROOT/tailsrc/out"
javac --release 8 -encoding UTF-8 -d "$ROOT/tailsrc/out" \
  "$ROOT/tailsrc/jc/Hangul.java" \
  "$ROOT/tailsrc/jc/Tail.java"

CLASS_FILES=()
while IFS= read -r -d '' cf; do
  CLASS_FILES+=("$cf")
done < <(find "$ROOT/tailsrc/out" -type f -name '*.class' -print0)
[ "${#CLASS_FILES[@]}" -gt 0 ] || { echo "[오류] 컴파일된 클래스 파일이 없습니다." >&2; exit 1; }

java -cp "$BUILD_TOOLS_DIR/lib/d8.jar" com.android.tools.r8.D8 \
  --release --min-api 21 \
  --output "$ROOT/tailsrc" \
  "${CLASS_FILES[@]}"
cp "$ROOT/tailsrc/classes.dex" "$ROOT/tailsrc/classes2.dex"

# 2. apktool로 APK를 빌드하며 실패 감지 누락을 막기 위해 출력 파이프를 쓰지 않는다.
rm -f "$UNSIGNED_APK" "$ALIGNED_APK" "$OUT_APK"
if ! java -jar "$APKTOOL_JAR" b "$BUILD_DIR" -o "$UNSIGNED_APK" > "$BUILD_LOG" 2>&1; then
  echo "[오류] apktool 빌드에 실패했습니다." >&2
  tail -20 "$BUILD_LOG" >&2
  exit 1
fi

# 3. apktool 빌드 직후이자 zipalign 직전에 multidex용 classes2.dex를 주입한다.
python3 - "$UNSIGNED_APK" "$ROOT/tailsrc/classes2.dex" <<'PY'
import sys
import zipfile

apk_path, dex_path = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk_path, "r") as zr:
    if "classes2.dex" in zr.namelist():
        raise SystemExit("[오류] APK에 이미 classes2.dex가 들어 있습니다.")
with zipfile.ZipFile(apk_path, "a", compression=zipfile.ZIP_DEFLATED) as za:
    za.write(dex_path, "classes2.dex")
PY

# 4. zipalign 정렬 후 apksigner로 APK를 서명하고 검증한다.
"$BUILD_TOOLS_DIR/zipalign" -f 4 "$UNSIGNED_APK" "$ALIGNED_APK"
"$BUILD_TOOLS_DIR/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias titan \
  --ks-pass "file:$KEYPASS" \
  --key-pass "file:$KEYPASS" \
  --out "$OUT_APK" \
  "$ALIGNED_APK"
"$BUILD_TOOLS_DIR/apksigner" verify "$OUT_APK"

rm -f "$UNSIGNED_APK" "$ALIGNED_APK"
echo "BUILD-OK"
ls -la "$OUT_APK"
