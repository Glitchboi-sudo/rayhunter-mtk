#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Builds librhmtk.so for arm64 Android.
set -e
cd "$(dirname "$0")"; SRC=$PWD; ./fetch-rayhunter.sh; cd native
T=${RH_TOOLCHAIN:-$HOME/.local/share/rayhunter-mtk-toolchain}
N=$(ls -d "$T"/sdk/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin | tail -1)
export RUSTUP_HOME=$T/rustup CARGO_HOME=$T/cargo CARGO_TARGET_DIR=${CARGO_TARGET_DIR:-$HOME/.cache/rayhunter-mtk-target}
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$N/aarch64-linux-android29-clang
export CC_aarch64_linux_android=$N/aarch64-linux-android29-clang AR_aarch64_linux_android=$N/llvm-ar
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 \
 --remap-path-prefix=$T=/toolchain --remap-path-prefix=$SRC=/src" # keep the builder's home folder out of the APK
"$T/cargo/bin/cargo" build --locked --release --lib --target aarch64-linux-android
mkdir -p ../app/lib/arm64-v8a
cp "$CARGO_TARGET_DIR/aarch64-linux-android/release/librhmtk.so" ../app/lib/arm64-v8a/
