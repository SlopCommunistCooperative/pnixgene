#!/usr/bin/env bash
# Builds the guest glibc aarch64 EGL override shim from WLDroid source.
# The upstream prebuilt shim exported only a subset of EGL entry points, which
# made libepoxy's epoxy_has_egl() return false for GTK4/GDK Wayland apps.
# Linking is intentionally libc-free; the guest Debian glibc resolves symbols.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK:-$HOME/Android/Sdk/ndk/30.0.16248370}}"
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
SRC="$ROOT/third_party/wldroid-src/shims/native/egl-override/egl_override.c"
OUT="${1:-$ROOT/app/src/main/assets/guest/libpnix_egl_override.so}"

[ -x "$CLANG" ] || { echo "NDK clang not found at $CLANG" >&2; exit 1; }
[ -f "$SRC" ] || { echo "EGL override source not found at $SRC" >&2; exit 1; }
mkdir -p "$(dirname "$OUT")"

"$CLANG" -fPIC -O2 -fno-stack-protector \
  -fno-asynchronous-unwind-tables -fno-unwind-tables \
  -nostdlib -shared -Wl,-soname,libEGL.so.1 -Wl,--hash-style=gnu \
  -Wl,--pack-dyn-relocs=none \
  "$SRC" -o "$OUT"

echo "Built $OUT"
ls -lh "$OUT"
