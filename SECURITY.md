# Seguridad

Report security issues privately / Reporta fallos de seguridad en privado.

## Alcance

Este documento cubre la app Android, el puente root (`RootBridge`), el motor nativo en Rust y los scripts
de este repositorio. Los detectores y decodificadores vienen de Rayhunter (EFF) en la revisión fijada: los
fallos de esos analizadores se reportan río arriba en
[EFForg/rayhunter](https://github.com/EFForg/rayhunter/issues), siempre que se reproduzcan con su versión
oficial. Este es un proyecto independiente, sin relación con la EFF ni con MediaTek, y se ofrece sin
garantías.

## Cómo reportar

Usa GitHub Private Vulnerability Reporting (Security → Report a vulnerability):

https://github.com/Glitchboi-sudo/rayhunter-mtk/security/advisories/new

No abras un issue público con vulnerabilidades ni adjuntes grabaciones reales (`.pcap`, `.ndjson`, `.zip`):
pueden contener identificadores de tu SIM y tu ubicación. Para problemas no sensibles (fallos de la app,
dudas de uso) usa los issues normales con la plantilla correspondiente.

También puedes escribir a [hello@lab217.com.mx](mailto:hello@lab217.com.mx), aunque el canal preferido es
GitHub.

## Versiones soportadas

Se atienden reportes sobre la rama 0.2.x. Se recomienda usar la última versión publicada (0.2.1); las
versiones anteriores pueden no recibir correcciones.

## Coordinación

Si el reporte es en privado, se procura dar un plazo razonable de hasta 90 días antes de publicar los
detalles, o el que permita la disponibilidad del mantenedor. No hay compromiso de plazos de respuesta ni
de mantenimiento continuo.
