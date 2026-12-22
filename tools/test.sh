#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Runs the engine's tests on the PC, with the toolchain from setup-toolchain.sh or the system's cargo.
set -e
cd "$(dirname "$0")/.."; ./fetch-rayhunter.sh; cd native
T=${RH_TOOLCHAIN:-$HOME/.local/share/rayhunter-mtk-toolchain}
if [ -x "$T/cargo/bin/cargo" ]; then
  export RUSTUP_HOME="$T/rustup" CARGO_HOME="$T/cargo" CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$HOME/.cache/rayhunter-mtk-target}"
  CARGO="$T/cargo/bin/cargo"
else
  command -v cargo >/dev/null 2>&1 || { echo "No hay cargo en $T ni en PATH. Ejecuta tools/setup-toolchain.sh o instala Rust." >&2; exit 1; }
  CARGO=cargo
fi
"$CARGO" test --locked --lib
