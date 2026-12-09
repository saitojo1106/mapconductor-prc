#!/usr/bin/env bash
# エミュレータのスクリーンショット / 画面録画を取得するスクリプト。
#
# 使い方:
#   ./scripts/capture_emulator.sh screenshot [name]
#       スクリーンショットを screenshots/<name>.png に保存する。
#       name を省略すると日時スタンプ名になる。".png" は自動で除かれる。
#       例: ./scripts/capture_emulator.sh screenshot step5-catalog
#
#   ./scripts/capture_emulator.sh record [name] [seconds]
#       画面を MP4 録画して screenshots/<name>.mp4 に保存する。
#       seconds は録画時間（秒、既定 10）。".mp4" は自動で除かれる。
#       例: ./scripts/capture_emulator.sh record camera-pan 15
#
#   ./scripts/capture_emulator.sh help
#       この使い方を表示する。
#
# 前提:
#   - adb が PATH にあること
#   - エミュレータ（または実機）が adb devices に接続されていること
#   - 複数デバイスが繋がっている場合は ADB_SERIAL 環境変数で指定する。
#       例: ADB_SERIAL=emulator-5554 ./scripts/capture_emulator.sh screenshot
#
# 出力先はいずれもリポジトリ直下の screenshots/（なければ自動作成）。

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
OUT_DIR="${REPO_ROOT}/screenshots"

usage() {
    sed -n '2,24p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

fail() {
    echo "error: $*" >&2
    exit 1
}

command -v adb >/dev/null 2>&1 || fail "adb が見つかりません。Android SDK の platform-tools に PATH を通してください。"

# ADB_SERIAL があれば対象デバイスを固定する
ADB=(adb)
if [[ -n "${ADB_SERIAL:-}" ]]; then
    ADB=(adb -s "${ADB_SERIAL}")
fi

ensure_device() {
    local state
    state="$("${ADB[@]}" get-state 2>/dev/null || true)"
    [[ "${state}" == "device" ]] || fail "接続中のデバイスがありません。エミュレータを起動して 'adb devices' で確認してください。"
}

timestamp() {
    date +%Y%m%d-%H%M%S
}

# 拡張子を除き、空ならタイムスタンプを使う
base_name() {
    local name="${1:-}"
    name="${name%.png}"
    name="${name%.mp4}"
    if [[ -z "${name}" ]]; then
        name="$(timestamp)"
    fi
    printf '%s' "${name}"
}

screenshot() {
    local name out
    name="$(base_name "${1:-}")"
    out="${OUT_DIR}/${name}.png"
    ensure_device
    mkdir -p "${OUT_DIR}"
    "${ADB[@]}" exec-out screencap -p > "${out}"
    echo "saved: ${out}"
}

record() {
    local name seconds remote out
    name="$(base_name "${1:-}")"
    seconds="${2:-10}"
    [[ "${seconds}" =~ ^[0-9]+$ ]] || fail "録画時間は数値（秒）で指定してください: ${seconds}"
    remote="/sdcard/screenrecord-${name}.mp4"
    out="${OUT_DIR}/${name}.mp4"
    ensure_device
    mkdir -p "${OUT_DIR}"
    echo "recording for ${seconds}s ..."
    "${ADB[@]}" shell screenrecord --time-limit "${seconds}" "${remote}"
    "${ADB[@]}" pull "${remote}" "${out}" >/dev/null
    "${ADB[@]}" shell rm -f "${remote}" >/dev/null 2>&1 || true
    echo "saved: ${out}"
}

case "${1:-screenshot}" in
    screenshot | shot | snap)
        shift || true
        screenshot "${1:-}"
        ;;
    record | video)
        shift || true
        record "${1:-}" "${2:-10}"
        ;;
    help | -h | --help)
        usage
        ;;
    *)
        echo "unknown command: $1" >&2
        usage >&2
        exit 1
        ;;
esac
