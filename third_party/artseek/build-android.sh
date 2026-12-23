#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="${1:-$ROOT/../../app/src/main/jniLibs/arm64-v8a/libartseek.so}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_ROOT:-}}}"
if [ -z "$NDK" ] || [ ! -d "$NDK/toolchains/llvm/prebuilt" ]; then
  SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  if [ -n "$SDK_ROOT" ] && [ -d "$SDK_ROOT/ndk" ]; then
    NDK="$(ls -1d "$SDK_ROOT"/ndk/* 2>/dev/null | sort -V | tail -n 1 || true)"
  fi
fi
if [ -z "$NDK" ] || [ ! -d "$NDK/toolchains/llvm/prebuilt" ]; then
  echo "error: ANDROID_NDK_HOME or ANDROID_NDK_LATEST_HOME must point to an Android NDK" >&2
  exit 1
fi
case "$(uname -s)" in
  Linux)
    case "$(uname -m)" in
      x86_64) HOST=linux-x86_64 ;;
      aarch64) HOST=linux-aarch64 ;;
      *) echo "error: unsupported Linux host architecture $(uname -m)" >&2; exit 1 ;;
    esac ;;
  Darwin) HOST=darwin-x86_64 ;;
  *) echo "error: unsupported build host $(uname -s)" >&2; exit 1 ;;
esac

DEX="$ROOT/assets/sentinel.dex"
if [ ! -s "$DEX" ]; then
  D8_BIN="${D8_BIN:-d8}"
  TMP_DEX="$(mktemp -d)"
  trap 'rm -rf "$TMP_DEX"' EXIT
  javac --release 8 -d "$TMP_DEX" "$ROOT/sentinel/Sentinel.java"
  "$D8_BIN" --min-api 26 --output "$TMP_DEX" "$TMP_DEX"/*.class
  cp "$TMP_DEX/classes.dex" "$DEX"
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
cat > "$TMP/sentinel.S" <<ASM
    .section .rodata
    .global _binary_sentinel_dex_start
    .global _binary_sentinel_dex_end
_binary_sentinel_dex_start:
    .incbin "$DEX"
_binary_sentinel_dex_end:
ASM

API="${ANDROID_MIN_API:-29}"
CXX="$NDK/toolchains/llvm/prebuilt/$HOST/bin/aarch64-linux-android${API}-clang++"
if [ ! -x "$CXX" ]; then
  echo "error: NDK C++ compiler not found at $CXX (API $API)" >&2
  exit 1
fi
"$CXX" -c "$TMP/sentinel.S" -o "$TMP/sentinel.o"
"$CXX" \
  -std=c++20 -O2 -DNDEBUG -fPIE -fvisibility=hidden \
  -I"$ROOT/native/src" \
  "$ROOT"/native/src/*.cpp "$TMP/sentinel.o" \
  -pie -static-libstdc++ -Wl,--gc-sections -Wl,-s -Wl,-z,max-page-size=16384 \
  -o "$TMP/artseek"
mkdir -p "$(dirname "$OUT")"
cp "$TMP/artseek" "$OUT"
chmod 755 "$OUT"
echo "Built $OUT ($(wc -c < "$OUT") bytes)"
