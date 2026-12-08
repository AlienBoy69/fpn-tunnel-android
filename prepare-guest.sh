#!/usr/bin/env bash
# prepare-guest.sh — (re)create third-part/{wg-flat,aether-flat} for the guest
# mode transports (N19 WireGuard + N19b Aether/MASQUE). Run once per checkout;
# build.sh consumes the staged files and fails loudly if they are missing.
# Everything is pinned + sha256-verified. third-part/ is gitignored.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p third-part/wg-flat/jni/arm64-v8a third-part/wg-flat/jni/armeabi-v7a third-part/aether-flat
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT

# --- WireGuard tunnel library (Apache-2.0, WireGuard LLC) -------------------
# com.wireguard.android:tunnel:1.0.20230706 — the userspace GoBackend build.
WG_AAR_URL="https://repo1.maven.org/maven2/com/wireguard/android/tunnel/1.0.20230706/tunnel-1.0.20230706.aar"
WG_AAR_SHA256="df8f5358d3a350d707b5614a493fc3e4dbd0e60a8aae9d9a0cd3fe10d94a2f64"
curl -sL --max-time 120 -o "$TMP/tunnel.aar" "$WG_AAR_URL"
echo "$WG_AAR_SHA256  $TMP/tunnel.aar" | sha256sum -c -
unzip -o -q "$TMP/tunnel.aar" -d "$TMP/wg"
cp "$TMP/wg/classes.jar" third-part/wg-flat/classes.jar
for abi in arm64-v8a armeabi-v7a; do
  cp "$TMP/wg/jni/$abi/libwg-go.so" "$TMP/wg/jni/$abi/libwg.so" "$TMP/wg/jni/$abi/libwg-quick.so" \
     "third-part/wg-flat/jni/$abi/"
done

# --- Aether v2.4.0 (AGPL-3.0, CluvexStudio) ----------------------------------
# Standalone Android executables; shipped in the APK as libaether.so per ABI
# and run as a child process (no JNI link). Checksums = upstream's published
# .sha256 assets / SHA256SUMS.txt of the v2.4.0 GitHub release (2026-10-24).
AETHER_BASE="https://github.com/CluvexStudio/Aether/releases/download/v2.4.0"
A64_SHA256="02f1a1d673cf2f3e5592c90ce7ef4d6f03e218d41a333bdd175e0da92ce2073c"
A32_SHA256="13a170d175eab5a64d69c6fa3c174430754f01171d616a00eba0b3598315da1d"
curl -sL --max-time 300 -o "$TMP/a64.tgz" "$AETHER_BASE/aether-android-arm64.tar.gz"
curl -sL --max-time 300 -o "$TMP/a32.tgz" "$AETHER_BASE/aether-android-armv7.tar.gz"
echo "$A64_SHA256  $TMP/a64.tgz" | sha256sum -c -
echo "$A32_SHA256  $TMP/a32.tgz" | sha256sum -c -
mkdir -p "$TMP/a64" "$TMP/a32"
tar -xzf "$TMP/a64.tgz" -C "$TMP/a64"
tar -xzf "$TMP/a32.tgz" -C "$TMP/a32"
cp "$TMP/a64/aether" third-part/aether-flat/aether-arm64
cp "$TMP/a32/aether" third-part/aether-flat/aether-armv7
echo "guest third-part staged OK"
