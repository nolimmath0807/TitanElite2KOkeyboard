#!/usr/bin/env bash
# tailsrc Java 8 격리 컴파일, 단위 테스트, 매니페스트 패치 및 ADB 판별 검증을 실행한다.
set -euo pipefail
source "$(dirname "$0")/common.sh"
cd "$ROOT"

setup_java

TEST_OUT="$ROOT/build/test-out"
MAIN_OUT="$TEST_OUT/main"
TEST_CLASSES="$TEST_OUT/tests"
MANIFEST_CHECK_DIR="$TEST_OUT/manifest-check"
PYCACHE_DIR="$TEST_OUT/pycache"

rm -rf "$TEST_OUT"
mkdir -p "$MAIN_OUT" "$TEST_CLASSES" "$MANIFEST_CHECK_DIR" "$PYCACHE_DIR"

echo "[1/4] tailsrc Java 8 격리 컴파일을 검사합니다 (android.jar 없음)."
javac --release 8 -encoding UTF-8 -Xlint:all \
  -cp "$MAIN_OUT" \
  -sourcepath "$ROOT/tailsrc" \
  -d "$MAIN_OUT" \
  "$ROOT/tailsrc/jc/Hangul.java" \
  "$ROOT/tailsrc/jc/Tail.java"

echo "[2/4] 테스트 및 목 클래스를 컴파일합니다."
javac --release 8 -encoding UTF-8 -Xlint:all \
  -cp "$MAIN_OUT" \
  -d "$TEST_CLASSES" \
  "$ROOT/tests/android/view/inputmethod/InputConnection.java" \
  "$ROOT/tests/android/view/inputmethod/SurroundingText.java" \
  "$ROOT/tests/extmock/NonPublicMocks.java" \
  "$ROOT/tests/HangulTest.java" \
  "$ROOT/tests/TailTest.java"

echo "[3/4] Java 단위 테스트를 실행합니다."
java -ea -cp "$MAIN_OUT:$TEST_CLASSES" HangulTest
java -ea -cp "$MAIN_OUT:$TEST_CLASSES" jc.TailTest

echo "[4/4] patch-manifest.py와 common.sh 보조 검증을 실행합니다."
PYTHONPYCACHEPREFIX="$PYCACHE_DIR" python3 -m py_compile "$ROOT/scripts/patch-manifest.py"

SYNTH_MANIFEST="$MANIFEST_CHECK_DIR/AndroidManifest.xml"
MANIFEST_OUT="$MANIFEST_CHECK_DIR/patch-manifest.out"

cat > "$SYNTH_MANIFEST" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    android:coreApp="true"
    package="${PKG_STOCK}">
    <permission
        android:name="${PKG_STOCK}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        android:protectionLevel="signature" />
    <uses-permission android:name="${PKG_STOCK}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" />
    <application android:name="${PKG_STOCK}.App">
        <activity
            android:name=".RelativeActivity"
            android:exported="true" />
        <service
            android:name="BareService"
            android:exported="false"
            android:permission="${PKG_STOCK}.permission.X" />
        <activity-alias
            android:name="${PKG_STOCK}.RelativeAlias"
            android:exported="false"
            android:targetActivity=".RelativeActivity" />
        <provider
            android:name="androidx.startup.InitializationProvider"
            android:authorities="${PKG_STOCK}.a;${PKG_STOCK}.b"
            android:exported="false" />
        <meta-data
            android:name="com.example.legacy"
            android:value="${PKG_STOCK}.legacy" />
    </application>
</manifest>
EOF

python3 "$ROOT/scripts/patch-manifest.py" "$SYNTH_MANIFEST" "$PKG_STOCK" "$PKG_KO" > "$MANIFEST_OUT"

python3 - "$SYNTH_MANIFEST" "$MANIFEST_OUT" "$PKG_STOCK" "$PKG_KO" <<'PY'
# 합성 매니페스트 패치 결과 XML과 잔존 검사 출력 문구를 검증한다.
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID_NS = "http://schemas.android.com/apk/res/android"
A_NAME = f"{{{ANDROID_NS}}}name"
A_CORE_APP = f"{{{ANDROID_NS}}}coreApp"
A_TARGET_ACTIVITY = f"{{{ANDROID_NS}}}targetActivity"
A_AUTHORITIES = f"{{{ANDROID_NS}}}authorities"
A_PERMISSION = f"{{{ANDROID_NS}}}permission"
A_VALUE = f"{{{ANDROID_NS}}}value"

manifest_path = Path(sys.argv[1])
output_path = Path(sys.argv[2])
stock_pkg = sys.argv[3]
target_pkg = sys.argv[4]

root = ET.parse(manifest_path).getroot()
output_text = output_path.read_text(encoding="utf-8")

assert root.tag == "manifest", f"루트 태그 불일치 ({root.tag})."
assert root.attrib.get("package") == target_pkg, (
    f"루트 package 치환 실패 ({root.attrib.get('package')})."
)
assert A_CORE_APP not in root.attrib and "coreApp" not in root.attrib, (
    "루트 coreApp 속성이 제거되지 않았습니다."
)
for elem in root.iter():
    assert A_CORE_APP not in elem.attrib, "요소에서 coreApp 속성이 발견되었습니다."

