#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Downloads what the build needs (about 4 GB once unpacked) into one folder, without touching the system.
# Needs: Linux x86_64, curl, unzip, git, a C compiler and JDK 17. Delete the folder to undo it.
set -e
# SHA-256 calculados con sha256sum el 2026-12-21:
# - RUSTUP_SHA: https://sh.rustup.rs (mutable; si upstream lo actualiza, actualiza el hash)
# - CMDLINE_TOOLS_SHA: https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip
RUSTUP_SHA=ebecdaf415e016c8f33721c5f8fddcd6bfb50e35a571113ff581baa9de4283a1
CMDLINE_TOOLS_SHA=c71a5ad028f8cd0ed744b0876beb0007f93d082a7ba3e215685bb2b6420da9d3
verify() {
  if ! printf '%s  %s\n' "$2" "$1" | sha256sum -c -; then
    echo "sha256 incorrecto para $1; abortando." >&2
    exit 1
  fi
}
T=${RH_TOOLCHAIN:-$HOME/.local/share/rayhunter-mtk-toolchain}
export JAVA_HOME=${RH_JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}
URL=https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip
[ -x "$JAVA_HOME/bin/javac" ] || { echo "No JDK 17 in $JAVA_HOME. Set RH_JAVA_HOME."; exit 1; }
if [ ! -d "$T/sdk/licenses" ] && [ "$1" != --accept-licenses ]; then
  echo "This installs the Android SDK and NDK. Read their license: https://developer.android.com/studio/terms"
  printf 'Do you accept it? [y/N] '; read -r a
  case $a in y|Y) ;; *) exit 1;; esac
fi
mkdir -p "$T/dl"
export RUSTUP_HOME="$T/rustup" CARGO_HOME="$T/cargo"
if [ ! -x "$T/cargo/bin/cargo" ]; then
  curl -fsSL -o "$T/dl/rustup-init.sh" https://sh.rustup.rs
  verify "$T/dl/rustup-init.sh" "$RUSTUP_SHA"
  sh "$T/dl/rustup-init.sh" -y --no-modify-path --profile minimal --default-toolchain 1.98.0 -t aarch64-linux-android
fi
if [ ! -d "$T/sdk/cmdline-tools/latest" ]; then
  curl -fsSL -o "$T/dl/clt.zip" "$URL"
  verify "$T/dl/clt.zip" "$CMDLINE_TOOLS_SHA"
  mkdir -p "$T/sdk/cmdline-tools"
  unzip -q "$T/dl/clt.zip" -d "$T/dl/clt"
  mv "$T/dl/clt/cmdline-tools" "$T/sdk/cmdline-tools/latest"
fi
yes | "$T/sdk/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$T/sdk" \
  "platforms;android-35" "build-tools;35.0.0" "ndk;27.2.12479018"
rm -rf "$T/dl"
echo "Ready: $T"
