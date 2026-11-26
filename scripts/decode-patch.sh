#!/usr/bin/env bash
# [1단계] 기기 원본 Kika APK(v167) 버전을 검증하고 디코딩·스말리·매니페스트·앱 이름·키스토어 패치를 준비한다.
set -euo pipefail
source "$(dirname "$0")/common.sh"
cd "$ROOT"

usage() {
  cat <<'EOF'
사용법은 scripts/decode-patch.sh [--allow-untested-version] [-h|--help] 입니다.
옵션 안내입니다.
  --allow-untested-version  검증된 v167과 다른 버전이어도 경고 배너를 출력한 뒤 계속 진행합니다.
  -h, --help                이 도움말을 출력하고 종료합니다.
EOF
}

print_untested_warning_banner() {
  local detail="$1"
  cat >&2 <<EOF
============================================================
[경고] --allow-untested-version 옵션으로 검증되지 않은 버전 우회를 활성화했습니다.
[경고] 이 저장소의 스말리 패치는 원본 Kika v${EXPECTED_VER_CODE} 전용으로 검증되었습니다.
[경고] ${detail}
[경고] 스말리 훅 오프셋이나 시그니처 불일치로 빌드 실패 또는 입력기 오동작이 발생할 수 있습니다.
============================================================
EOF
}

ALLOW_UNTESTED_VERSION=0
while [ "$#" -gt 0 ]; do
  case "$1" in
    --allow-untested-version)
      ALLOW_UNTESTED_VERSION=1
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "[오류] 알 수 없는 인자입니다 ($1)." >&2
      usage >&2
      exit 1
      ;;
  esac
  shift
done

setup_java
ensure_apktool

if ! command -v python3 >/dev/null 2>&1; then
  echo "[오류] python3를 찾을 수 없습니다. Python 3를 설치한 뒤 다시 실행하세요." >&2
  exit 1
fi

if ! command -v keytool >/dev/null 2>&1; then
  echo "[오류] keytool을 찾을 수 없습니다. JDK 설치 상태를 확인한 뒤 다시 실행하세요." >&2
  exit 1
fi

STOCK="$ROOT/build/KikaInputMethod-stock.apk"
STOCK_TMP=""
BUILD_DIR="$ROOT/build/kika-ko"
KEYSTORE="$ROOT/build/titan-ko.keystore"
KEYPASS="$ROOT/build/titan-ko.pass"
KEYSTORE_TMP_DIR=""

cleanup() {
  if [ -n "${KEYSTORE_TMP_DIR:-}" ] && [ -d "$KEYSTORE_TMP_DIR" ]; then
    rm -rf "$KEYSTORE_TMP_DIR"
  fi
  if [ -n "${STOCK_TMP:-}" ] && [ -f "$STOCK_TMP" ]; then
    rm -f "$STOCK_TMP"
  fi
}
trap cleanup EXIT
trap 'cleanup; exit 130' INT
trap 'cleanup; exit 143' TERM

mkdir -p "$ROOT/build"

# 1. 캐시 APK 존재 여부와 무관하게 연결된 기기의 원본 IME 버전을 항상 먼저 확인한다.
if ! DUMPSYS_RAW="$("$ADB" shell dumpsys package "$PKG_STOCK" 2>&1)"; then
  echo "[오류] 기기에서 ${PKG_STOCK} 패키지 정보를 조회하지 못했습니다. ADB 연결 상태와 기기 권한을 확인하세요." >&2
  if [ -n "$DUMPSYS_RAW" ]; then
    printf '%s\n' "$DUMPSYS_RAW" >&2
  fi
  exit 1
fi
DUMPSYS="$(printf '%s\n' "$DUMPSYS_RAW" | tr -d '\r')"

VER_INFO="$(python3 -c '
import re
import sys

text = sys.stdin.read()
code_match = re.search(r"\bversionCode=([0-9]+)\b", text)
name_match = re.search(r"\bversionName=([^\s]+)", text)
print(code_match.group(1) if code_match else "")
print(name_match.group(1) if name_match else "")
' <<< "$DUMPSYS")"
VER_CODE=""
VER_NAME=""
{
  IFS= read -r VER_CODE || true
  IFS= read -r VER_NAME || true
} <<< "$VER_INFO"