perm = root.find("permission")
uses_perm = root.find("uses-permission")
assert perm is not None and uses_perm is not None, "권한 요소를 찾지 못했습니다."
expected_dyn_perm = f"{target_pkg}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
assert perm.attrib.get(A_NAME) == expected_dyn_perm, (
    f"permission 치환 실패 ({perm.attrib.get(A_NAME)})."
)
assert uses_perm.attrib.get(A_NAME) == expected_dyn_perm, (
    f"uses-permission 치환 실패 ({uses_perm.attrib.get(A_NAME)})."
)

app = root.find("application")
assert app is not None, "application 요소를 찾지 못했습니다."
assert app.attrib.get(A_NAME) == f"{stock_pkg}.App", (
    f"application 클래스명 유지 실패 ({app.attrib.get(A_NAME)})."
)

activity = app.find("activity")
assert activity is not None, "activity 요소를 찾지 못했습니다."
assert activity.attrib.get(A_NAME) == f"{stock_pkg}.RelativeActivity", (
    f"상대 activity 클래스명 확장 실패 ({activity.attrib.get(A_NAME)})."
)

service = app.find("service")
assert service is not None, "service 요소를 찾지 못했습니다."
assert service.attrib.get(A_NAME) == f"{stock_pkg}.BareService", (
    f"단순 service 클래스명 확장 실패 ({service.attrib.get(A_NAME)})."
)
assert service.attrib.get(A_PERMISSION) == f"{target_pkg}.permission.X", (
    f"service android:permission 치환 실패 ({service.attrib.get(A_PERMISSION)})."
)

alias = app.find("activity-alias")
assert alias is not None, "activity-alias 요소를 찾지 못했습니다."
assert alias.attrib.get(A_NAME) == f"{stock_pkg}.RelativeAlias", (
    f"activity-alias android:name 유지 실패 ({alias.attrib.get(A_NAME)})."
)
assert alias.attrib.get(A_TARGET_ACTIVITY) == f"{stock_pkg}.RelativeActivity", (
    f"activity-alias targetActivity 확장 실패 ({alias.attrib.get(A_TARGET_ACTIVITY)})."
)

provider = app.find("provider")
assert provider is not None, "provider 요소를 찾지 못했습니다."
assert provider.attrib.get(A_AUTHORITIES) == f"{target_pkg}.a;{target_pkg}.b", (
    f"복수 authorities 치환 실패 ({provider.attrib.get(A_AUTHORITIES)})."
)

meta = app.find("meta-data")
assert meta is not None, "meta-data 요소를 찾지 못했습니다."
assert meta.attrib.get(A_VALUE) == f"{stock_pkg}.legacy", (
    f"meta-data 잔존 값 불일치 ({meta.attrib.get(A_VALUE)})."
)

expected_lines = [
    "android:coreApp 속성 제거 건수는 1건입니다.",
    "상대 컴포넌트 클래스명 확장 건수는 3건입니다.",
    "android:authorities 항목 치환 건수는 2건입니다.",
    "권한 관련 속성 치환 건수는 3건입니다.",
    "정상 유지된 원본 패키지 컴포넌트 클래스는 총 5건입니다.",
    "예상 외 원 패키지 문자열 잔존 항목이 1건 발견되었습니다.",
    f"<meta-data> android:value 위치의 값({stock_pkg}.legacy)에 원 패키지 문자열이 남아 있습니다.",
    "저장된 매니페스트의 패키지·authorities·권한 치환 검증을 통과했습니다.",
]
for line in expected_lines:
    assert line in output_text, f"patch-manifest.py 출력에 기대 문구가 없습니다 ({line})."

print("patch-manifest.py 합성 매니페스트 검증을 통과했습니다.")
PY

# 이미 대상 패키지로 패치된 매니페스트를 다시 패치하면 오류로 거부하는지 확인한다.
if python3 "$ROOT/scripts/patch-manifest.py" "$SYNTH_MANIFEST" "$PKG_STOCK" "$PKG_KO" >/dev/null 2>&1; then
  echo "[오류] 이미 패치된 매니페스트에 대해 patch-manifest.py가 실패하지 않았습니다." >&2
  exit 1
fi

# common.sh의 is_windows_adb() 판별 로직을 서브셸에서 검증한다.
assert_is_windows_adb() {
  local adb_val="$1"
  local expected="$2"
  local actual
  if (
    ADB="$adb_val"
    source "$ROOT/scripts/common.sh"
    is_windows_adb
  ); then
    actual="true"
  else
    actual="false"
  fi
  if [ "$actual" != "$expected" ]; then
    echo "[오류] is_windows_adb 검증에 실패했습니다 (${adb_val} 기대값 ${expected}, 실제값 ${actual})." >&2
    exit 1
  fi
}

assert_is_windows_adb "/mnt/d/linux/adb" "false"
assert_is_windows_adb "/mnt/c/platform-tools/adb.exe" "true"
assert_is_windows_adb "ADB.EXE" "true"
assert_is_windows_adb "/usr/bin/adb" "false"
echo "common.sh is_windows_adb() 검증을 통과했습니다."

echo "모든 컴파일 검사, 단위 테스트 및 스크립트 검증을 통과했습니다."
