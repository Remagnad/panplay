#!/bin/sh
# Build Android/Bionic libdrm development files for the Mesa-Zink component.
set -eu

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/.." && pwd)
. "$HERE/components.env"

API=29
NDK=${ANDROID_NDK_ROOT:-${ANDROID_HOME:-/opt/android-sdk\}/ndk/$AUDIO_NDK_VER\}
WORK=$ROOT/.ci/build/libdrm
OUT=$ROOT/.ci/build/android-deps
LIBDRM_TAG=libdrm-2.4.125

while [ $# -gt 0 ]; do
    case "$1" in
        --api) API=$2; shift 2 ;;
        --ndk) NDK=$2; shift 2 ;;
        --work) WORK=$2; shift 2 ;;
        --out) OUT=$2; shift 2 ;;
        *) echo "unknown argument: $1" >&2; exit 2 ;;
    esac
done

case "$(uname -m)" in
    x86_64) NDK_HOST=linux-x86_64 ;;
    aarch64|arm64) NDK_HOST=linux-aarch64 ;;
    *) echo "unsupported NDK host architecture: $(uname -m)" >&2; exit 1 ;;
esac

NDK_BIN=
for candidate in \
    "$NDK/toolchains/llvm/prebuilt/$NDK_HOST/bin" \
    "$NDK"/*/toolchains/llvm/prebuilt/"$NDK_HOST"/bin; do
    if [ -x "$candidate/aarch64-linux-android$API-clang" ]; then
        NDK_BIN=$candidate
        break
    fi
done
[ -n "$NDK_BIN" ] || {
    echo "NDK API $API toolchain not found under $NDK" >&2
    exit 1
}

command -v meson >/dev/null 2>&1 || { echo "meson is required" >&2; exit 1; }
command -v ninja >/dev/null 2>&1 || { echo "ninja is required" >&2; exit 1; }
command -v git >/dev/null 2>&1 || { echo "git is required" >&2; exit 1; }

SRC=$WORK/libdrm-src
BDIR=$WORK/libdrm-build
mkdir -p "$WORK" "$OUT"

if [ ! -d "$SRC/.git" ]; then
    git clone -q --depth 1 --branch "$LIBDRM_TAG" \
        https://gitlab.freedesktop.org/mesa/drm.git "$SRC"
fi

cat > "$WORK/android-aarch64.ini" <<EOF
[binaries]
c = '$NDK_BIN/aarch64-linux-android$API-clang'
cpp = '$NDK_BIN/aarch64-linux-android$API-clang++'
ar = '$NDK_BIN/llvm-ar'
strip = '$NDK_BIN/llvm-strip'
pkg-config = 'pkg-config'

[properties]
needs_exe_wrapper = true

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'
EOF

rm -rf "$BDIR"
PKG_CONFIG_LIBDIR=/nonexistent PKG_CONFIG_PATH= \
    meson setup "$BDIR" "$SRC" \
        --cross-file "$WORK/android-aarch64.ini" \
        --prefix="$OUT" --libdir=lib \
        -Dbuildtype=release -Ddefault_library=static \
        -Dintel=disabled -Dradeon=disabled -Damdgpu=disabled \
        -Dnouveau=disabled -Dvmwgfx=disabled -Domap=disabled \
        -Dexynos=disabled -Dfreedreno=disabled -Dtegra=disabled \
        -Dvc4=disabled -Detnaviv=disabled -Dcairo-tests=disabled \
        -Dman-pages=disabled -Dvalgrind=disabled -Dtests=false -Dudev=false \
        >"$WORK/meson-setup.log" 2>&1 || {
            tail -n 40 "$WORK/meson-setup.log" >&2
            exit 1
        }

ninja -C "$BDIR" -j"${JOBS:-2\}" install >"$WORK/ninja-install.log" 2>&1 || {
    tail -n 40 "$WORK/ninja-install.log" >&2
    exit 1
}

mkdir -p "$OUT/lib/pkgconfig"
cat > "$OUT/lib/pkgconfig/zlib.pc" <<'EOF'
Name: zlib
Description: zlib from the Android NDK sysroot
Version: 1.3
Libs: -lz
Cflags:
EOF

[ -f "$OUT/lib/pkgconfig/libdrm.pc" ] || {
    echo "libdrm.pc was not installed under $OUT/lib/pkgconfig" >&2
    exit 1
}
[ -f "$OUT/lib/libdrm.a" ] || {
    echo "libdrm.a was not installed under $OUT/lib" >&2
    exit 1
}

echo "OK Android libdrm prefix: $OUT"
