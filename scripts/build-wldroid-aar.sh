#!/usr/bin/env bash
# Rebuilds libwldroid-compositor.so from the vendored WLDroid + wlroots sources under
# third_party/wldroid-src, repacks the compositor AAR into third_party/wldroid-maven, and
# refreshes its checksums/Gradle metadata. Requires NDK (ANDROID_NDK_HOME), meson, ninja,
# zip/unzip, jq and sha tools. Meson is installed into ~/.local if it is not on PATH.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SRC="$ROOT/third_party/wldroid-src"
NATIVE="$SRC/compositor/native"
VERSION="${1:-pnix8}"
REPO="$ROOT/third_party/wldroid-maven/nu/shel/wldroid/wldroid-compositor"
AAR_NAME="wldroid-compositor-0.0.5-$VERSION.aar"

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  if [ -d "${ANDROID_NDK:-}" ]; then
    export ANDROID_NDK_HOME="$ANDROID_NDK"
  else
    export ANDROID_NDK_HOME="$HOME/Android/Sdk/ndk/30.0.16248370"
  fi
fi
[ -d "$ANDROID_NDK_HOME" ] || { echo "NDK not found at $ANDROID_NDK_HOME" >&2; exit 1; }

missing=()
command -v meson >/dev/null 2>&1 || missing+=(meson)
command -v ninja >/dev/null 2>&1 || missing+=(ninja)
command -v zip >/dev/null 2>&1 || missing+=(zip)
command -v unzip >/dev/null 2>&1 || missing+=(unzip)
command -v jq >/dev/null 2>&1 || missing+=(jq)
if [ "${#missing[@]}" -gt 0 ]; then
  echo "Missing build prerequisites: ${missing[*]}" >&2
  echo "Install them explicitly (for example: sudo apt install ${missing[*]}) or provide them on PATH." >&2
  echo "This script never installs packages automatically." >&2
  exit 2
fi

echo "=== Building WLDroid compositor from vendored sources ==="
bash "$NATIVE/scripts/build.sh"

SO="$SRC/compositor/src/main/jniLibs/arm64-v8a/libwldroid-compositor.so"
[ -f "$SO" ] || { echo "Missing built $SO" >&2; exit 1; }

BASE_AAR="$REPO/0.0.5-pnix8/wldroid-compositor-0.0.5-pnix8.aar"
STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
unzip -q "$BASE_AAR" -d "$STAGE"
mkdir -p "$STAGE/jni/arm64-v8a"
cp "$SO" "$STAGE/jni/arm64-v8a/libwldroid-compositor.so"
mkdir -p "$REPO/0.0.5-$VERSION"
OUT="$ROOT/build/$AAR_NAME"
mkdir -p "$ROOT/build"
rm -f "$OUT"
( cd "$STAGE" && zip -q -r -X "$OUT" AndroidManifest.xml classes.jar jni )
cp "$OUT" "$REPO/0.0.5-$VERSION/$AAR_NAME"

SIZE=$(stat -c %s "$OUT")
S512=$(sha512sum "$OUT" | cut -d' ' -f1)
S256=$(sha256sum "$OUT" | cut -d' ' -f1)
S1=$(sha1sum "$OUT" | cut -d' ' -f1)
MD5=$(md5sum "$OUT" | cut -d' ' -f1)
MODULE="$REPO/0.0.5-$VERSION/wldroid-compositor-0.0.5-$VERSION.module"
POM="$REPO/0.0.5-$VERSION/wldroid-compositor-0.0.5-$VERSION.pom"
# New version directories start from the checked-in base metadata, never from a
# partially-created target file.
if [ ! -f "$MODULE" ]; then
  cp "$REPO/0.0.5-pnix8/wldroid-compositor-0.0.5-pnix8.module" "$MODULE"
  sed "s/0\.0\.5-pnix8/0.0.5-$VERSION/g" \
    "$REPO/0.0.5-pnix8/wldroid-compositor-0.0.5-pnix8.pom" > "$POM"
fi
if [ ! -f "$POM" ]; then
  sed "s/0\.0\.5-pnix8/0.0.5-$VERSION/g" \
    "$REPO/0.0.5-pnix8/wldroid-compositor-0.0.5-pnix8.pom" > "$POM"
fi
jq --arg version "0.0.5-$VERSION" --arg aar "$AAR_NAME" --arg size "$SIZE" \
   --arg s512 "$S512" --arg s256 "$S256" --arg s1 "$S1" --arg md5 "$MD5" '
  .component.version=$version |
  .variants |= map(if .files then .files |= map(
    .name=$aar | .url=$aar | .size=($size|tonumber) |
    .sha512=$s512 | .sha256=$s256 | .sha1=$s1 | .md5=$md5
  ) else . end)' "$MODULE" > "$MODULE.tmp" && mv "$MODULE.tmp" "$MODULE"
sed "s/0\.0\.5-pnix[0-9]*/0.0.5-$VERSION/g" "$POM" > "$POM.tmp" && mv "$POM.tmp" "$POM"
sed -i "s/0\.0\.5-pnix[0-9]*/0.0.5-$VERSION/g; s/<latest>.*<\/latest>/<latest>0.0.5-$VERSION<\/latest>/; s/<release>.*<\/release>/<release>0.0.5-$VERSION<\/release>/; s#<version>.*</version>#<version>0.0.5-$VERSION</version>#" \
  "$REPO/maven-metadata.xml"
sed -i "s/wldroid = \".*\"/wldroid = \"0.0.5-$VERSION\"/" "$ROOT/gradle/libs.versions.toml"
CHECKSUMS="$ROOT/third_party/wldroid-maven/WLDROID-0.0.5-checksums.txt"
if grep -q "  $AAR_NAME$" "$CHECKSUMS"; then
  sed -i -E "s|^[0-9a-f]{64}  $AAR_NAME$|$S256  $AAR_NAME|" "$CHECKSUMS"
else
  echo "$S256  $AAR_NAME" >> "$CHECKSUMS"
fi
echo "Built $AAR_NAME size=$SIZE sha256=$S256"
