#!/usr/bin/env bash
# Builds the freestanding libaudit shim installed into Debian guest rootfs by RootfsBootstrap.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -n 1)}"
if [[ -z "${NDK:-}" || ! -d "$NDK" ]]; then
  echo "Android NDK not found (set ANDROID_NDK_HOME or ANDROID_HOME)" >&2
  exit 1
fi
CLANG="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
SRC="$ROOT/native/guest-audit-shim/pnix_audit.c"
OUT="$ROOT/app/src/main/resources/io/indusy55/pnixgene/guest/audit"

build() {
  local target="$1" abi="$2"
  mkdir -p "$OUT/$abi"
  "$CLANG" --target="$target" \
    -fPIC -fno-stack-protector -fno-builtin -nostdlib -shared \
    -Wl,-soname,libpnix-audit.so \
    -o "$OUT/$abi/libpnix-audit.bin" "$SRC"
}

build aarch64-linux-gnu arm64-v8a
build x86_64-linux-gnu x86_64
echo "Built guest audit shim in $OUT"
