#!/usr/bin/env bash
# server.sh <out-dir>: cross-compiles the Rabbit Ears server at the version in
# server-version, web client embedded, for arm64-v8a into
# <out-dir>/librabbitears.so. The source is a shallow clone of
# that tag under build/, or RABBIT_EARS_SERVER_SRC when set. ANDROID_NDK_HOME
# names the NDK.
#
# Android runs an app's executables only from its native library folder, and
# only under a lib*.so name. cgo is required: without it Go's resolver cannot
# reach DNS on Android (golang/go#10714). There is no x86_64 build: there,
# Android's seccomp filter kills the server at the lstat its SQLite calls.
set -euo pipefail
cd "$(dirname "$0")/.."

out="${1:?usage: server.sh <out-dir>}"
: "${ANDROID_NDK_HOME:?ANDROID_NDK_HOME must name the NDK (make deps installs it)}"
# The app's minSdk: the NDK links against no newer API than the device has.
api=30

version="$(tr -d '[:space:]' < server-version)"
[ -n "$version" ] || { echo "error: server-version is empty" >&2; exit 1; }

if [ -n "${RABBIT_EARS_SERVER_SRC:-}" ]; then
    src="$(cd "$RABBIT_EARS_SERVER_SRC" && pwd)"
else
    src="build/server-$version"
    # A clone that failed midway has no server/ and is made again.
    if [ ! -d "$src/server" ]; then
        rm -rf "$src"
        git -c advice.detachedHead=false clone --quiet --depth 1 --branch "v$version" \
            https://github.com/rabbitears-media/server.git "$src"
    fi
    src="$(cd "$src" && pwd)"
fi

host="$(uname -s | tr '[:upper:]' '[:lower:]')-x86_64"
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin"
[ -d "$bin" ] || { echo "error: no NDK toolchain at $bin" >&2; exit 1; }

# The server's own build makes the web client and the credits it embeds.
make --no-print-directory -C "$src/server" build

mkdir -p "$out"
out="$(cd "$out" && pwd)"
(cd "$src/server" && CGO_ENABLED=1 GOOS=android GOARCH=arm64 CC="$bin/aarch64-linux-android$api-clang" \
    go build -trimpath -ldflags='-s -w' -o "$out/librabbitears.so" ./cmd/rabbit-ears)
echo "$out/librabbitears.so"
