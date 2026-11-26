#!/usr/bin/env bash
# 3단계: 서명된 한국어판 APK를 기기에 설치하고 기본 입력기로 등록·선택한다.
set -euo pipefail
source "$(dirname "$0")/common.sh"
cd "$ROOT"

APK="$ROOT/dist/kika-ko.apk"
IME="${PKG_KO}/com.iqqijni.bbkeyboard.keyboard_service.view.HDKeyboardService"

[ -f "$APK" ] || { echo "오류: dist/kika-ko.apk가 없습니다. 먼저 scripts/build.sh를 실행하세요." >&2; exit 1; }

HOST_APK="$(adb_host_path "$APK")"

# ADB 설치 명령의 출력과 종료 상태를 함께 검사해 실패 시 안전하게 분기한다.
run_adb_install() {
  local output=""
  local status=0
  if output="$("$ADB" install "$@" 2>&1)"; then
    if grep -Eqi -- '(^|[[:space:]])Failure[[:space:]]*\[|INSTALL_(PARSE_)?FAILED_' <<< "$output"; then
      status=1
    fi
  else
    status=$?
  fi
  INSTALL_OUTPUT="$output"
  return "$status"
}

# ADB 설치 실패 출력이 기존 앱과의 서명 충돌인지 대소문자 무시로 판별한다.
is_signature_conflict() {
  local output="$1"
  grep -Eqi -- 'INSTALL_FAILED_UPDATE_INCOMPATIBLE|INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES|signatures do not match|signature mismatch' <<< "$output"
}

INSTALL_OUTPUT=""
if run_adb_install -r --no-incremental "$HOST_APK"; then
  if [ -n "$INSTALL_OUTPUT" ]; then
    printf '%s\n' "$INSTALL_OUTPUT"
  fi
  echo "기존 앱 데이터를 유지한 채 덮어쓰기 설치를 완료했습니다."
else
  if [ -n "$INSTALL_OUTPUT" ]; then
    printf '%s\n' "$INSTALL_OUTPUT" >&2
  fi

  if ! is_signature_conflict "$INSTALL_OUTPUT"; then
    echo "오류: 서명 충돌 외의 원인으로 APK 설치에 실패했습니다. 기존 복제 앱(${PKG_KO})은 삭제하지 않고 중단합니다." >&2
    exit 1
  fi

  echo "경고: 기존 복제 앱(${PKG_KO})과 새 APK의 서명이 달라 덮어쓰기 설치가 불가능합니다." >&2
  echo "계속 진행하면 기존 복제 앱(${PKG_KO})을 제거하고 재설치하므로 기존 앱의 설정과 사용자 데이터가 삭제됩니다." >&2

  if [ ! -t 0 ]; then
    echo "오류: 대화형 터미널이 아니므로 기존 복제 앱(${PKG_KO})을 자동으로 삭제하지 않고 설치를 중단합니다." >&2
    echo "기존 데이터 삭제를 감수하고 재설치하려면 대화형 터미널에서 scripts/install.sh를 다시 실행하세요." >&2
    exit 1
  fi

  echo "기존 복제 앱(${PKG_KO})을 제거하고 재설치하려면 y를 입력하세요 [y/N]." >&2
  printf '> ' >&2
  CONFIRM=""
  if ! read -r CONFIRM; then
    printf '\n' >&2
    CONFIRM=""
  fi
  CONFIRM="${CONFIRM%$'\r'}"

  case "$CONFIRM" in
    y|Y)
      echo "기존 복제 앱(${PKG_KO})을 제거한 뒤 재설치를 진행합니다."
      if ! "$ADB" uninstall "$PKG_KO"; then
        echo "오류: 기존 복제 앱(${PKG_KO}) 제거에 실패했습니다." >&2
        exit 1
      fi
      if run_adb_install --no-incremental "$HOST_APK"; then
        if [ -n "$INSTALL_OUTPUT" ]; then
          printf '%s\n' "$INSTALL_OUTPUT"
        fi
        echo "기존 복제 앱(${PKG_KO})을 제거하고 재설치를 완료했습니다."
      else
        if [ -n "$INSTALL_OUTPUT" ]; then
          printf '%s\n' "$INSTALL_OUTPUT" >&2
        fi
        echo "오류: 기존 복제 앱(${PKG_KO}) 제거 후 재설치에 실패했습니다." >&2
        exit 1
      fi
      ;;
    *)
      echo "설치를 취소했습니다. 기존 복제 앱(${PKG_KO})과 데이터는 유지됩니다." >&2
      exit 1
      ;;
  esac
fi

# 초기 구동 레이스 방지: 설정 액티비티를 한 번 띄운 뒤 입력기를 활성화하고 선택한다.
"$ADB" shell am start -n "${PKG_KO}/com.iqqijni.bbkeyboard.imesettings.ImeMainSettingsActivity" >/dev/null 2>&1 || true
sleep 5
"$ADB" shell pm grant "$PKG_KO" android.permission.POST_NOTIFICATIONS || echo "[경고] 알림 권한을 주지 못해 한/영 전환 토스트가 안 보일 수 있습니다." >&2
"$ADB" shell ime enable "$IME" >/dev/null
"$ADB" shell ime set "$IME"

cat <<'EOF'

설치 및 입력기 선택이 끝났습니다.
- Alt+Space로 한글과 영문(EN)을 전환합니다(토스트로 현재 모드 표시).
- Ctrl+Space로 화면 키보드를 켜고 끌 수 있습니다.
- 자음·모음 키를 길게 누르면 쌍자음(ㅃㅉㄸㄲㅆ) 및 ㅒ·ㅖ로 바뀝니다.
- 기기를 재부팅하면 펌웨어 설정 때문에 기본 Kika로 돌아가므로 설정에서 "Kika 한글"을 다시 선택하세요.
EOF