if [ -z "$VER_CODE" ]; then
  echo "[오류] 기기에서 ${PKG_STOCK}의 versionCode를 읽지 못했습니다. ADB 연결 상태와 원본 Kika 설치 여부를 확인하세요." >&2
  echo "[오류] 기기 versionCode 파싱 실패는 --allow-untested-version 옵션으로도 우회할 수 없습니다." >&2
  exit 1
fi

echo "감지된 기기 원본 IME 버전은 versionCode=${VER_CODE}, versionName=${VER_NAME:-unknown} 입니다."

if [ "$VER_CODE" != "$EXPECTED_VER_CODE" ]; then
  if [ "$ALLOW_UNTESTED_VERSION" != "1" ]; then
    echo "[경고] 이 저장소의 스말리 패치는 v${EXPECTED_VER_CODE} 전용입니다. 기기에서 감지된 버전(versionCode=${VER_CODE}, versionName=${VER_NAME:-unknown})이 달라 중단합니다." >&2
    echo "[안내] 스말리 훅 호환성을 직접 확인한 뒤 강제로 진행하려면 --allow-untested-version 옵션을 명시적으로 지정해 다시 실행하세요." >&2
    exit 1
  fi
  print_untested_warning_banner "기기 원본 IME 버전(versionCode=${VER_CODE}, versionName=${VER_NAME:-unknown})이 검증된 v${EXPECTED_VER_CODE}와 다릅니다."
fi

# 2. 캐시 APK가 없으면 기기에서 원본 APK를 추출하고 있으면 캐시를 재사용한다.
if [ ! -f "$STOCK" ]; then
  if ! PM_PATH_OUT="$("$ADB" shell pm path "$PKG_STOCK" 2>&1)"; then
    echo "[오류] 기기에서 ${PKG_STOCK} APK 경로를 조회하지 못했습니다." >&2
    if [ -n "$PM_PATH_OUT" ]; then
      printf '%s\n' "$PM_PATH_OUT" >&2
    fi
    exit 1
  fi
  DEV_PATH="$(printf '%s\n' "$PM_PATH_OUT" | tr -d '\r' | awk '!found && /^package:/ { sub(/^package:/, ""); print; found=1 }')"
  if [ -z "$DEV_PATH" ]; then
    echo "[오류] 기기에서 ${PKG_STOCK} APK 경로를 찾을 수 없습니다." >&2
    exit 1
  fi
  echo "기기에서 원본 APK를 추출합니다 (${DEV_PATH})."
  STOCK_TMP="${STOCK}.tmp"
  rm -f "$STOCK_TMP"
  if ! "$ADB" pull "$DEV_PATH" "$(adb_host_path "$STOCK_TMP")"; then
    rm -f "$STOCK_TMP"
    STOCK_TMP=""
    echo "[오류] 기기에서 원본 APK를 내려받지 못했습니다 (${DEV_PATH})." >&2
    exit 1
  fi
  mv "$STOCK_TMP" "$STOCK"
  STOCK_TMP=""
else
  echo "캐시된 원본 APK를 재사용합니다 (${STOCK})."
fi

# 3. apktool로 원본 APK를 디코딩한다.
rm -rf "$BUILD_DIR"
java -jar "$APKTOOL_JAR" d -f --only-main-classes -o "$BUILD_DIR" "$STOCK"

# 4. 디코딩 직후 apktool.yml 메타데이터와 기기·검증 버전 일치를 필수로 검증한다.
APKTOOL_YML="$BUILD_DIR/apktool.yml"
if [ ! -f "$APKTOOL_YML" ]; then
  echo "[오류] 디코딩된 APK에 apktool.yml이 없습니다 (${APKTOOL_YML})." >&2
  echo "[오류] APK 메타데이터 누락은 --allow-untested-version 옵션으로도 우회할 수 없습니다." >&2
  exit 1
fi

