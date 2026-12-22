#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Fetches the pinned Rayhunter source and applies the one change Android needs:
# bionic's ioctl() takes an i32 request, like musl's.
set -e
cd "$(dirname "$0")"
REV=e9332b3c7af56e3787980f30c90308c213a3657e
D=third_party/rayhunter
[ -d $D ] && exit 0
mkdir -p $D
git -C $D init -q
git -C $D fetch -q --depth 1 https://github.com/EFForg/rayhunter $REV
git -C $D checkout -q FETCH_HEAD
sed -i -e 's/#\[cfg(target_env = "musl")\]/#[cfg(any(target_env = "musl", target_os = "android"))]/' \
  -e 's/not(target_env = "musl")/not(any(target_env = "musl", target_os = "android"))/' $D/lib/src/diag_device.rs
