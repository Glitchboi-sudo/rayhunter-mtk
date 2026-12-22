# Cambios

## Sin publicar

- CI: flujo `CI` (`.github/workflows/ci.yml`) que ejecuta las pruebas de Rust, `sh -n` y `cargo fmt --check`
  en cada push a `main` y en cada pull request.
- `build-apk.sh`: falla si falta `librhmtk.so`, toma la versión de `native/Cargo.toml` y avisa si
  `RH_KEY_PASS` no está definido.
- `tools/setup-toolchain.sh`: comprueba con SHA-256 las descargas de rustup y de las herramientas de Android.
- Pruebas nuevas del motor nativo (desvío a 2G, SIB6/7, SIB incompleto, detector de prueba, ausencia de NAS,
  NAS con integridad, formato GSMTAP y reanálisis con PCAP inválido); `tools/test.sh` usa el `cargo` de la
  toolchain o el del sistema.
- `SECURITY.md`: alcance, reporte privado en GitHub y versiones soportadas (0.2.x).
- Plantillas de issue: `config.yml` (enlaces a la documentación de Rayhunter y aviso de seguridad) y
  `problema.md` para fallos de la app; se mantiene `telefono.md`.
- README en español e inglés: badge de CI, instalación a partir de la release v0.2.1 (descargando el script
  del puente del repositorio) y paridad entre ambos idiomas.
- `docs/como-funciona.md`: apartado sobre la confianza en el puente root.
- `tools/rayhunter-bridge.rc` y `tools/rayhunter-bridge.sh`: servicio init opcional para que el puente
  root arranque solo en cada reinicio en una imagen con root donde el `su -c` de la app no funciona
  (probado en la imagen de laboratorio de la Clip Total 3); el README explica instalación y límites.
- `CHANGELOG.md`: fechas de las versiones publicadas.

## 0.2.1 — 2026-12-22

- Corregido: con Wi-Fi el módem LTE dormía y la app se quedaba en "Esperando señal". Ahora lo despierta con
  una consulta DNS por datos móviles tras un minuto en silencio. Se ajusta o apaga en Ajustes, Vigilancia.

## 0.2.0 — 2026-12-22

Primera versión pública. No tiene etiqueta ni release propias en GitHub; la fecha es la de la primera
publicación (v0.2.1).

- Captura LTE en vivo en teléfonos MediaTek con `md_monitor`.
- Los 9 detectores de Rayhunter 0.13.0, con interruptor propio.
- Interfaz con sonar, historial, reportes, reanálisis y exportación a PCAP, NDJSON y ZIP.
- Ficha de cada antena, desde el sonar o las listas de Vigilar.
- Avisos por ntfy, subida a WebDAV, ubicación opcional e indicadores en pantalla.