YML_INFO="$(python3 - "$APKTOOL_YML" <<'PY'
import re
import sys
from pathlib import Path

text = Path(sys.argv[1]).read_text(encoding="utf-8")
code_match = re.search(r"(?m)^\s*versionCode:\s*['\"]?([0-9]+)['\"]?(?:\s+#.*)?\s*$", text)
name_match = re.search(r"(?m)^\s*versionName:\s*['\"]?([^'\"\r\n]+?)['\"]?\s*$", text)
code = code_match.group(1) if code_match else ""
name = name_match.group(1).strip() if name_match else ""
if name.lower() == "null":
    name = ""
print(code)
print(name)
PY
)"
YML_CODE=""
YML_NAME=""
{
  IFS= read -r YML_CODE || true
  IFS= read -r YML_NAME || true
} <<< "$YML_INFO"

if [ -z "$YML_CODE" ]; then
  echo "[오류] apktool.yml에서 디코딩된 APK의 versionCode를 읽지 못했습니다 (${APKTOOL_YML})." >&2
  echo "[오류] APK 메타데이터 파싱 실패는 --allow-untested-version 옵션으로도 우회할 수 없습니다." >&2
  exit 1
fi

echo "디코딩된 APK 메타데이터 버전은 versionCode=${YML_CODE}, versionName=${YML_NAME:-unknown} 입니다."

if [ "$YML_CODE" != "$EXPECTED_VER_CODE" ] || [ "$YML_CODE" != "$VER_CODE" ]; then
  MISMATCH_SUMMARY=""
  if [ "$YML_CODE" != "$EXPECTED_VER_CODE" ]; then
    MISMATCH_SUMMARY="검증된 v${EXPECTED_VER_CODE}와 불일치"
  fi
  if [ "$YML_CODE" != "$VER_CODE" ]; then
    if [ -n "$MISMATCH_SUMMARY" ]; then
      MISMATCH_SUMMARY="${MISMATCH_SUMMARY}, 연결된 기기 버전(v${VER_CODE})과 불일치"
    else
      MISMATCH_SUMMARY="연결된 기기 버전(v${VER_CODE})과 불일치"
    fi
  fi

  if [ "$ALLOW_UNTESTED_VERSION" != "1" ]; then
    echo "[오류] 디코딩된 APK의 versionCode(${YML_CODE}, versionName=${YML_NAME:-unknown}) 검증에 실패했습니다 (${MISMATCH_SUMMARY})." >&2
    echo "[안내] 캐시된 APK가 기기 버전과 다르면 ${STOCK} 파일을 삭제한 뒤 다시 실행하세요." >&2
    echo "[안내] 검증되지 않은 버전으로 강제 진행하려면 --allow-untested-version 옵션을 명시적으로 지정하세요." >&2
    exit 1
  fi
  print_untested_warning_banner "디코딩된 APK의 versionCode(${YML_CODE}, versionName=${YML_NAME:-unknown}) 검증이 불일치합니다 (${MISMATCH_SUMMARY})."
fi

# 5. 기기 원본 스말리의 메서드 첫머리에 Tail 훅만 끼워 넣는다(같은 v167 이라도 빌드마다 난독화 이름이 달라 파일 통째 교체는 깨진다).
python3 "$ROOT/scripts/apply-hooks.py" "$BUILD_DIR/smali"

# 6. 매니페스트의 패키지·authority·권한을 XML 구조적으로 치환하고 coreApp 속성을 제거한다.
MANIFEST="$BUILD_DIR/AndroidManifest.xml"
python3 "$ROOT/scripts/patch-manifest.py" "$MANIFEST" "$PKG_STOCK" "$PKG_KO"
# 한/영 전환 토스트는 알림 권한이 없으면 안드로이드가 숨기므로 권한 선언을 추가한다.
grep -q 'android.permission.POST_NOTIFICATIONS' "$MANIFEST" \
  || sed -i '0,/<uses-permission/s//<uses-permission android:name="android.permission.POST_NOTIFICATIONS" \/>\n    &/' "$MANIFEST"

