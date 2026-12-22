#!/system/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# /system/etc/rayhunter-bridge.sh -- starts Rayhunter MTK's root bridge (mx.rayhunter.mtk.RootBridge)
# without a PC or adb: run by the init service rayhunter-bridge at every boot (lab image, u:r:su:s0).
# Waits until the app is installed (pm path) and uses its base.apk as CLASSPATH. Does not modify the app.
P=mx.rayhunter.mtk
SOCK=mx.rayhunter.mtk.bridge

# espera a que package manager responda y a que exista el APK de la app
A=""
i=0
while [ $i -lt 90 ]; do
    A=$(pm path $P 2>/dev/null | head -1 | cut -d: -f2)
    [ -n "$A" ] && [ -f "$A" ] && break
    i=$((i + 1))
    sleep 2
done
[ -n "$A" ] && [ -f "$A" ] || exit 0

# si ya hay un puente escuchando (p. ej. lanzado a mano con start-bridge.sh), espera sentado
# a que se vaya: LocalServerSocket falla si el socket ya existe.
while grep -q "$SOCK" /proc/net/unix 2>/dev/null; do
    sleep 10
done

export CLASSPATH="$A"
exec /system/bin/app_process /system/bin --nice-name=rayhunter-bridge "$P.RootBridge" daemon
