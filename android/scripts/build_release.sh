#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

export APATE_RELEASE_STORE_FILE="${APATE_RELEASE_STORE_FILE:-${HOME}/.android-keys/apate-release.jks}"
export APATE_RELEASE_KEY_ALIAS="${APATE_RELEASE_KEY_ALIAS:-apate-release}"

if [[ ! -f "${APATE_RELEASE_STORE_FILE}" ]]; then
    printf 'Release keystore not found: %s\n' "${APATE_RELEASE_STORE_FILE}" >&2
    exit 2
fi

cleanup() {
    unset APATE_RELEASE_STORE_PASSWORD APATE_RELEASE_KEY_PASSWORD
}
trap cleanup EXIT INT TERM

if [[ -z "${APATE_RELEASE_STORE_PASSWORD:-}" ]]; then
    IFS= read -r -s -p "Keystore password: " APATE_RELEASE_STORE_PASSWORD
    printf '\n'
    export APATE_RELEASE_STORE_PASSWORD
fi

if [[ -z "${APATE_RELEASE_KEY_PASSWORD:-}" ]]; then
    IFS= read -r -s -p "Key password: " APATE_RELEASE_KEY_PASSWORD
    printf '\n'
    export APATE_RELEASE_KEY_PASSWORD
fi

if [[ -z "${APATE_RELEASE_STORE_PASSWORD}" || -z "${APATE_RELEASE_KEY_PASSWORD}" ]]; then
    printf 'Release passwords must not be empty.\n' >&2
    exit 2
fi

cd "${PROJECT_DIR}"
./gradlew --no-daemon \
    clean \
    :app:testDebugUnitTest \
    :app:lintDebug \
    :app:assembleRelease \
    :app:bundleRelease

printf 'Release APK: %s\n' "${PROJECT_DIR}/app/build/outputs/apk/release/app-release.apk"
printf 'Release AAB: %s\n' "${PROJECT_DIR}/app/build/outputs/bundle/release/app-release.aab"

