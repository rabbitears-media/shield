#!/usr/bin/env bash
# release.sh <tag>: builds the release APK, signed with the upload key, into
# build/rabbit-ears-shield-<tag>.apk. The key is ANDROID_UPLOAD_KEYSTORE, a
# base64 PKCS12 keystore holding the alias "upload", and
# ANDROID_UPLOAD_KEYSTORE_PASSWORD; without them it warns, builds nothing and
# succeeds, so a repository without the secrets releases nothing.
set -euo pipefail
cd "$(dirname "$0")/.."
tag="${1:?usage: release.sh <tag>}"

if [ -z "${ANDROID_UPLOAD_KEYSTORE:-}" ] || [ -z "${ANDROID_UPLOAD_KEYSTORE_PASSWORD:-}" ]; then
    echo "::warning::ANDROID_UPLOAD_KEYSTORE or ANDROID_UPLOAD_KEYSTORE_PASSWORD is not set; no APK is built"
    exit 0
fi
keystore="$(mktemp)"
trap 'rm -f "$keystore"' EXIT
base64 --decode <<< "$ANDROID_UPLOAD_KEYSTORE" > "$keystore"
ANDROID_UPLOAD_KEYSTORE_FILE="$keystore" ./gradlew --quiet :app:assembleRelease
mkdir -p build
cp app/build/outputs/apk/release/app-release.apk "build/rabbit-ears-shield-$tag.apk"
"$ANDROID_BUILD_TOOLS/apksigner" verify "build/rabbit-ears-shield-$tag.apk"
echo "build/rabbit-ears-shield-$tag.apk"
