#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Builds rayhunter-mtk.apk and signs it with a key of your own, created on the first run.
# Run build-native.sh first. DEBUG=1 allows inspecting the interface over adb.
set -e
cd "$(dirname "$0")"
[ -f app/lib/arm64-v8a/librhmtk.so ] || { echo "Falta app/lib/arm64-v8a/librhmtk.so. Ejecuta ./build-native.sh primero." >&2; exit 1; }
VERSION=$(grep -m1 '^version' native/Cargo.toml | sed 's/.*"\(.*\)".*/\1/')
VERSION_CODE=3
T=${RH_TOOLCHAIN:-$HOME/.local/share/rayhunter-mtk-toolchain}
B=$T/sdk/build-tools/35.0.0; A=$T/sdk/platforms/android-35/android.jar
export JAVA_HOME=${RH_JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}; PATH=$JAVA_HOME/bin:$PATH
O=build; rm -rf $O; mkdir -p $O/gen $O/cls $O/dex
$B/aapt2 compile --dir app/res -o $O/res.zip
$B/aapt2 link -I $A --manifest app/AndroidManifest.xml --java $O/gen --min-sdk-version 29 --target-sdk-version 34 \
  --version-code $VERSION_CODE --version-name "$VERSION" ${DEBUG:+--debug-mode} -A app/assets -o $O/base.apk $O/res.zip
javac -nowarn --release 11 -cp $A -d $O/cls $(find app/java $O/gen -name '*.java')
$B/d8 --release --min-api 29 --lib $A --output $O/dex $(find $O/cls -name '*.class')
cp -r app/lib $O/dex/
(cd $O/dex && jar uf ../base.apk classes.dex lib)
$B/zipalign -f -p 4 $O/base.apk $O/aligned.apk
K=${RH_KEY:-$HOME/.config/rayhunter-mtk/signing.p12}
[ -n "${RH_KEY_PASS:-}" ] || echo "Aviso: RH_KEY_PASS no está definido; se usa la clave por defecto 'rayhunter'. Define RH_KEY_PASS para una clave real." >&2
export RH_KEY_PASS=${RH_KEY_PASS:-rayhunter}
[ -f "$K" ] || { mkdir -p "$(dirname "$K")"; keytool -genkeypair -keystore "$K" -storetype PKCS12 -storepass:env RH_KEY_PASS -alias key \
  -keyalg EC -groupname secp256r1 -validity 10000 -dname CN=rayhunter-mtk 2>/dev/null; chmod 600 "$K"; }
$B/apksigner sign --ks "$K" --ks-pass env:RH_KEY_PASS --out rayhunter-mtk.apk $O/aligned.apk
rm -f rayhunter-mtk.apk.idsig; ls -l rayhunter-mtk.apk
