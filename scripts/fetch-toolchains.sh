#!/usr/bin/env bash
set -euo pipefail

# Downloads static Android ADB/Fastboot (v37.0.0), Ubuntu 24.04.5 ARM64 Base,
# and Legacy iOS Kit ARM64 tools into the Android project before building the APK.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

echo "[1/4] Downloading static Android platform-tools (v37.0.0)..."
curl -fSL -o "$TMP_DIR/arm64.zip" \
  "https://github.com/lzhiyong/android-sdk-tools/releases/download/37.0.0/android-sdk-tools-static-aarch64.zip"
curl -fSL -o "$TMP_DIR/arm.zip" \
  "https://github.com/lzhiyong/android-sdk-tools/releases/download/37.0.0/android-sdk-tools-static-arm.zip"

mkdir -p "$ROOT_DIR/app/src/main/jniLibs/arm64-v8a" \
         "$ROOT_DIR/app/src/main/jniLibs/armeabi-v7a" \
         "$ROOT_DIR/app/src/main/assets"

unzip -q "$TMP_DIR/arm64.zip" "platform-tools/adb" "platform-tools/fastboot" -d "$TMP_DIR/arm64"
unzip -q "$TMP_DIR/arm.zip" "platform-tools/adb" "platform-tools/fastboot" -d "$TMP_DIR/arm"

cp "$TMP_DIR/arm64/platform-tools/adb" "$ROOT_DIR/app/src/main/jniLibs/arm64-v8a/libadb.so"
cp "$TMP_DIR/arm64/platform-tools/fastboot" "$ROOT_DIR/app/src/main/jniLibs/arm64-v8a/libfastboot.so"
cp "$TMP_DIR/arm/platform-tools/adb" "$ROOT_DIR/app/src/main/jniLibs/armeabi-v7a/libadb.so"
cp "$TMP_DIR/arm/platform-tools/fastboot" "$ROOT_DIR/app/src/main/jniLibs/armeabi-v7a/libfastboot.so"
chmod 755 "$ROOT_DIR/app/src/main/jniLibs/"*/*.so

echo "[2/4] Downloading Ubuntu 24.04.5 LTS ARM64 base rootfs..."
curl -fSL -o "$ROOT_DIR/app/src/main/assets/ubuntu-base-arm64.tgz.bin" \
  "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz"

echo "[3/4] Fetching Legacy iOS Kit ARM64 tools..."
git clone --depth 1 https://github.com/LukeZGD/Legacy-iOS-Kit.git "$TMP_DIR/lik"
mkdir -p "$TMP_DIR/lik-stage/resources" "$TMP_DIR/lik-stage/bin/linux"
cp "$TMP_DIR/lik/restore.sh" "$TMP_DIR/lik/LICENSE" "$TMP_DIR/lik/README.md" "$TMP_DIR/lik-stage/"
cp "$TMP_DIR/lik/resources/ssh_config" "$TMP_DIR/lik-stage/resources/ssh_config"
touch "$TMP_DIR/lik-stage/resources/new"
cp -a "$TMP_DIR/lik/bin/linux/arm64" "$TMP_DIR/lik-stage/bin/linux/"

echo "[4/4] Archiving Legacy iOS Kit ARM64 asset..."
tar -czf "$ROOT_DIR/app/src/main/assets/legacy-ios-kit-arm64.tgz.bin" -C "$TMP_DIR/lik-stage" .

echo "Done! Ready to build with: gradle assembleRelease"
