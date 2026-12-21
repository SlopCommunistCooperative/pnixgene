#!/usr/bin/env bash
# Builds the guest glibc aarch64 V4L2/MediaCodec shim from source using the NDK's
# clang driver and Linux UAPI headers. No Android Bionic libraries are linked; libc
# symbols resolve from the Debian guest process that LD_PRELOADs the shim.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK:-$HOME/Android/Sdk/ndk/30.0.16248370}}"
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
SYS="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include"
SRC="$ROOT/native/guest-v4l2-shim/pnix_v4l2.c"
OUT="${1:-$ROOT/app/src/main/assets/guest/libpnix_v4l2.so}"

[ -x "$CLANG" ] || { echo "NDK clang not found at $CLANG" >&2; exit 1; }
[ -d "$SYS" ] || { echo "NDK sysroot headers not found at $SYS" >&2; exit 1; }
mkdir -p "$(dirname "$OUT")"

"$CLANG" --target=aarch64-linux-gnu \
  -fPIC -O2 -fno-stack-protector -fno-asynchronous-unwind-tables -fno-unwind-tables \
  -nostdlib -shared -Wl,--pack-dyn-relocs=none \
  -Wl,-soname,libpnix_v4l2.so -Wl,--hash-style=gnu \
  -nostdinc \
  -isystem "$ROOT/native/guest-v4l2-shim/include" \
  -isystem "$SYS" \
  -isystem "$SYS/aarch64-linux-android" \
  "$SRC" -o "$OUT"

echo "Built $OUT"
ls -lh "$OUT"
