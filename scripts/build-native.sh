#!/usr/bin/env bash
# Build PnixRoot (enhanced PRoot fork) + loader and the XWayland launcher helper for Android.
#
# Outputs (extracted by Android because packaging.jniLibs.useLegacyPackaging = true):
#   app/src/main/jniLibs/arm64-v8a/libpnix-proot.so
#   app/src/main/jniLibs/arm64-v8a/libpnix-loader.so
#   app/src/main/jniLibs/arm64-v8a/libpnix-xwayland.so
#   app/src/main/jniLibs/arm64-v8a/libtermux.so
#   app/src/main/jniLibs/x86_64/libpnix-proot.so
#   app/src/main/jniLibs/x86_64/libpnix-loader.so
#   app/src/main/jniLibs/x86_64/libpnix-xwayland.so
#   app/src/main/jniLibs/x86_64/libtermux.so
#
# Requirements: Android NDK r26+ (r30 tested), curl, tar, rsync, autoconf-free talloc waf build.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BUILD_DIR="${PNIX_NATIVE_BUILD_DIR:-${TMPDIR:-/tmp}/pnixgene-native-build}"
TALLOC_VERSION="2.4.3"
TALLOC_URL="https://www.samba.org/ftp/talloc/talloc-${TALLOC_VERSION}.tar.gz"
TALLOC_TARBALL="$BUILD_DIR/talloc-${TALLOC_VERSION}.tar.gz"
API_LEVEL="29"
OUT_DIR="$ROOT/app/src/main/jniLibs"

if [ "${1:-}" = "--clean" ]; then
  rm -rf "$BUILD_DIR"
  echo "Cleaned $BUILD_DIR"
  exit 0
fi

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
[ -d "$TOOLCHAIN" ] || { echo "ERROR: NDK toolchain not found at $TOOLCHAIN" >&2; exit 1; }

mkdir -p "$BUILD_DIR"
if [ ! -f "$TALLOC_TARBALL" ]; then
  echo "=== Downloading talloc ${TALLOC_VERSION}"
  curl -fsSL -o "$TALLOC_TARBALL" "$TALLOC_URL"
fi

CROSS_ANSWERS="$BUILD_DIR/talloc-cross-answers.txt"
cat > "$CROSS_ANSWERS" <<'EOF'
Checking uname sysname type: "Linux"
Checking uname machine type: "dontcare"
Checking uname release type: "dontcare"
Checking uname version type: "dontcare"
Checking simple C program: OK
building library support: OK
Checking for large file support: OK
Checking for -D_FILE_OFFSET_BITS=64: OK
Checking for WORDS_BIGENDIAN: OK
Checking for C99 vsnprintf: OK
Checking for HAVE_SECURE_MKSTEMP: OK
rpath library support: OK
-Wl,--version-script support: FAIL
Checking correct behavior of strtoll: OK
Checking correct behavior of strptime: OK
Checking for HAVE_IFACE_GETIFADDRS: OK
Checking for HAVE_IFACE_IFCONF: OK
Checking for HAVE_IFACE_IFREQ: OK
Checking getconf LFS_CFLAGS: OK
Checking for large file support without additional flags: OK
Checking for working strptime: OK
Checking for HAVE_SHARED_MMAP: OK
Checking for HAVE_MREMAP: OK
Checking for HAVE_INCOHERENT_MMAP: OK
Checking getconf large file support flags work: OK
EOF

