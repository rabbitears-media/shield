#!/usr/bin/env bash
# ffmpeg.sh <abi> <out-dir>: cross-compiles FFmpeg's ffmpeg and ffprobe for
# one Android ABI (arm64-v8a, armeabi-v7a or x86_64) into
# <out-dir>/libffmpeg.so and <out-dir>/libffprobe.so, with libx264, libx265
# (10-bit, for the server's Main 10 HEVC) and the MediaCodec decoders and
# encoders. Sources, builds and downloads live under FFMPEG_WORK (default
# build/ffmpeg). ANDROID_NDK_HOME names the NDK; the host needs curl, git,
# make, cmake, pkg-config, and nasm for x86_64. Relative paths are from the
# repo.
#
# The outputs are PIE executables named lib*.so: Android runs an app's
# executables only from its native library folder, and only under that name.
# They depend only on libraries every Android 11 device has.
set -euo pipefail
cd "$(dirname "$0")/.."

ffmpeg_version=9.1
ffmpeg_sha256=1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433
# The head of x264's stable branch.
x264_commit=b35605ace3ddf7c1a5d67a2eb553f034aef41d55
x265_version=4.2
x265_sha256=40b1ea0453e0309f0eba934e0ddf533f8f6295966679e8894e8f1c1c8d5e1210
# The app's minSdk: the NDK links against no newer API than the device has.
api=30
# Libraries the executables may load: all are on every Android device.
system_libs=" libc.so libm.so libdl.so liblog.so libz.so libandroid.so libmediandk.so "

die() { echo "error: $*" >&2; exit 1; }

[ $# -eq 2 ] || die "usage: ffmpeg.sh <arm64-v8a|armeabi-v7a|x86_64> <out-dir>"
abi=$1
out=$2
case "$abi" in
    arm64-v8a) triple=aarch64-linux-android arch=aarch64 ;;
    armeabi-v7a) triple=armv7a-linux-androideabi arch=arm ;;
    x86_64) triple=x86_64-linux-android arch=x86_64 ;;
    *) die "unsupported ABI $abi (arm64-v8a, armeabi-v7a or x86_64)" ;;
esac
[ -n "${ANDROID_NDK_HOME:-}" ] || die "ANDROID_NDK_HOME must name the NDK"

case "$(uname -s)" in
    Darwin) host=darwin-x86_64 jobs=$(sysctl -n hw.ncpu) ;;
    Linux) host=linux-x86_64 jobs=$(nproc) ;;
    *) die "unsupported host $(uname -s)" ;;
esac
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin"
[ -x "$bin/$triple$api-clang" ] || die "no NDK toolchain for $triple$api at $bin"

tools=(curl git cmake pkg-config)
[ "$arch" != x86_64 ] || tools+=(nasm)
for tool in "${tools[@]}"; do
    command -v "$tool" >/dev/null || die "$tool is required"
done
# FFmpeg needs GNU make; macOS's own is too old for some releases.
make=$(command -v gmake || command -v make) || die "GNU make is required"

work="${FFMPEG_WORK:-build/ffmpeg}"
mkdir -p "$work/downloads" "$out"
work="$(cd "$work" && pwd)"
out="$(cd "$out" && pwd)"
dl="$work/downloads"
src="$work/$abi/src"
prefix="$work/$abi/prefix"
rm -rf "${work:?}/$abi"
mkdir -p "$src" "$prefix"

sha256() {
    if command -v sha256sum >/dev/null; then
        sha256sum "$1" | cut -d' ' -f1
    else
        shasum -a 256 "$1" | cut -d' ' -f1
    fi
}

# fetch <url> <sha256> <file>: downloads url into the cache once, then
# unpacks the verified archive into src.
fetch() {
    local file="$dl/$3"
    if [ ! -f "$file" ]; then
        curl --fail --silent --show-error --location --retry 3 --max-time 600 \
            --output "$file.$$" "$1"
        mv "$file.$$" "$file"
    fi
    if [ "$(sha256 "$file")" != "$2" ]; then
        rm -f "$file"
        die "$3 does not match its pinned SHA-256"
    fi
    tar -xf "$file" -C "$src"
}

fetch "https://ffmpeg.org/releases/ffmpeg-$ffmpeg_version.tar.xz" "$ffmpeg_sha256" \
    "ffmpeg-$ffmpeg_version.tar.xz"

