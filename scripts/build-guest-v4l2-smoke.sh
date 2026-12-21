#!/usr/bin/env bash
# Builds the freestanding guest smoke-test payload that runs under glibc with
# libpnix_v4l2.so preloaded. Output is not packaged into the APK.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK:-$HOME/Android/Sdk/ndk/30.0.16248370}}"
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
SYS="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include"
SRC="$ROOT/native/guest-v4l2-shim/smoke_client.c"
OUT="${1:-$ROOT/build/guest-smoke/libpnix_v4l2_smoke.so}"

[ -x "$CLANG" ] || { echo "NDK clang not found at $CLANG" >&2; exit 1; }
mkdir -p "$(dirname "$OUT")"

"$CLANG" --target=aarch64-linux-gnu \
  -fPIC -O2 -fno-stack-protector -fno-asynchronous-unwind-tables -fno-unwind-tables \
  -nostdlib -shared -Wl,--pack-dyn-relocs=none \
  -Wl,-soname,libpnix_v4l2_smoke.so \
  -nostdinc \
  -isystem "$ROOT/native/guest-v4l2-shim/include" \
  -isystem "$SYS" \
  -isystem "$SYS/aarch64-linux-android" \
  "$SRC" -o "$OUT"
echo "Built $OUT"
ls -lh "$OUT"