# 7. 로케일별 res/values*/strings.xml의 app_name을 XML 파서로 안전하게 Kika 한글로 변경한다.
python3 - "$BUILD_DIR/res" "Kika 한글" <<'PY'
import io
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

res_dir = Path(sys.argv[1])
app_name = sys.argv[2]

if not res_dir.is_dir():
    raise SystemExit(f"[오류] 리소스 디렉터리를 찾을 수 없습니다 ({res_dir}).")

updated_files = 0
updated_nodes = 0

for xml_path in sorted(res_dir.glob("values*/strings.xml")):
    if not xml_path.is_file():
        continue
    try:
        namespaces = []
        with xml_path.open("rb") as fp:
            for _, (prefix, uri) in ET.iterparse(fp, events=("start-ns",)):
                namespaces.append((prefix, uri))
        with xml_path.open("rb") as fp:
            tree = ET.parse(fp)
    except (ET.ParseError, OSError) as exc:
        raise SystemExit(f"[오류] strings.xml을 파싱하지 못했습니다 ({xml_path}, {exc}).")

    root = tree.getroot()
    if root.tag != "resources":
        continue

    changed = False
    for elem in root.findall("string"):
        if elem.attrib.get("name") == "app_name":
            for child in list(elem):
                elem.remove(child)
            elem.text = app_name
            changed = True
            updated_nodes += 1

    if changed:
        for prefix, uri in namespaces:
            try:
                ET.register_namespace(prefix, uri)
            except ValueError:
                pass
        buf = io.BytesIO()
        tree.write(buf, encoding="utf-8", xml_declaration=True)
        payload = buf.getvalue()
        if not payload.endswith(b"\n"):
            payload += b"\n"
        xml_path.write_bytes(payload)
        updated_files += 1

if updated_files == 0:
    raise SystemExit(f"[오류] app_name 항목을 포함한 res/values*/strings.xml을 찾지 못했습니다 ({res_dir}).")

print(f"리소스 파일 {updated_files}개의 app_name 항목 {updated_nodes}건을 '{app_name}' 값으로 변경했습니다.")
PY

# 8. 자체 서명 키스토어와 비밀번호 파일 쌍을 원자적으로 검증하거나 생성한다.
HAS_KEYSTORE=0
HAS_KEYPASS=0
if [ -e "$KEYSTORE" ] || [ -L "$KEYSTORE" ]; then
  HAS_KEYSTORE=1
fi
if [ -e "$KEYPASS" ] || [ -L "$KEYPASS" ]; then
  HAS_KEYPASS=1
fi

if [ "$HAS_KEYSTORE" -ne "$HAS_KEYPASS" ]; then
  if [ "$HAS_KEYSTORE" -eq 1 ]; then
    echo "[오류] 서명 키스토어(${KEYSTORE})만 존재하고 비밀번호 파일(${KEYPASS})이 없는 불완전한 상태입니다." >&2
    echo "[안내] 백업해 둔 build/titan-ko.pass 파일을 복구하거나, 새로 서명 키를 만들려면 기존 build/titan-ko.keystore 파일을 직접 삭제한 뒤 다시 실행하세요." >&2
  else
    echo "[오류] 비밀번호 파일(${KEYPASS})만 존재하고 서명 키스토어(${KEYSTORE})가 없는 불완전한 상태입니다." >&2
    echo "[안내] 백업해 둔 build/titan-ko.keystore 파일을 복구하거나, 새로 서명 키를 만들려면 기존 build/titan-ko.pass 파일을 직접 삭제한 뒤 다시 실행하세요." >&2
  fi
  echo "[안내] 기존 파일은 덮어쓰지 않고 중단합니다. 새 키로 재발급하면 서명이 달라져 기존 설치 앱에 덮어쓰기 업데이트를 할 수 없습니다." >&2
  exit 1
