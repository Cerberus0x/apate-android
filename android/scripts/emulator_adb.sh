#!/usr/bin/env bash
set -euo pipefail

adb_path=""
if [[ -n "${APATE_ADB:-}" ]]; then
  adb_path="$APATE_ADB"
elif [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
  adb_path="${ANDROID_SDK_ROOT%/}/platform-tools/adb"
elif [[ -n "${ANDROID_HOME:-}" ]]; then
  adb_path="${ANDROID_HOME%/}/platform-tools/adb"
else
  adb_path="$(command -v adb || true)"
fi

if [[ -z "$adb_path" || ! -x "$adb_path" ]]; then
  printf '%s\n' "Apate emulator wrapper: adb is unavailable" >&2
  exit 2
fi

serials="$("$adb_path" devices | awk '$2 == "device" && $1 ~ /^emulator-[0-9]+$/ { print $1 }')"
count="$(printf '%s\n' "$serials" | sed '/^$/d' | wc -l | tr -d ' ')"
if [[ "$count" != "1" ]]; then
  printf '%s\n' "Apate emulator wrapper requires exactly one online emulator-* device; found $count" >&2
  exit 3
fi

serial="$(printf '%s\n' "$serials" | sed -n '1p')"
exec "$adb_path" -s "$serial" "$@"
