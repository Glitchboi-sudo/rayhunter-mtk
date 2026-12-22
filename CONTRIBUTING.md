# Colaborar

Lo más útil es probar otros teléfonos MediaTek. Abre un issue con el modelo, la versión de Android, la
salida de `adb shell getprop gsm.version.baseband` y el registro de la app (Ajustes, Registro de la app).

**No adjuntes grabaciones** (`.pcap`, `.ndjson`, `.zip`): contienen identificadores tuyos y tu ubicación.
Tampoco archivos extraídos del firmware, que son propiedad del fabricante.

Para reportar un problema de seguridad, sigue [SECURITY.md](SECURITY.md); no abras un issue público.

## Antes de enviar un cambio

    tools/test.sh
    ./build-native.sh && ./build-apk.sh

`tools/test.sh` usa el `cargo` de `~/.local/share/rayhunter-mtk-toolchain` si existe y, si no, el del
sistema; descarga Rayhunter la primera vez. El APK necesita la toolchain de `tools/setup-toolchain.sh`.
En CI se ejecutan las pruebas de Rust, `sh -n` sobre los scripts y `cargo fmt -- --check`; pasa `cargo fmt`
antes de enviar.

Los errores de los detectores van a [Rayhunter](https://github.com/EFForg/rayhunter/issues), siempre que
se reproduzcan con su versión oficial. Lo demás, aquí.

Con `DEBUG=1 ./build-apk.sh` puedes inspeccionar la interfaz en `chrome://inspect`. Pega ahí
`tools/demo.js` para ver datos ficticios; úsalo siempre que hagas capturas de pantalla.

Las contribuciones se publican bajo GPL-3.0.