elif [ "$HAS_KEYSTORE" -eq 1 ] && [ "$HAS_KEYPASS" -eq 1 ]; then
  if [ ! -f "$KEYSTORE" ] || [ ! -f "$KEYPASS" ] || [ ! -s "$KEYPASS" ] \
    || [ -z "$(tr -d '\r\n' < "$KEYPASS")" ] \
    || ! keytool -list -keystore "$KEYSTORE" -alias titan -storepass:file "$KEYPASS" >/dev/null 2>&1; then
    echo "[오류] 기존 서명 키스토어(${KEYSTORE})와 비밀번호 파일(${KEYPASS}) 쌍의 유효성 검증에 실패했습니다." >&2
    echo "[안내] 백업에서 올바른 두 파일을 복구하거나, 새 서명 키를 생성하려면 두 파일을 모두 삭제한 뒤 다시 실행하세요." >&2
    echo "[안내] 새 키를 생성하면 서명이 달라져 기존 설치 앱에 덮어쓰기 업데이트를 할 수 없습니다." >&2
    exit 1
  fi
  echo "기존 서명 키스토어와 비밀번호 쌍 검증을 통과해 재사용합니다 (${KEYSTORE})."
  echo "[안내] build/titan-ko.keystore와 build/titan-ko.pass 두 파일을 안전한 곳에 함께 백업해 두는 것을 권장합니다."
  echo "[안내] 두 파일을 분실하면 서명 불일치로 기존 설치 앱에 덮어쓰기 업데이트가 불가능합니다."
else
  OLD_UMASK="$(umask)"
  umask 077
  KEYSTORE_TMP_DIR="$(mktemp -d "$ROOT/build/.keystore-tmp.XXXXXX")"
  TMP_PASS="$KEYSTORE_TMP_DIR/titan-ko.pass"
  TMP_KEYSTORE="$KEYSTORE_TMP_DIR/titan-ko.keystore"

  PASS="$(openssl rand -hex 16 2>/dev/null || python3 -c 'import secrets; print(secrets.token_hex(16))')"
  if [ -z "$PASS" ]; then
    echo "[오류] 서명 키스토어용 무작위 비밀번호를 생성하지 못했습니다." >&2
    exit 1
  fi

  printf '%s\n' "$PASS" > "$TMP_PASS"
  chmod 600 "$TMP_PASS"

  keytool -genkeypair \
    -keystore "$TMP_KEYSTORE" \
    -alias titan \
    -keyalg RSA \
    -keysize 4096 \
    -validity 10000 \
    -storepass:file "$TMP_PASS" \
    -keypass:file "$TMP_PASS" \
    -dname "CN=T2EKoreanKeyboard"
  chmod 600 "$TMP_KEYSTORE"

  if ! keytool -list -keystore "$TMP_KEYSTORE" -alias titan -storepass:file "$TMP_PASS" >/dev/null 2>&1; then
    echo "[오류] 새로 생성한 임시 서명 키스토어 검증에 실패했습니다." >&2
    exit 1
  fi

  if ! mv "$TMP_PASS" "$KEYPASS"; then
    echo "[오류] 비밀번호 파일을 최종 경로로 이동하지 못했습니다 (${KEYPASS})." >&2
    exit 1
  fi
  if ! mv "$TMP_KEYSTORE" "$KEYSTORE"; then
    rm -f "$KEYPASS"
    echo "[오류] 서명 키스토어를 최종 경로로 이동하지 못했습니다 (${KEYSTORE}). 먼저 이동된 비밀번호 파일을 정리하고 중단합니다." >&2
    exit 1
  fi

  rm -rf "$KEYSTORE_TMP_DIR"
  KEYSTORE_TMP_DIR=""
  umask "$OLD_UMASK"

  echo "새 자체 서명 키스토어와 비밀번호 쌍을 생성하고 검증했습니다 (build/titan-ko.keystore, build/titan-ko.pass)."
  echo "[안내] build/titan-ko.keystore와 build/titan-ko.pass 두 파일을 안전한 곳에 반드시 함께 백업하세요."
  echo "[안내] 두 파일 중 하나라도 분실하거나 build 디렉터리를 삭제하면 서명 불일치로 기존 설치 앱에 덮어쓰기 업데이트가 불가능합니다."
fi

echo "패치 트리 준비를 완료했습니다 (build/kika-ko, 키스토어 build/titan-ko.keystore)."
