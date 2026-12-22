#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Starts the root bridge on the phone. Needed once after every reboot.
set -e
adb shell 'P=mx.rayhunter.mtk; A=$(pm path $P | head -1 | cut -d: -f2); [ -n "$A" ] || { echo "Instala primero la app"; exit 1; }
for p in $(pidof rayhunter-bridge); do su 0 kill $p; done; sleep 1
su 0 sh -c "CLASSPATH=$A setsid app_process /system/bin --nice-name=rayhunter-bridge $P.RootBridge daemon </dev/null >/dev/null 2>&1 &"
sleep 2; grep -q mx.rayhunter.mtk.bridge /proc/net/unix && echo "Puente listo" || { echo "El puente no arrancó"; exit 1; }'
