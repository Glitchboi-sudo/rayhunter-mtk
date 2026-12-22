# Cambios

## 0.2.1

- Corregido: con Wi-Fi el módem LTE dormía y la app se quedaba en "Esperando señal". Ahora lo despierta con
  una consulta DNS por datos móviles tras un minuto en silencio. Se ajusta o apaga en Ajustes, Vigilancia.

## 0.2.0

Primera versión pública.

- Captura LTE en vivo en teléfonos MediaTek con `md_monitor`.
- Los 9 detectores de Rayhunter 0.13.0, con interruptor propio.
- Interfaz con sonar, historial, reportes, reanálisis y exportación a PCAP, NDJSON y ZIP.
- Ficha de cada antena, desde el sonar o las listas de Vigilar.
- Avisos por ntfy, subida a WebDAV, ubicación opcional e indicadores en pantalla.