# GitLab's on-the-fly archives are not byte-stable, so x264 comes from git at
# its pinned commit. The cache keeps an archive of that checkout, the source
# the release offers; once there it is used as is, since only this script
# writes it.
x264_archive="$dl/x264-$x264_commit.tar.gz"
if [ ! -f "$x264_archive" ]; then
    x264_url=https://code.videolan.org/videolan/x264.git
    x264_git="$work/$abi/x264-git"
    git init --quiet "$x264_git"
    if git -C "$x264_git" fetch --quiet --depth 1 "$x264_url" "$x264_commit"; then
        git -C "$x264_git" checkout --quiet FETCH_HEAD
    else
        # The server refuses to fetch a commit by its hash.
        rm -rf "$x264_git"
        git clone --quiet --no-checkout "$x264_url" "$x264_git"
        git -C "$x264_git" checkout --quiet "$x264_commit"
    fi
    [ "$(git -C "$x264_git" rev-parse HEAD)" = "$x264_commit" ] ||
        die "x264's checkout is not at its pinned commit"
    git -C "$x264_git" archive --format=tar.gz --prefix="x264-$x264_commit/" \
        --output="$x264_archive.$$" HEAD
    mv "$x264_archive.$$" "$x264_archive"
fi
tar -xf "$x264_archive" -C "$src"

fetch "https://download.videolan.org/pub/videolan/x265/x265_$x265_version.tar.gz" "$x265_sha256" \
    "x265_$x265_version.tar.gz"

cc="$bin/$triple$api-clang"

(
    cd "$src/x264-$x264_commit"
    CC="$cc" ./configure --host="$triple" --cross-prefix="$bin/llvm-" --prefix="$prefix" \
        --enable-static --enable-pic --disable-cli --disable-opencl
    "$make" -j"$jobs" install-lib-static
)

# x265 assembles its AArch64 sources with the bare clang++ and none of
# CMake's target flags, so the target comes in through ASM_FLAGS.
x265_flags=()
[ "$arch" != aarch64 ] || x265_flags+=(-DASM_FLAGS="--target=$triple$api")
# x265's 32-bit Arm assembly is 8-bit only.
[ "$arch" != arm ] || x265_flags+=(-DENABLE_ASSEMBLY=OFF)
# Without run-time feature detection on Android, x265 would build its
# DotProd, I8MM and SVE paths unconditionally; the Shield's Cortex-A57 has
# none of them.
cmake -S "$src/x265_$x265_version/source" -B "$src/x265-build" -G "Unix Makefiles" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM="android-$api" -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$prefix" \
    -DENABLE_SHARED=OFF -DENABLE_CLI=OFF -DENABLE_PIC=ON -DENABLE_LIBNUMA=OFF \
    -DHIGH_BIT_DEPTH=ON -DENABLE_NEON_DOTPROD=OFF ${x265_flags[@]+"${x265_flags[@]}"}
"$make" -C "$src/x265-build" -j"$jobs" install
# x265.pc names the NDK's implicit C++ libraries in a form that does not
# link; ffmpeg, a C program, needs the static C++ runtime spelled out.
sed -i.orig 's/^Libs.private:.*/Libs.private: -lc++_static -lc++abi -lm -ldl/' \
    "$prefix/lib/pkgconfig/x265.pc"

# Only the libraries built here, never the host's.
export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig"
unset PKG_CONFIG_PATH
(
    cd "$src/ffmpeg-$ffmpeg_version"
    # Tools by name, so the configuration ffmpeg -version prints holds no
    # host paths.
    PATH="$bin:$PATH"
    # MediaCodec requires JNI at configure time; with no Java VM in the
    # process, as for a command-line ffmpeg, the codecs use the NDK's
    # AMediaCodec instead.
    ./configure \
        --target-os=android --arch="$arch" --enable-cross-compile \
        --cc="$triple$api-clang" --cxx="$triple$api-clang++" --ar=llvm-ar --nm=llvm-nm \
        --ranlib=llvm-ranlib --strip=llvm-strip \
        --pkg-config=pkg-config --pkg-config-flags=--static \
        --enable-pic --disable-autodetect --enable-zlib --enable-iconv \
        --enable-gpl --enable-libx264 --enable-libx265 \
        --enable-jni --enable-mediacodec \
        --disable-indevs --enable-indev=lavfi --disable-outdevs \
        --disable-doc --disable-ffplay --disable-debug
    "$make" -j"$jobs"
    for c in LIBX264_ENCODER LIBX265_ENCODER H264_MEDIACODEC_DECODER H264_MEDIACODEC_ENCODER \
        HEVC_MEDIACODEC_DECODER HEVC_MEDIACODEC_ENCODER; do
        grep -q "^#define CONFIG_$c 1" config_components.h || die "the build lacks $c"
    done
    for p in ffmpeg ffprobe; do
        "$bin/llvm-strip" --strip-all -o "$out/lib$p.so" "$p"
    done
)

for p in ffmpeg ffprobe; do
    for lib in $("$bin/llvm-readelf" --dynamic "$out/lib$p.so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p'); do
        case "$system_libs" in
            *" $lib "*) ;;
            *) die "lib$p.so needs $lib, which Android does not provide" ;;
        esac
    done
    echo "$out/lib$p.so"
done
