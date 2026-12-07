#!/usr/bin/env bash
# Fetches and cross-compiles Giggly Cast's native dependencies:
#   - OpenSSL 3.5 LTS  -> static libcrypto.a per ABI (UxPlay's pairing, SRP, AES, FairPlay v2)
#   - libplist 2.8     -> sources only; CMake compiles them into the engine
#
# Usage:  ANDROID_NDK_ROOT=~/Library/Android/sdk/ndk/27.2.12479018 scripts/build-deps.sh [abi ...]
#         (default ABIs: armeabi-v7a arm64-v8a; arm64 is only for -Pemulator UI builds)
#
# Output (checked by app/src/main/cpp/CMakeLists.txt):
#   app/src/main/cpp/third_party/prebuilt/<abi>/{include/openssl,lib/libcrypto.a}
#   app/src/main/cpp/third_party/libplist/
set -euo pipefail

OPENSSL_VERSION=3.5.10
LIBPLIST_VERSION=2.8.1
# libplist ships no checksum file; this pin was recorded from the first verified download.
LIBPLIST_SHA256="${LIBPLIST_SHA256:-2a1792e5820e1657c173735fde75baeebd6dd967d2ac47be1e3891ddc64ebefa}"
API_LEVEL=31

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TP="$ROOT/app/src/main/cpp/third_party"
WORK="$ROOT/build/deps"
ABIS=("${@:-armeabi-v7a arm64-v8a}")
[[ $# -eq 0 ]] && ABIS=(armeabi-v7a arm64-v8a)

: "${ANDROID_NDK_ROOT:?set ANDROID_NDK_ROOT to the NDK (e.g. ~/Library/Android/sdk/ndk/27.2.12479018)}"
HOST_TAG=$(ls "$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt" | head -1)
export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/$HOST_TAG/bin:$PATH"
JOBS=$(sysctl -n hw.ncpu 2>/dev/null || nproc)

mkdir -p "$WORK"
cd "$WORK"

sha256() { shasum -a 256 "$1" | awk '{print $1}'; }

# ---------------------------------------------------------------------------------------------
# OpenSSL (verified against the release's published SHA-256)
# ---------------------------------------------------------------------------------------------
OSSL_TGZ="openssl-$OPENSSL_VERSION.tar.gz"
OSSL_URL="https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VERSION"
if [[ ! -f $OSSL_TGZ ]]; then
  curl -fsSLO "$OSSL_URL/$OSSL_TGZ"
  curl -fsSLO "$OSSL_URL/$OSSL_TGZ.sha256"
fi
want=$(awk '{print $1}' "$OSSL_TGZ.sha256")
got=$(sha256 "$OSSL_TGZ")
[[ "$want" == "$got" ]] || { echo "OpenSSL checksum mismatch: $got != $want" >&2; exit 1; }
echo "OpenSSL $OPENSSL_VERSION checksum OK"

for ABI in "${ABIS[@]}"; do
  case "$ABI" in
    armeabi-v7a) TARGET=android-arm ;;
    arm64-v8a)   TARGET=android-arm64 ;;
    *) echo "unsupported ABI $ABI" >&2; exit 1 ;;
  esac
  OUT="$TP/prebuilt/$ABI"
  if [[ -f "$OUT/lib/libcrypto.a" ]]; then echo "libcrypto for $ABI already built"; continue; fi

  rm -rf "openssl-$OPENSSL_VERSION"
  tar xzf "$OSSL_TGZ"
  pushd "openssl-$OPENSSL_VERSION" >/dev/null
  # Only what UxPlay's lib/ needs: EVP (AES-CTR/GCM, SHA-1/512, Ed25519, X25519, HKDF), BN for SRP.
  ./Configure "$TARGET" \
      no-shared no-apps no-tests no-docs no-module no-engine no-dso no-ui-console no-comp \
      no-ssl3 no-tls1 no-tls1_1 no-dtls no-srtp no-ct no-ocsp no-cms no-ts no-legacy \
      -Os -ffunction-sections -fdata-sections -fvisibility=hidden \
      --prefix="$OUT" --openssldir=/nonexistent >/dev/null
  make -j"$JOBS" build_generated >/dev/null
  make -j"$JOBS" libcrypto.a >/dev/null
  mkdir -p "$OUT/lib" "$OUT/include"
  cp libcrypto.a "$OUT/lib/"
  cp -R include/openssl "$OUT/include/"
  popd >/dev/null
  rm -rf "openssl-$OPENSSL_VERSION"   # keep the disk footprint small
  echo "Built libcrypto for $ABI -> $OUT"
done

# ---------------------------------------------------------------------------------------------
# libplist (sources; compiled by CMake)
# ---------------------------------------------------------------------------------------------
PL_TBZ="libplist-$LIBPLIST_VERSION.tar.bz2"
if [[ ! -d "$TP/libplist" ]]; then
  [[ -f $PL_TBZ ]] || curl -fsSLO "https://github.com/libimobiledevice/libplist/releases/download/$LIBPLIST_VERSION/$PL_TBZ"
  got=$(sha256 "$PL_TBZ")
  if [[ -n "$LIBPLIST_SHA256" && "$got" != "$LIBPLIST_SHA256" ]]; then
    echo "libplist checksum mismatch: $got" >&2; exit 1
  fi
  echo "libplist $LIBPLIST_VERSION sha256 $got"
  tar xjf "$PL_TBZ"
  mkdir -p "$TP/libplist"
  cp -R "libplist-$LIBPLIST_VERSION/src" "libplist-$LIBPLIST_VERSION/include" \
        "libplist-$LIBPLIST_VERSION/libcnary" "libplist-$LIBPLIST_VERSION/COPYING.LESSER" "$TP/libplist/"
  rm -rf "libplist-$LIBPLIST_VERSION"
fi
echo "Done."
