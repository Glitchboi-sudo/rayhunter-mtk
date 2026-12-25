// SPDX-License-Identifier: GPL-3.0-only
'use strict';
/* Spanish wording for EFF's detectors, keyed by Rayhunter's own identifiers. */
const DETECTORS = {
  imsi_requested: ['Petición de identidad', 'La red pide el IMSI de tu SIM en un momento en que no debería. Es la señal más típica de un capturador de IMSI.'],
  connection_redirect_2g_downgrade: ['Desvío a 2G', 'La antena corta tu conexión y te manda a una celda 2G, donde es fácil interceptar.'],
  lte_sib6_and_7_downgrade: ['Preferencia por 2G o 3G', 'La antena anuncia redes antiguas con más prioridad que LTE.'],
  null_cipher: ['Radio sin cifrar', 'La antena propone no cifrar el enlace de radio (EEA0).'],
  nas_null_cipher: ['Red sin cifrar', 'El núcleo de la red propone no cifrar la señalización (NAS).'],
  incomplete_sib: ['Antena incompleta', 'La antena no anuncia toda la información que una celda normal publica. Puede dar falsos positivos.'],
  diagnostic_analyzer: ['Diagnóstico', 'Anota los mensajes que podrían exponer tu IMSI. No genera alertas; ayuda a entender las demás.'],
  no_nas_messages: ['Sin mensajes de red', 'Avisa si en 5 minutos no llega ningún mensaje NAS. Suele indicar que la SIM no funciona y la grabación no sirve.'],
  test_analyzer: ['Prueba', 'Genera una alerta baja con cada antena que ve. Sirve para comprobar que los avisos llegan; apágalo después.'],
};
const LEVELS = { Low: 'baja', Medium: 'media', High: 'alta', Informational: 'informativo' };
const RANK = { Informational: 0, Low: 1, Medium: 2, High: 3 };

/* LTE band: [band, first EARFCN, last EARFCN, downlink MHz at the first one, MHz from downlink to uplink] */
const BANDS = [[1,0,599,2110,-190],[2,600,1199,1930,-80],[3,1200,1949,1805,-95],[4,1950,2399,2110,-400],[5,2400,2649,869,-45],[7,2750,3449,2620,-120],
  [8,3450,3799,925,-45],[12,5010,5179,729,-30],[13,5180,5279,746,31],[14,5280,5379,758,30],[17,5730,5849,734,-30],[20,6150,6449,791,41],
  [25,8040,8689,1930,-80],[26,8690,9039,859,-45],[28,9210,9659,758,-55],[29,9660,9769,717,null],[30,9770,9869,2350,-45],[38,37750,38249,2570,0],
  [39,38250,38649,1880,0],[40,38650,39649,2300,0],[41,39650,41589,2496,0],[42,41590,43589,3400,0],[43,43590,45589,3600,0],[48,55240,56739,3550,0],
  [66,66436,67335,2110,-400],[71,68586,68935,617,46]];
function band(earfcn) {
  const b = BANDS.find(b => earfcn >= b[1] && earfcn <= b[2]);
  return b ? { name: 'B' + b[0], mhz: Math.round(b[3] + (earfcn - b[1]) / 10), up: b[4] == null ? null : Math.round(b[3] + b[4] + (earfcn - b[1]) / 10) } : { name: 'EARFCN ' + earfcn, mhz: null, up: null };
}

/* Encryption the antenna picked, by its number in the standard. */
const CIPHERS = ['Sin cifrar (EEA0)', 'SNOW 3G (EEA1)', 'AES (EEA2)', 'ZUC (EEA3)'];
const INTEGRITY = ['Ninguna (EIA0)', 'SNOW 3G (EIA1)', 'AES (EIA2)', 'ZUC (EIA3)'];
const quality = dbm => dbm == null ? ['Sin dato', '--idle'] : dbm >= -85 ? ['Excelente', '--ok'] : dbm >= -100 ? ['Buena', '--ok'] : dbm >= -110 ? ['Regular', '--warn'] : ['Débil', '--bad'];

/* CEREG-style registration (from Telephony, igual que LilyGO Estado). */
const REG_STATES = {
  0: 'No registrado',
  1: 'Registrado (local)',
  2: 'Buscando red',
  3: 'Registro rechazado',
  4: 'Desconocido',
  5: 'Roaming',
};
const CELL_TYPES = { serving: 'Servidora', neighbor: 'Vecina (scan)' };