build_talloc_static() {
  local arch="$1" target="$2"
  local prefix="$BUILD_DIR/talloc-static-$arch"
  if [ -f "$prefix/lib/libtalloc.a" ] && [ -f "$prefix/lib/pkgconfig/talloc.pc" ]; then
    echo "=== talloc static ($arch) cached"
    return
  fi
  echo "=== Building talloc static ($arch)"
  local src="$BUILD_DIR/talloc-src-$arch"
  rm -rf "$src" "$prefix"
  mkdir -p "$src" "$prefix/lib/pkgconfig" "$prefix/include"
  tar -xzf "$TALLOC_TARBALL" -C "$src" --strip-components=1
  (
    cd "$src"
    ./configure \
      --prefix="$BUILD_DIR/talloc-install-$arch" \
      --disable-rpath --disable-python --cross-compile \
      --cross-answers="$CROSS_ANSWERS" \
      CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="-fPIC" LDFLAGS="" \
      >"$BUILD_DIR/talloc-$arch-configure.log" 2>&1
    make -j"$(nproc)" >"$BUILD_DIR/talloc-$arch-make.log" 2>&1
    ( cd bin/default && "$AR" rcu "$prefix/lib/libtalloc.a" talloc*.o )
  )
  cp "$BUILD_DIR/talloc-install-$arch/include/talloc.h" "$prefix/include/talloc.h"
  cat > "$prefix/lib/pkgconfig/talloc.pc" <<EOF
prefix=$prefix
exec_prefix=\${prefix}
libdir=\${prefix}/lib
includedir=\${prefix}/include

Name: talloc
Description: A hierarchical pool based memory system with destructors
Version: ${TALLOC_VERSION}
Libs:  -L\${libdir} -ltalloc
Cflags: -I\${includedir}
EOF
}

for pair in "arm64:arm64-v8a:aarch64-linux-android${API_LEVEL}" "x86_64:x86_64:x86_64-linux-android${API_LEVEL}"; do
  IFS=':' read -r arch abi target <<< "$pair"
  echo ""
  echo "=== PnixRoot ($arch / $abi)"
  export CC="$TOOLCHAIN/bin/${target}-clang"
  export AR="$TOOLCHAIN/bin/llvm-ar"
  export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
  export STRIP="$TOOLCHAIN/bin/llvm-strip"
  export OBJCOPY="$TOOLCHAIN/bin/llvm-objcopy"
  export OBJDUMP="$TOOLCHAIN/bin/llvm-objdump"

  build_talloc_static "$arch" "$target"
  TALLOC_PREFIX="$BUILD_DIR/talloc-static-$arch"
  export PKG_CONFIG_PATH="$TALLOC_PREFIX/lib/pkgconfig"

  SRC_COPY="$BUILD_DIR/proot-$arch"
  rm -rf "$SRC_COPY"
  mkdir -p "$SRC_COPY"
  rsync -a --exclude '.git' "$ROOT/runtime/proot/" "$SRC_COPY/"
  (
    cd "$SRC_COPY"
    make -C src -j"$(nproc)" proot \
      CC="$CC" LD="$CC" LD_CMD="$TOOLCHAIN/bin/ld.lld" \
      STRIP="$STRIP" OBJCOPY="$OBJCOPY" OBJDUMP="$OBJDUMP" \
      CFLAGS="-fPIC -O2 -I$TALLOC_PREFIX/include" \
      LDFLAGS="-L$TALLOC_PREFIX/lib -ltalloc -static-libgcc -Wl,-z,noexecstack" \
      HAS_LOADER_32BIT= \
      >"$BUILD_DIR/proot-$arch-make.log" 2>&1
  )

  mkdir -p "$OUT_DIR/$abi"
  install -m 755 "$SRC_COPY/src/proot" "$OUT_DIR/$abi/libpnix-proot.so"
  install -m 755 "$SRC_COPY/src/loader/loader" "$OUT_DIR/$abi/libpnix-loader.so"
  "$TOOLCHAIN/bin/${target}-clang" -O2 -fPIE -pie -Wall -Wextra \
    -o "$OUT_DIR/$abi/libpnix-xwayland.so" "$ROOT/runtime/xwayland/pnix_xwayland.c"
  chmod 755 "$OUT_DIR/$abi/libpnix-xwayland.so"
  "$TOOLCHAIN/bin/${target}-clang" -O2 -shared -fPIC -D_GNU_SOURCE -Wall -Wextra \
    -Wl,-z,max-page-size=16384 \
    -o "$OUT_DIR/$abi/libtermux.so" \
    "$ROOT/third_party/termux/terminal-emulator/src/main/jni/termux.c"
  chmod 755 "$OUT_DIR/$abi/libtermux.so"
  file "$OUT_DIR/$abi/libpnix-proot.so" "$OUT_DIR/$abi/libpnix-loader.so" \
    "$OUT_DIR/$abi/libpnix-xwayland.so" "$OUT_DIR/$abi/libtermux.so"
done

echo ""
echo "PnixRoot native build complete: $OUT_DIR"
