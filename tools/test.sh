#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Runs the engine's tests on the PC, with the toolchain from setup-toolchain.sh.
set -e
cd "$(dirname "$0")/.."; ./fetch-rayhunter.sh; cd native
T=${RH_TOOLCHAIN:-$HOME/.local/share/rayhunter-mtk-toolchain}
export RUSTUP_HOME="$T/rustup" CARGO_HOME="$T/cargo" CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$HOME/.cache/rayhunter-mtk-target}"
"$T/cargo/bin/cargo" test --locked --lib
