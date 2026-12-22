# Cómo funciona

    módem ──> md_monitor ──Binder──> RootBridge ──socket──> HunterService ──JNI──> Rayhunter
              (de fábrica)           (root)                 (app)                  (Rust)

Rayhunter lee `/dev/diag`, que solo existe en Qualcomm. MediaTek trae su propio servicio de diagnóstico,
`md_monitor`, y con él se obtienen los mismos mensajes RRC y NAS. Lo que sigue se dedujo observando un
solo teléfono (módem MOLY LR12A), así que puede variar en otros.

## RootBridge

Corre como root con `app_process` y espera en el socket abstracto `mx.rayhunter.mtk.bridge`. Comprueba el
UID de quien se conecta y solo atiende a esta app. Al empezar una sesión:

1. Arranca el servicio con `setprop ctl.start md_monitor`.
2. Crea una sesión con `md_monitor_ctrl --create-session level=2`.
3. Registra su receptor en `vendor.mediatek.hardware.mdmonitor.IMDMonitorService/default` (transacción 2).
   El servicio lo llama con la transacción 1, `MCPReceiver(byte[])`.
4. Se suscribe a un mensaje `EM` cualquiera y activa la captura. El canal con el módem debe estar listo
   antes de pedir mensajes de radio; si no, la petición se pierde sin error.
5. Unos segundos después se suscribe a los canales `OTA`.

Al terminar cierra la sesión y apaga el servicio, salvo que `persist.vendor.mdmmonitor` esté activa.

## Confianza en el puente

El puente escucha en el socket abstracto `mx.rayhunter.mtk.bridge` y solo atiende al UID de esta app
(`RootBridge.java:64-66`). La app no autentica al puente: si otra app instalada en el teléfono abre antes
ese nombre de socket, la app se conectaría a ella y recibiría lecturas falsas (el puente legítimo no
podría iniciarse mientras el nombre esté ocupado). Hace falta una app maliciosa ya instalada en el
teléfono; el puente no envía datos fuera del teléfono. Es una limitación conocida.

| ID | Canal | ID | Canal |
|---|---|---|---|
| 700 | BCCH-BCH (MIB) | 705 | UL-CCCH |
| 701 | BCCH-DL-SCH (SIB) | 706 | UL-DCCH |
| 702 | DL-CCCH | 707 | MCCH |
| 703 | DL-DCCH | 800 | NAS EPS |
| 704 | PCCH | 801 | NAS EPS sin cifrar |

## Formato de los datos

Todo es little endian. Cada paquete:

    u32 0xf4e8cdae | u16 tipo (0xcaac = captura) | u32 longitud | registros

Cada registro es `u8 clase | u32 longitud | datos`, y la clase 2 es un mensaje de radio:

    u32 id de traza | u16 | u16 | parámetros | u32 0x8d9a9a8f | u16 versión | u16 canal | u16 | u16 longitud | mensaje

En las trazas RRC los dos primeros parámetros son el EARFCN (u32) y el PCI (u16).

## Motor

`native/src/lib.rs` envuelve cada mensaje en IPv4, UDP y GSMTAP, lo guarda en el PCAP y lo pasa al
`Harness` de Rayhunter. Si un mensaje NAS va protegido solo en integridad, quita antes esa cabecera,
porque los detectores esperan NAS plano. Los que van cifrados se cuentan como no decodificados.

`native/src/cell.rs` lee lo que la antena cuenta de sí misma, solo para mostrarlo: ancho de banda (MIB),
identidad, redes y límites (SIB1), cifrado (Security Mode Command) y vecinas (Measurement Report). La
potencia, la calidad y el ruido los da la API de telefonía de Android. No interviene en la detección.

El campo de frecuencia de GSMTAP solo tiene 14 bits: en las bandas con EARFCN mayor que 16383, como la 66,
Wireshark muestra 16383.

## Interfaz

`app/assets/ui` es HTML local en un WebView sin acceso a la red. Pide los datos a `MainActivity` y los
inserta siempre como texto, porque parte de lo que se muestra lo decide la antena.
