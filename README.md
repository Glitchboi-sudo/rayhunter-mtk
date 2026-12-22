# Rayhunter MTK

[![CI](https://github.com/Glitchboi-sudo/rayhunter-mtk/actions/workflows/ci.yml/badge.svg)](https://github.com/Glitchboi-sudo/rayhunter-mtk/actions/workflows/ci.yml)

[English](README.en.md) · [Licencia GPL-3.0](LICENSE) · [Cambios](CHANGELOG.md) · [Seguridad](SECURITY.md)

Detección de antenas falsas (capturadores de IMSI) en teléfonos MediaTek con root, sin dejar de usar el
teléfono. **Basado en [Rayhunter](https://github.com/EFForg/rayhunter), de la Electronic Frontier
Foundation (EFF).**

> Proyecto independiente. No lo hace, avala ni mantiene la EFF ni MediaTek.

| Vigilar | Antena | Alerta | Grabaciones | Detectores |
|---|---|---|---|---|
| ![Sonar con las antenas](docs/img/vigilar.png) | ![Datos de una antena](docs/img/antena.png) | ![Alerta de cifrado nulo](docs/img/alerta.png) | ![Historial](docs/img/grabaciones.png) | ![Lista de detectores](docs/img/detectores.png) |

Las capturas usan datos ficticios.

## Basado en Rayhunter de la EFF

[Rayhunter](https://github.com/EFForg/rayhunter) es la herramienta de la Electronic Frontier Foundation
para detectar capturadores de IMSI. Está pensada para módems Qualcomm, donde lee `/dev/diag` desde un
hotspot portátil. Rayhunter MTK retoma su motor de detección y lo lleva a teléfonos MediaTek con root,
donde la señalización LTE se obtiene del servicio `md_monitor` del fabricante.

De Rayhunter se reutiliza, en la revisión fijada `e9332b3` (Rayhunter 0.13.0 según su `Cargo.toml`,
35 commits posterior a la etiqueta `v0.13.0`, GPL-3.0):

- los detectores y su lógica de alertas;
- los decodificadores RRC y NAS, y el formato de reporte NDJSON;
- los recursos gráficos `orca.gif` y `eff.png` de su interfaz.

Propio de este proyecto es el puente root sobre `md_monitor`, la captura en vivo, el motor nativo en Rust
que envuelve los mensajes en GSMTAP/PCAP y la aplicación Android. Los detalles están en
[docs/como-funciona.md](docs/como-funciona.md) y el origen de cada pieza en [THIRD_PARTY.md](THIRD_PARTY.md).

La EFF no participa en este proyecto ni lo respalda. "EFF" y su logo pertenecen a la Electronic Frontier
Foundation y aparecen aquí porque Rayhunter ofrece ese indicador en su interfaz.

## Qué hace

- Lee en vivo la señalización LTE (RRC y NAS) que el módem intercambia con la antena.
- La pasa por los 9 detectores de Rayhunter 0.13.0 y te avisa con una notificación.
- Guarda cada sesión como PCAP, para Wireshark, y como reporte NDJSON con el formato de Rayhunter.
- Toca una antena para ver su ficha: gráfica de señal, cifrado, identidad, redes que comparte, frecuencias,
  actividad, alertas y vecinas.
- Permite cambiar en la app los detectores, ntfy, WebDAV, ubicación, espacio mínimo e indicadores.

No modifica el módem, el arranque ni ninguna partición.

## Requisitos

Necesitas las tres cosas:

- Procesador MediaTek con `/vendor/bin/md_monitor` y `/vendor/bin/md_monitor_ctrl`.
- Android 10 o posterior de 64 bits, con acceso root desde `adb`.
- Una SIM con cobertura LTE.

Para saber si tu teléfono los tiene:

    adb shell ls /vendor/bin/md_monitor /vendor/bin/md_monitor_ctrl

**Solo está probada en un Kozen K1352 (MT6768, Android 15 AOSP).** En otros modelos puede no funcionar.
Si la pruebas, abre un issue con el resultado: es la ayuda más útil que puedes dar al proyecto.

## Instalar

La [release v0.2.1](https://github.com/Glitchboi-sudo/rayhunter-mtk/releases/tag/v0.2.1) trae el APK y
`SHA256SUMS`. El script del puente está en el repositorio, no en la release.

1. Descarga `rayhunter-mtk-0.2.1.apk` y `SHA256SUMS`, comprueba la suma (`sha256sum -c SHA256SUMS`) e
   instala el APK: `adb install rayhunter-mtk-0.2.1.apk`
2. Con el teléfono conectado, descarga el script del puente y ejecútalo:

       curl -fsSLO https://raw.githubusercontent.com/Glitchboi-sudo/rayhunter-mtk/main/tools/start-bridge.sh
       sh start-bridge.sh

   También puedes clonar el repositorio y ejecutar `tools/start-bridge.sh`.
3. Abre Rayhunter MTK y toca **Empezar a vigilar**. Tarda unos 10 segundos en empezar a escuchar.

El paso 2 se repite después de cada reinicio y de cada actualización de la app. Usa la sintaxis `su 0 comando`
de AOSP. Con Magisk o KernelSU la app intenta iniciar el puente sola, pero eso no está probado.

**Comprueba que funciona:** activa el detector *Prueba*, empieza a vigilar, y enciende y apaga el modo
avión. Debe llegar una alerta baja por cada antena. Después apágalo.

### Arranque automático del puente (opcional, solo imagen propia)

En una imagen con root donde el `su` de AOSP exige `su 0 comando` (el `su -c` de la app falla), el
puente puede arrancar solo en cada reinicio con un servicio init. Son dos archivos, pensados para una
imagen de laboratorio (dominio SELinux permisivo `u:r:su:s0`); van en `tools/`:

- `rayhunter-bridge.rc` → `/system/etc/init/rayhunter-bridge.rc` (0644): servicio `rayhunter-bridge`,
  `class late_start`, `user root`, `seclabel u:r:su:s0`, `disabled`, y
  `on property:sys.boot_completed=1 → start`.
- `rayhunter-bridge.sh` → `/system/etc/rayhunter-bridge.sh` (0755): espera hasta ~180 s a que
  `pm path mx.rayhunter.mtk` dé un APK existente, cede si ya hay un socket `mx.rayhunter.mtk.bridge`
  escuchando, y ejecuta `CLASSPATH=<base.apk> exec app_process /system/bin --nice-name=rayhunter-bridge
  mx.rayhunter.mtk.RootBridge daemon`.

El puente queda ocioso desde el arranque (no enciende `md_monitor` hasta que la app conecta) y en la
app basta **Empezar a vigilar**: sin PC ni `adb`. En teléfonos con Magisk o KernelSU no hace falta: la
app lanza el puente con su propio `su` (sin probar). El dominio `u:r:su:s0` y las reglas de SELinux
son los de la imagen de laboratorio; en otra, ajusta la política o instálalo con un módulo/overlay.

## Si aparece una alerta

Una alerta es un indicio, no una prueba. Las de nivel bajo suelen ser falsos positivos. Conserva la
grabación y consulta la [documentación de Rayhunter](https://efforg.github.io/rayhunter/) para
interpretarla.

## Límites

- Necesita datos móviles encendidos: con Wi-Fi el módem duerme y la app lo despierta con tráfico mínimo.
- Solo analiza LTE. En 2G, 3G o 5G autónomo no detecta nada.
- "Sin alertas" no significa que no haya un capturador de IMSI cerca.
- No se ha probado contra un capturador real. Los detectores de petición de IMSI y de cifrado nulo se
  verificaron con mensajes fabricados.
- Faltan por medir el consumo de batería y las sesiones de muchas horas.
- Desinstalar la app borra las grabaciones.

## Privacidad

Las grabaciones pueden contener identificadores de tu SIM y tu teléfono, y las antenas donde estuviste.
No las publiques en un issue. La app no envía tus datos salvo que configures ntfy o WebDAV. Para mantener
despierto el módem consulta `example.com` por DNS; se puede apagar. Detalles en [PRIVACY.md](PRIVACY.md).

## Compilar

En Linux x86_64, con JDK 17, `git`, `curl`, `unzip` y un compilador de C:

    tools/setup-toolchain.sh   # una vez; ocupa unos 4 GB en ~/.local/share/rayhunter-mtk-toolchain
    ./build-native.sh          # motor en Rust; la primera vez descarga Rayhunter y tarda unos 3 minutos
    ./build-apk.sh             # genera rayhunter-mtk.apk

El APK se firma con una clave tuya que se crea en `~/.config/rayhunter-mtk/signing.p12`. Android no
actualiza una app firmada con otra clave: si ya tenías el APK publicado, desinstálalo antes.

Para las pruebas del motor (`tools/test.sh`) no hace falta la toolchain de 4 GB: usa el `cargo` de
`~/.local/share/rayhunter-mtk-toolchain` si existe y, si no, el del sistema (en CI se usa Rust 1.98.0).
El script descarga Rayhunter con `git` la primera vez. Cómo funciona por dentro:
[docs/como-funciona.md](docs/como-funciona.md). Para colaborar: [CONTRIBUTING.md](CONTRIBUTING.md).
Para reportar un problema de seguridad: [SECURITY.md](SECURITY.md).

## Licencia y créditos

[GPL-3.0](LICENSE), la misma de Rayhunter. Los créditos y el alcance exacto de lo reutilizado están en
[THIRD_PARTY.md](THIRD_PARTY.md). Úsala solo para observar tu propio teléfono y respeta las leyes de tu
país. Se ofrece sin garantía.
