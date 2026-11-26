#!/usr/bin/env bash
# 로컬 빌드·패치·설치 스크립트가 공유하는 JDK, 도구 캐시, ADB 경로 변환 유틸리티를 제공한다.

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS_DIR="$ROOT/build/tools"
APKTOOL_VERSION="2.12.1"
APKTOOL_JAR="$TOOLS_DIR/apktool_${APKTOOL_VERSION}.jar"
APKTOOL_URL="https://github.com/iBotPeaches/Apktool/releases/download/v${APKTOOL_VERSION}/apktool_${APKTOOL_VERSION}.jar"
BUILD_TOOLS_DIR="$TOOLS_DIR/build-tools-r34"
BUILD_TOOLS_URL="https://dl.google.com/android/repository/build-tools_r34-linux.zip"

PKG_STOCK="com.iqqijni.bbkeyboard"
PKG_KO="com.iqqijni.bbkeyboardko"
EXPECTED_VER_CODE="167"
ADB="${ADB:-adb}"

setup_java() {
  if ! command -v mise >/dev/null 2>&1 && [ -x "$HOME/.local/bin/mise" ]; then
    export PATH="$HOME/.local/bin:$PATH"
  fi
  if command -v mise >/dev/null 2>&1; then
    eval "$(mise env -s bash)"
  fi
  if ! command -v java >/dev/null 2>&1 || ! command -v javac >/dev/null 2>&1; then
    echo "[오류] java/javac를 찾을 수 없습니다. JDK 17(mise 포함)을 설치한 뒤 다시 실행하세요." >&2
    exit 1
  fi
}

is_windows_adb() {
  case "$ADB" in
    *.[eE][xX][eE]) return 0 ;;
  esac
  local resolved target
  resolved="$(command -v "$ADB" 2>/dev/null || true)"
  case "$resolved" in
    *.[eE][xX][eE]) return 0 ;;
  esac
  if [ -n "$resolved" ] && { [ -e "$resolved" ] || [ -L "$resolved" ]; }; then
    target="$(readlink -f -- "$resolved" 2>/dev/null || true)"
  elif [ -L "$ADB" ]; then
    target="$(readlink -f -- "$ADB" 2>/dev/null || true)"
  else
    target=""
  fi
  case "$target" in
    *.[eE][xX][eE]) return 0 ;;
  esac
  return 1
}

adb_host_path() {
  local p="$1"
  if is_windows_adb; then
    if ! command -v wslpath >/dev/null 2>&1; then
      echo "[오류] Windows adb.exe를 사용 중이지만 wslpath를 찾을 수 없습니다." >&2
      exit 1
    fi
    wslpath -w "$p"
  else
    printf '%s\n' "$p"
  fi
}

ensure_apktool() {
  mkdir -p "$TOOLS_DIR"
  if [ -f "$APKTOOL_JAR" ]; then
    return 0
  fi
  echo "apktool ${APKTOOL_VERSION} 파일을 내려받는 중입니다 (${APKTOOL_JAR})."
  local tmp="${APKTOOL_JAR}.tmp"
  rm -f "$tmp"
  curl -fsSL -o "$tmp" "$APKTOOL_URL"
  mv "$tmp" "$APKTOOL_JAR"
}

ensure_build_tools() {
  mkdir -p "$TOOLS_DIR"
  if [ -f "$BUILD_TOOLS_DIR/lib/d8.jar" ] \
    && [ -x "$BUILD_TOOLS_DIR/zipalign" ] \
    && [ -x "$BUILD_TOOLS_DIR/apksigner" ]; then
    return 0
  fi
  echo "Android build-tools r34를 내려받는 중입니다 (${BUILD_TOOLS_DIR})."
  local tmp_zip="$TOOLS_DIR/build-tools_r34-linux.zip.tmp"
  local tmp_dir="$TOOLS_DIR/build-tools-r34.tmp"
  rm -rf "$tmp_zip" "$tmp_dir" "$BUILD_TOOLS_DIR"
  curl -fsSL -o "$tmp_zip" "$BUILD_TOOLS_URL"
  mkdir -p "$tmp_dir"
  python3 - "$tmp_zip" "$tmp_dir" <<'PY'
import os
import sys
import zipfile

zip_path, out_dir = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(zip_path, "r") as zf:
    for info in zf.infolist():
        target = zf.extract(info, out_dir)
        mode = (info.external_attr >> 16) & 0o777
        if mode and not info.is_dir():
            os.chmod(target, mode)
PY
  if [ -d "$tmp_dir/android-14" ]; then
    mv "$tmp_dir/android-14" "$BUILD_TOOLS_DIR"
  else
    local first_dir
    first_dir="$(find "$tmp_dir" -mindepth 1 -maxdepth 1 -type d | head -1)"
    [ -n "$first_dir" ] || { echo "[오류] build-tools 압축 해제 구조를 확인할 수 없습니다." >&2; exit 1; }
    mv "$first_dir" "$BUILD_TOOLS_DIR"
  fi
  rm -rf "$tmp_zip" "$tmp_dir"
  chmod +x "$BUILD_TOOLS_DIR/zipalign" "$BUILD_TOOLS_DIR/apksigner"
  [ -f "$BUILD_TOOLS_DIR/d8" ] && chmod +x "$BUILD_TOOLS_DIR/d8" || true
}
