#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Build the two JNI libraries from an unmodified FFmpeg release on Linux x86-64.
set -euo pipefail
module=$(cd "$(dirname "$0")/.." && pwd)
build="$module/build/native"
mkdir -p "$build"
export TMPDIR="$build"
release=ffmpeg-8.1.4
archive=${FFMPEG_ARCHIVE:-"$build/$release.tar.xz"}
digest=8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac
if [[ ! -f "$archive" && -z "${FFMPEG_ARCHIVE:-}" ]]; then
    curl -fsSL "https://ffmpeg.org/releases/$release.tar.xz" -o "$archive.part"
    mv "$archive.part" "$archive"
fi
printf '%s  %s\n' "$digest" "$archive" | sha256sum --check
if [[ ! -f "$build/$release/.extracted" ]]; then
    tar -xf "$archive" -C "$build"
    touch "$build/$release/.extracted"
fi

build_target() (
    local target=$1 library=$2
    local output="$build/libs/$target" work="$build/obj/$target/$library"
    local src="$build/$release"
    local toolchain=() link=() features=() libs=() source
    mkdir -p "$output" "$work"
    cd "$work"
    if [[ $target == host ]]; then
        cc=gcc
        toolchain=(--disable-x86asm)
        link=("-I${JAVA_HOME:?Set JAVA_HOME}/include" "-I$JAVA_HOME/include/linux")
    else
        local ndk=${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Android NDK directory}
        export PATH="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
        case $target in
            arm64-v8a) arch=aarch64; cc=aarch64-linux-android26-clang ;;
            armeabi-v7a) arch=arm; cc=armv7a-linux-androideabi26-clang ;;
            *) echo "Unsupported ABI: $target" >&2; exit 2 ;;
        esac
        toolchain=(--target-os=android --enable-cross-compile --arch="$arch" --cc="$cc" --cxx="$cc++"
                   --ar=llvm-ar --nm=llvm-nm --strip=llvm-strip --ranlib=llvm-ranlib)
        link=(-Wl,-z,max-page-size=16384 -Wl,--no-undefined)
    fi
    if [[ $library == goke ]]; then
        source=decoder.c
        features=(--enable-decoder=hevc)
    else
        source=posters.c
        features=(--enable-decoder=hevc,h264 --enable-avformat --enable-demuxer=mpegts --enable-parser=h264,hevc)
        libs+=(libavformat/libavformat.a)
    fi
    libs+=(libavcodec/libavcodec.a libswscale/libswscale.a libavutil/libavutil.a)
    if [[ ! -f ffbuild/config.mak || "$module/native/build.sh" -nt ffbuild/config.mak ]]; then
        "$src/configure" "${toolchain[@]}" --disable-all --disable-network --disable-autodetect \
            --disable-doc --disable-debug --enable-pic --enable-small --enable-avcodec --enable-avutil \
            --enable-swscale "${features[@]}" --enable-static --extra-cflags="-ffunction-sections -fdata-sections"
    fi
    make -j"${JOBS:-3}" "${libs[@]}"
    local name="lib$library.so"
    "$cc" -std=c11 -O2 -Wall -Wextra -Werror -fPIC -shared -I. -I"$src" "${link[@]}" \
        -o "$output/$name" "$module/native/$source" -Wl,--gc-sections -Wl,--exclude-libs,ALL \
        -Wl,-soname,"$name" "${libs[@]}" -lm -latomic
    if [[ $target != host ]]; then llvm-strip --strip-unneeded "$output/$name"; fi
)

if [[ $# == 0 ]]; then set -- arm64-v8a armeabi-v7a host; fi
for abi in "$@"; do
    case $abi in
        arm64-v8a|armeabi-v7a|host) ;;
        *) echo "Expected arm64-v8a, armeabi-v7a or host" >&2; exit 2 ;;
    esac
    build_target "$abi" goke
    build_target "$abi" posters
done
