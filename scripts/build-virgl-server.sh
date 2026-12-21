#!/usr/bin/env bash
# Build the Pnixgene VirGL GLES server (virgl_test_server) from vendored sources.
#
# Sources (all tracked in the repository, never only in /tmp):
#   third_party/virglrenderer-src     WLDroid virglrenderer fork + Pnixgene GLES fixes
#   third_party/libepoxy-src          libepoxy 1.5.10
#   third_party/wldroid-src/shims/native/gbm-shim   AHardwareBuffer GBM shim
#   third_party/wldroid-src/shims/native/drm-shim   Android DRM headers
#
# Output:
#   app/src/main/jniLibs/arm64-v8a/libpnix-virgl-server.so
#
# Requirements: Android NDK r30+, meson, ninja, pkg-config.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BUILD_DIR="${PNIX_VIRGL_BUILD_DIR:-$ROOT/build/virgl-server}"
OUT_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
OUT_BIN="$OUT_DIR/libpnix-virgl-server.so"

VIRGL_SRC="$ROOT/third_party/virglrenderer-src"
EPOXY_SRC="$ROOT/third_party/libepoxy-src"
GBM_SRC="$ROOT/third_party/wldroid-src/shims/native/gbm-shim"
DRM_VENDOR_INC="$ROOT/third_party/wldroid-src/shims/native/drm-shim/vendor-include"

if [ "${1:-}" = "--clean" ]; then
  rm -rf "$BUILD_DIR"
  echo "Cleaned $BUILD_DIR"
  exit 0
fi

for tool in meson ninja pkg-config; do
  command -v "$tool" >/dev/null 2>&1 || {
    echo "ERROR: missing build prerequisite '$tool' on PATH" >&2
    exit 2
  }
done

find_ndk() {
  if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -d "$ANDROID_NDK_HOME" ]; then
    echo "$ANDROID_NDK_HOME"; return
  fi
  if [ -n "${ANDROID_NDK:-}" ] && [ -d "$ANDROID_NDK" ]; then
    echo "$ANDROID_NDK"; return
  fi
  local sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
  if [ -d "$sdk/ndk" ]; then
    ls -1 "$sdk/ndk" | sort -V | tail -1 | sed "s#^#$sdk/ndk/#"
    return
  fi
  return 1
}

NDK="$(find_ndk)" || { echo "ERROR: Android NDK not found. Set ANDROID_NDK_HOME." >&2; exit 1; }
HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
HOST_ARCH="$(uname -m)"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/${HOST_OS}-${HOST_ARCH}"
SYSROOT="$TOOLCHAIN/sysroot"
TARGET="aarch64-linux-android29"
CC="$TOOLCHAIN/bin/${TARGET}-clang"
CXX="$TOOLCHAIN/bin/${TARGET}-clang++"
[ -x "$CC" ] || { echo "ERROR: NDK compiler not found at $CC" >&2; exit 1; }
[ -d "$SYSROOT/usr/include" ] || { echo "ERROR: NDK sysroot not found at $SYSROOT" >&2; exit 1; }

for src in "$VIRGL_SRC/meson.build" "$EPOXY_SRC/meson.build" "$GBM_SRC/meson.build"; do
  [ -f "$src" ] || { echo "ERROR: missing vendored source $src" >&2; exit 1; }
done

mkdir -p "$BUILD_DIR/pc"
GBM_INSTALL="$BUILD_DIR/gbm-install"
EPOXY_INSTALL="$BUILD_DIR/epoxy-install"
GBM_BUILD="$BUILD_DIR/gbm-build"
EPOXY_BUILD="$BUILD_DIR/epoxy-build"
VIRGL_BUILD="$BUILD_DIR/virgl-build"

cat > "$BUILD_DIR/cross.ini" <<EOF
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$TOOLCHAIN/bin/llvm-ar'
strip = '$TOOLCHAIN/bin/llvm-strip'
ranlib = '$TOOLCHAIN/bin/llvm-ranlib'
pkgconfig = 'pkg-config'

[built-in options]
c_args = ['-fPIC']
c_link_args = ['-llog', '-landroid', '-lEGL', '-lGLESv2']

[properties]
pkg_config_libdir = ['$GBM_INSTALL/lib/pkgconfig', '$EPOXY_INSTALL/lib/pkgconfig', '$BUILD_DIR/pc']

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
EOF

# Android NDK ships EGL/GLES headers and libs but has no pkg-config files for them.
cat > "$BUILD_DIR/pc/egl.pc" <<EOF
prefix=$SYSROOT/usr
Name: egl
Description: Android EGL
Version: 1.5
Cflags: -I$SYSROOT/usr/include
Libs: -lEGL
EOF
cat > "$BUILD_DIR/pc/gl.pc" <<EOF
prefix=$SYSROOT/usr
Name: gl
Description: Android GLES2
Version: 1.0
Cflags: -I$SYSROOT/usr/include
Libs: -lGLESv2
EOF
cat > "$BUILD_DIR/pc/glesv2.pc" <<EOF
prefix=$SYSROOT/usr
Name: glesv2
Description: Android GLES2
Version: 2.0
Cflags: -I$SYSROOT/usr/include
Libs: -lGLESv2
EOF
cat > "$BUILD_DIR/pc/libdrm.pc" <<EOF
prefix=$BUILD_DIR
Name: libdrm
Description: Android header-only libdrm shim for virglrenderer
Version: 2.4.131
Cflags: -I$SYSROOT/usr/include/drm -I$DRM_VENDOR_INC
Libs:
EOF

export PKG_CONFIG_LIBDIR="$GBM_INSTALL/lib/pkgconfig:$EPOXY_INSTALL/lib/pkgconfig:$BUILD_DIR/pc"
export PKG_CONFIG_PATH="$PKG_CONFIG_LIBDIR"

echo "=== Building gbm-shim ($GBM_SRC)"
rm -rf "$GBM_BUILD" "$GBM_INSTALL"
meson setup "$GBM_BUILD" "$GBM_SRC" \
  --cross-file "$BUILD_DIR/cross.ini" \
  --prefix="$GBM_INSTALL" \
  --default-library=static \
  --buildtype=release \
  --strip \
  -Dtests=false
meson install -C "$GBM_BUILD"

echo "=== Building libepoxy ($EPOXY_SRC)"
rm -rf "$EPOXY_BUILD" "$EPOXY_INSTALL"
meson setup "$EPOXY_BUILD" "$EPOXY_SRC" \
  --cross-file "$BUILD_DIR/cross.ini" \
  --prefix="$EPOXY_INSTALL" \
  --default-library=static \
  --buildtype=release \
  --strip \
  -Degl=yes -Dglx=no -Dx11=false -Dtests=false -Ddocs=false
meson compile -C "$EPOXY_BUILD"
meson install -C "$EPOXY_BUILD"

echo "=== Building virglrenderer ($VIRGL_SRC)"
rm -rf "$VIRGL_BUILD"
meson setup "$VIRGL_BUILD" "$VIRGL_SRC" \
  --cross-file "$BUILD_DIR/cross.ini" \
  --prefix="$BUILD_DIR/virgl-install" \
  --default-library=static \
  --buildtype=release \
  --strip \
  -Dplatforms=egl \
  -Dminigbm_allocation=true \
  -Dtests=false \
  -Dvenus=false \
  -Drender-server=false
meson compile -C "$VIRGL_BUILD" vtest/virgl_test_server

mkdir -p "$OUT_DIR"
install -m 755 "$VIRGL_BUILD/vtest/virgl_test_server" "$OUT_BIN"
echo "Installed $OUT_BIN"
ls -lh "$OUT_BIN"
