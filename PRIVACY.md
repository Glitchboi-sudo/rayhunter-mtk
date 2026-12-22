# Privacidad

**Qué se guarda.** Las grabaciones viven en el almacenamiento privado de la app. Pueden incluir el IMSI,
el identificador temporal de tu SIM, el IMEI y las antenas que usaste, con la hora. Si activas la
ubicación, también tu recorrido. Android no las incluye en sus copias de seguridad.

**Qué sale del teléfono.** Mientras vigilas, y si LTE lleva un minuto en silencio, una consulta DNS de
`example.com` por datos móviles para despertar el módem. No lleva datos tuyos y se apaga en Ajustes,
Vigilancia. Lo demás, solo si lo configuras:

- *ntfy*: el texto de la alerta, que puede nombrar la antena. Quien conozca la dirección puede leerlo.
- *WebDAV*: las grabaciones completas, a tu servidor.
- *Buscar actualizaciones*: una consulta a la API de GitHub, que ve tu dirección IP.

La app no tiene analítica ni publicidad. Las direcciones `http://` se permiten para redes locales y no
van cifradas; la app te avisa. La contraseña de WebDAV se guarda sin cifrar en el almacenamiento privado,
así que alguien con root puede leerla.

**El puente root.** Mientras está activo solo atiende conexiones del usuario Android de esta app. Se
cierra al reiniciar el teléfono.
