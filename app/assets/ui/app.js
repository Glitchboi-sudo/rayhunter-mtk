// SPDX-License-Identifier: GPL-3.0-only
'use strict';
const $ = id => document.getElementById(id);
/* Text always goes in as text nodes: antennas choose some of what is shown here. */
function h(tag, props, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k in e && k !== 'list') e[k] = v; else e.setAttribute(k, v === true ? '' : v);
  }
  for (const k of kids.flat(9)) if (k != null && k !== false) e.append(k);
  return e;
}
const PATHS = {
  watch: 'M12 12h.01M8.5 15.5a5 5 0 0 1 0-7M15.500 8.500a5 5 0 0 1 0 7M5.600 18.400a9 9 0 0 1 0-12.800M18.400 5.600a9 9 0 0 1 0 12.800',
  list: 'M4 6h16M4 12h16M4 18h10', radar: 'M12 3l7 3v5c0 5-3 8-7 10-4-2-7-5-7-10V6zM9 12l2 2 4-4',
  gear: 'M4 7h9M17 7h3M4 17h3M11 17h9M15 4.500v5M9 14.500v5', back: 'M15 5l-7 7 7 7', next: 'M9 6l6 6-6 6',
  pin: 'M16 3v4l-4 4v7l-4 2v1h12v-1l-4-2v-7l-4-4V3z',
};
function icon(n) {
  const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg'), p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('class', 'ico'); s.setAttribute('aria-hidden', 'true'); p.setAttribute('d', PATHS[n]); s.append(p); return s;
}
const time = ms => new Date(ms).toLocaleTimeString('es', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
const day = ms => { const s = new Date(ms).toLocaleDateString('es', { weekday: 'long', day: 'numeric', month: 'long' }); return s[0].toUpperCase() + s.slice(1); };
const size = b => b >= 1e9 ? (b / 1e9).toFixed(1) + ' GB' : b >= 1e6 ? (b / 1e6).toFixed(1) + ' MB' : Math.max(1, Math.round(b / 1e3)) + ' KB';
const span = ms => { const s = Math.max(0, Math.round(ms / 1000)), m = Math.floor(s / 60), o = Math.floor(m / 60); return o ? o + ' h ' + m % 60 + ' min' : m ? m + ' min ' + s % 60 + ' s' : s + ' s'; };
const plural = (n, one, many) => n + ' ' + (n === 1 ? one : many);

const App = {
  tab: 'watch', seq: 0, waiting: new Map(), next: 1, st: null, cfg: null, cat: null, onlyAlerts: false, visible: true,
  call(method, arg) {
    return new Promise((ok, no) => { const id = this.next++; this.waiting.set(id, [ok, no]); window.Native.call(id, method, arg == null ? '' : String(arg)); });
  },
  answer(id, ok, v) { const w = this.waiting.get(id); this.waiting.delete(id); if (w) ok ? w[0](v) : w[1](new Error(v)); },
  toast(t) { const e = $('toast'); e.textContent = t; e.classList.add('on'); clearTimeout(this.tt); this.tt = setTimeout(() => e.classList.remove('on'), 3200); },
  async run(p, done) { try { const v = await p; if (done) this.toast(typeof done === 'function' ? done(v) : done); return v; } catch (e) { this.toast(e.message); } },
  async start() {
    [this.cfg, this.cat] = await Promise.all([this.call('config'), this.call('catalog')]);
    matchMedia('(prefers-color-scheme:light)').addEventListener('change', () => this.theme());
    this.theme(); this.go('watch'); this.poll();
  },
  theme() {
    const t = this.cfg.theme === 'system' ? (matchMedia('(prefers-color-scheme:light)').matches ? 'light' : 'dark') : this.cfg.theme;
    document.documentElement.dataset.theme = t;
    document.documentElement.toggleAttribute('data-blind', this.cfg.colorblind_mode);
    this.call('bars', t); Scope.draw();
  },
  resume() { this.visible = true; if (this.cfg) { clearTimeout(this.timer); this.poll(); if (this.tab !== 'watch' && $('sheet').hidden && !(document.activeElement instanceof HTMLInputElement)) this.go(this.tab, true); } },
  pause() { this.visible = false; clearTimeout(this.timer); },
  back() {
    const d = document.querySelector('.dialog'); if (d) { d.remove(); return true; }
    if (!$('sheet').hidden) { $('sheet').hidden = true; Antenna.key = null; if (this.tab === 'recordings') this.go('recordings', true); return true; }
    if (this.tab !== 'watch') { this.go('watch'); return true; }
    return false;
  },
  async poll() {
    clearTimeout(this.timer);
    try {
      const s = await this.call('state', this.seq); this.st = s;
      const fresh = this.seq ? s.recent : s.recent.slice(-1); this.seq = s.seq;
      this.log = s.messages ? (this.log || []).concat(s.recent).slice(-80) : [];
      Antenna.update();
      if (this.tab === 'watch') { Watch.update(); fresh.slice(-12).forEach((m, i) => Scope.ping(m, i * 90)); }
      const n = s.alerts.length, t = document.querySelector('nav button'); if (t) t.lastChild.textContent = n && this.tab !== 'watch' ? 'Vigilar (' + n + ')' : 'Vigilar';
    } catch (e) { this.toast(e.message); }
    if (this.visible) this.timer = setTimeout(() => this.poll(), 700);
  },
  go(tab, keep) {
    const top = keep ? $('view').scrollTop : 0; this.tab = tab;
    $('tabs').replaceChildren(...[['watch', 'Vigilar', 'watch'], ['marks', 'Marcados', 'pin'], ['recordings', 'Grabaciones', 'list'], ['detectors', 'Detectores', 'radar'], ['settings', 'Ajustes', 'gear']]
      .map(([id, name, i]) => h('button', { 'aria-current': id === tab ? 'page' : null, onclick: () => this.go(id) }, icon(i), h('span', {}, name))));
    Promise.resolve({ watch: Watch, marks: Marked, recordings: Recordings, detectors: Detectors, settings: Settings }[tab].show()).then(() => { $('view').scrollTop = top; }, e => this.toast(e.message));
  },
  async save(change) {
    const before = JSON.stringify(this.cfg); change(this.cfg);
    try {
      const r = await this.call('saveConfig', JSON.stringify(this.cfg));
      if (r === 'restarted') this.toast('Guardado. Empezó una grabación nueva con estos ajustes');
      return true;
    } catch (e) { this.cfg = JSON.parse(before); this.toast(e.message); return false; }
  },
  sheet(title, ...body) {
    Antenna.key = null;
    $('sheet').replaceChildren(h('div', { className: 'top' }, h('button', { 'aria-label': 'Volver', onclick: () => this.back() }, icon('back')), h('strong', {}, title)), ...body.filter(Boolean));
    $('sheet').hidden = false; $('sheet').scrollTop = 0;
  },
  ask(title, text, action, danger) {
    return new Promise(done => {
      const end = v => { d.remove(); done(v); };
      const d = h('div', { className: 'dialog' }, h('div', { role: 'alertdialog', 'aria-label': title }, h('h2', {}, title), h('p', { className: 'muted' }, text),
        h('div', { className: 'row' }, h('button', { className: 'btn', onclick: () => end(false) }, 'Cancelar'), h('button', { className: 'btn ' + (danger ? 'danger' : 'main'), onclick: () => end(true) }, action))));
      document.body.append(d);
    });
  },
};

const name = key => (DETECTORS[key] || [((App.cat.analyzers.find(a => a.key === key) || {}).name) || key])[0];
function alertCard(key, level, message, ms, where) {
  return h('div', { className: 'alert l' + RANK[level] }, h('h3', {}, name(key), ' ', h('span', { className: 'lvl' }, level === 'Informational' ? '' : LEVELS[level])),
    h('p', { className: 'small muted' }, time(ms) + (where || '')), h('p', { className: 'small' }, message));
}

/* Rebuilds a block only when its data changed, so nothing jumps under the finger. */
function block(keys, id, data, make) { const k = JSON.stringify(data); if (keys[id] === k) return; keys[id] = k; $(id).replaceChildren(...[make()].flat(9).filter(Boolean)); }
const chevron = () => { const i = icon('next'); i.setAttribute('class', 'ico chev'); return i; };

const Watch = {
  show() {
    const lvl = App.cfg.ui_level, pic = lvl === 2 ? 'orca.gif' : lvl === 3 ? 'eff.png' : null;
    $('view').replaceChildren(
      h('section', { id: 'hero', className: lvl === 4 ? 'fill' : '' },
        h('div', { id: 'scope' }, h('canvas', { role: 'img', 'aria-label': 'Antenas vistas alrededor del teléfono' }), pic && h('img', { src: pic, alt: '' })),
        h('p', { id: 'hint', hidden: true }, 'Toca una antena para ver sus datos'),
        h('p', { id: 'status', role: 'status' }), h('p', { id: 'why', className: 'muted' }),
        h('div', { className: 'row' }, h('button', { id: 'toggle', className: 'btn main', onclick: () => this.toggle() }),
          h('button', { id: 'fresh', className: 'btn', onclick: () => App.run(App.call('newRecording'), 'Empezó una grabación nueva') }, 'Nueva grabación'))),
      h('div', { id: 'notes' }), h('div', { id: 'alerts' }), h('div', { id: 'cell' }), h('div', { id: 'seen' }),
      h('details', { id: 'live' }, h('summary', {}, 'Mensajes en vivo'), h('div', { className: 'panel msgs' })));
    this.keys = {}; Scope.mount(document.querySelector('#scope canvas')); if (App.st) this.update();
  },
  async toggle() { $('toggle').disabled = true; await App.run(App.call('toggle')); setTimeout(() => { const t = $('toggle'); if (t) t.disabled = false; App.poll(); }, 500); },
  block(id, data, make) { block(this.keys, id, data, make); },
  update() {
    const s = App.st, on = s.phase === 'LISTENING' || s.phase === 'STARTING', now = Date.now();
    const quiet = on && s.phase === 'LISTENING' && !s.messages, stale = s.messages && now - s.lastMessageAt > 3e5;
    const [title, why, color] = s.phase === 'STARTING' ? ['Preparando', s.detail, '--brand']
      : s.phase === 'NEEDS_BRIDGE' ? ['Falta el puente root', 'La app necesita una pieza con root para leer el módem.', '--warn']
      : s.phase === 'FAILED' ? ['Se detuvo', s.detail, '--bad'] : !on ? ['Apagado', 'Ahora mismo no se está detectando nada.', '--idle']
      : quiet ? ['Esperando señal', App.cfg.wake_lte_secs ? 'Aún no llegan mensajes LTE. Si tarda más de un minuto, revisa que los datos móviles estén encendidos.' : 'Aún no llegan mensajes LTE. Con Wi-Fi el módem duerme; puedes despertarlo desde Ajustes.', '--idle']
      : s.worst > 1 ? ['Actividad sospechosa', plural(s.alerts.length, 'alerta', 'alertas') + ' en esta grabación.', '--bad']
      : s.worst ? ['Aviso leve', 'Suele ser un falso positivo. Revisa el detalle abajo.', '--warn']
      : ['Sin alertas', 'Vigilando desde hace ' + span(now - s.startedAt) + '.', '--ok'];
    $('hero').style.setProperty('--status', 'var(' + color + ')'); $('status').textContent = title; $('why').textContent = why;
    $('toggle').textContent = on ? 'Detener' : 'Empezar a vigilar'; $('toggle').className = 'btn' + (on ? '' : ' main'); $('fresh').hidden = !s.recording;
    $('hint').hidden = !s.cells.length; Scope.set(s.cells, on ? s.cell : null);
    this.block('notes', [s.phase, stale], () => s.phase === 'NEEDS_BRIDGE' ? h('div', { className: 'note' },
      h('p', {}, 'Conecta el teléfono a la PC y ejecuta esto en la carpeta del proyecto. Hace falta una vez después de cada reinicio.'), h('code', {}, 'tools/start-bridge.sh'),
      h('button', { className: 'btn', onclick: () => App.run(App.call('copy', 'tools/start-bridge.sh'), 'Copiado') }, 'Copiar'))
      : on && stale ? h('div', { className: 'note' }, h('p', {}, 'Llevas más de 5 minutos sin mensajes LTE. Puede ser que el teléfono esté inactivo, sin cobertura o en 2G/3G, donde Rayhunter no detecta nada.')) : null);
    this.block('alerts', s.alerts, () => s.alerts.length ? [h('h2', {}, 'Alertas'), h('div', { className: 'panel' }, s.alerts.slice(0, 30).map(a =>
      alertCard(a.key, a.level, a.message, a.time, a.earfcn >= 0 ? ', antena ' + band(a.earfcn).name + ' PCI ' + a.pci : '')))] : null);
    const c = s.cell, has = on && c.pci != null;
    this.block('cell', [has, c, s.signal, s.messages, s.undecoded, s.operator], () => {
      if (!has) return null;
      const b = band(c.earfcn), q = s.signal == null ? 0 : Math.min(100, Math.max(4, (s.signal + 125) / 60 * 100));
      const fact = (k, v) => h('div', {}, h('span', {}, k), h('strong', {}, v == null ? 'Sin dato' : v));
      return [h('h2', {}, 'Tu antena'), h('div', { className: 'panel' }, h('button', { className: 'cell', 'aria-label': 'Ver todos los datos de tu antena', onclick: () => Antenna.open(c.earfcn + '/' + c.pci) }, h('div', {}, h('b', {}, s.operator || 'Operador desconocido'),
        h('p', { className: 'small muted' }, b.name + (b.mhz ? ', ' + b.mhz + ' MHz' : ''))), h('div', { className: 'dbm' }, s.signal == null ? 'Sin dato' : s.signal, s.signal != null && h('span', {}, ' dBm')),
        h('div', { className: 'bar' }, h('i', { style: 'width:' + q + '%' }))),
        h('div', { className: 'facts' }, fact('Red', c.plmn || (c.mcc && c.mnc ? c.mcc + '-' + c.mnc : null)), fact('Registro', c.regState == null ? null : (REG_STATES[c.regState] || c.regState)),
          fact('RAT', c.rat), fact('RSSI', c.rssi == null ? null : c.rssi + ' dBm'), fact('Zona (TAC)', c.tac), fact('PCI', c.pci),
          fact('Estación', c.enodeb != null ? c.enodeb + '-' + (c.sector != null ? c.sector : (c.cid & 255)) : c.cid == null ? null : (c.cid >>> 8) + '-' + (c.cid & 255)),
          fact('Analizados', s.messages - s.undecoded), fact('Sin decodificar', s.undecoded)),
        h('button', { className: 'item', style: 'border-top:1px solid var(--line)', onclick: () => Antenna.open(c.earfcn + '/' + c.pci) }, h('div', {}, h('p', { className: 't' }, 'Ver todos los datos')), chevron()))];
    });
    const others = s.cells.filter(x => !(x.pci === c.pci && x.earfcn === c.earfcn)).reverse();
    this.block('seen', others.map(x => [x.pci, x.earfcn, x.last]), () => others.length ? [h('h2', {}, 'Otras antenas que usaste'), h('div', { className: 'panel' }, others.slice(0, 12).map(x =>
      h('button', { className: 'item', onclick: () => Antenna.open(x.earfcn + '/' + x.pci) }, h('div', {}, h('p', { className: 't' }, band(x.earfcn).name + ', PCI ' + x.pci + (x.marked ? ' · Marcada' : '')), h('p', { className: 's' }, x.cid == null ? 'Identidad no recibida' : 'Estación ' + (x.cid >>> 8) + '-' + (x.cid & 255) + ', red ' + x.plmn)),
        h('span', { className: 'num' }, time(x.last)), chevron())))] : null);
    if ($('live').open || !this.keys.live) {
      this.keys.live = 1; const l = (App.log || []).slice().reverse();
      document.querySelector('#live .msgs').replaceChildren(...(l.length ? l.map(m => h('div', { className: (m.up ? 'up' : 'dn') + (m.skipped ? ' sk' : '') }, h('i', {}, m.up ? '↑' : '↓'),
        h('span', {}, time(m.time)), h('span', {}, m.channel + (m.skipped ? ' (cifrado o ilegible)' : '')), h('span', {}, m.size + ' B'))) : [h('p', { className: 'muted' }, 'Todavía no hay mensajes.')]));
    }
  },
};

/* Everything known about one antenna. Stays live while it is open. */
const Antenna = {
  key: null, keys: {}, points: [],
  find() { return App.st && App.st.cells.find(c => c.earfcn + '/' + c.pci === this.key); },
  open(key) {
    const c = App.st.cells.find(x => x.earfcn + '/' + x.pci === key); if (!c) return;
    App.sheet('Antena', h('div', { id: 'aTop' }), h('div', { className: 'panel' }, h('canvas', { id: 'trend', role: 'img', 'aria-label': 'Señal a lo largo del tiempo' }), h('div', { className: 'legend', id: 'aLegend' })),
      h('div', { id: 'aSignal' }), h('div', { id: 'aAlerts' }), h('div', { id: 'aSafe' }), h('div', { id: 'aWho' }), h('div', { id: 'aRadio' }), h('div', { id: 'aUse' }), h('div', { id: 'aNear' }),
      h('div', { id: 'aMarkActs', style: 'display:flex;gap:10px;margin-top:28px;flex-wrap:wrap' }),
      h('button', { className: 'btn', style: 'width:100%', onclick: () => App.run(App.call('copy', this.text()), 'Datos copiados') }, 'Copiar los datos'));
    this.key = key; this.keys = {}; this.points = []; this.update(); $('sheet').scrollTop = 0;
  },
  /* [label, value, explanation]; what the antenna has not said is left out. */
  rows(c) {
    const b = band(c.earfcn), yes = v => v == null ? null : v ? 'Sí' : 'No', named = (list, v) => v == null ? null : list[v] || 'Desconocido (' + v + ')';
    return {
      safe: [['Cifrado de radio', named(CIPHERS, c.cipher), c.cipher === 0 ? 'Lo que envías por esta antena viaja sin proteger.' : 'Protege lo que viaja entre tu teléfono y la antena.'],
        ['Integridad', named(INTEGRITY, c.integrity), 'Impide que alteren los mensajes de control.'],
        ['Acceso restringido', yes(c.barred), c.barred ? 'La antena pide que los teléfonos no se conecten a ella.' : 'Acepta teléfonos con normalidad.'],
        ['Grupo cerrado', yes(c.closed), 'Una antena de grupo cerrado solo admite a ciertos usuarios.']],
      who: [['Operador', c.operator], ['Red (MCC-MNC)', c.plmn], ['MCC', c.mcc, 'País (módem).'], ['MNC', c.mnc, 'Operador (módem).'],
        ['Redes que comparte', c.plmns && c.plmns.length > 1 ? c.plmns.join(', ') : null, 'Varios operadores usan esta misma antena.'],
        ['Identidad (CID)', c.cid], ['Estación (eNB)', c.enodeb != null ? c.enodeb : c.cid == null ? null : c.cid >>> 8, 'La torre. Varias antenas pueden pertenecer a la misma.'],
        ['Sector', c.sector != null ? c.sector : c.cid == null ? null : c.cid & 255, 'La cara de la torre que te atiende.'],
        ['Zona (TAC)', c.tac, 'Grupo de antenas donde la red te busca.'], ['PCI', c.pci, 'Código corto que la distingue de sus vecinas.'],
        ['Estado de registro', c.regState == null ? null : (REG_STATES[c.regState] || c.regState), 'Como CEREG en wardriving: 1 local, 5 roaming, 2 buscando…']],
      radio: [['Tecnología (RAT)', c.rat], ['Tipo de celda', c.cellType ? CELL_TYPES[c.cellType] || c.cellType : null],
        ['Banda', b.name + (c.band && 'B' + c.band !== b.name ? ' (anuncia B' + c.band + ')' : '')], ['Banda (nº)', c.band],
        ['Bajada', (c.dlMhz != null ? c.dlMhz : b.mhz) && (c.dlMhz != null ? c.dlMhz : b.mhz) + ' MHz', 'De la antena a tu teléfono.'],
        ['Subida', (c.ulMhz != null ? c.ulMhz : b.up) && (c.ulMhz != null ? c.ulMhz : b.up) + ' MHz', 'De tu teléfono a la antena.'],
        ['RSSI', c.rssi == null ? null : c.rssi + ' dBm', 'Potencia total recibida (módem).'],
        ['Ancho de banda', c.bandwidth && c.bandwidth + ' MHz', 'Cuanto más ancho, más velocidad posible.'], ['Modo', c.tdd == null ? null : c.tdd ? 'TDD' : 'FDD', c.tdd ? 'Sube y baja por turnos en la misma frecuencia.' : 'Sube y baja en frecuencias distintas.'],
        ['EARFCN', c.earfcn, 'Número exacto del canal.'], ['Señal mínima', c.minimum == null ? null : c.minimum + ' dBm', 'Por debajo de esto el teléfono no la elige.'],
        ['Potencia máxima permitida', c.power == null ? null : c.power + ' dBm', 'Tope que impone a tu teléfono.'], ['Bloques que anuncia', c.sibs && 'SIB ' + c.sibs.join(', '), 'Información que publica. Una antena falsa suele anunciar pocos.']],
      use: [['Conectado a ella', c.served ? span(c.served) : null, 'Tiempo aproximado mientras vigilas.'], ['Vista por primera vez', time(c.first)], ['Último mensaje', time(c.last)], ['Veces que la usaste', c.visits], ['Mensajes', c.messages],
        ['Conexiones', c.connections || 0], ['Conexiones rechazadas', c.rejects || 0]],
    };
  },
  text() { const c = this.find(); return c ? Object.values(this.rows(c)).flat().filter(r => r[1] != null && r[1] !== '').map(r => r[0] + ': ' + r[1]).concat(c.signal == null ? [] : ['Señal: ' + c.signal + ' dBm']).join('\n') : ''; },
  async update() {
    const c = this.key && this.find(); if (!c) return;
    const me = App.st.recording && App.st.cell.pci === c.pci && App.st.cell.earfcn === c.earfcn, b = band(c.earfcn), [word, color] = quality(c.signal), r = this.rows(c);
    const chip = (t, v) => h('span', { className: 'chip', style: v ? '--c:var(' + v + ')' : '' }, t), alerts = App.st.alerts.filter(a => a.pci === c.pci && a.earfcn === c.earfcn);
    const kv = (id, title, list) => block(this.keys, id, list, () => { const l = list.filter(x => x[1] != null && x[1] !== ''); return l.length ? [h('h2', {}, title), h('div', { className: 'panel' }, l.map(([k, v, s]) => h('div', { className: 'kv' }, h('div', {}, h('span', {}, k), h('strong', {}, typeof v === 'string' ? v.replace(/(\d)-(\d)/g, '$1\u2011$2') : v)), s && h('p', {}, s))))] : null; });
    block(this.keys, 'aTop', [c.signal, me, c.operator, c.cipher, c.barred, alerts.length], () => [h('div', { className: 'big', style: '--q:var(' + color + ')' }, h('div', {}, h('p', { className: 'muted' }, c.operator || (c.plmn ? 'Red ' + c.plmn : 'Red sin identificar')), h('h1', {}, b.name + ', PCI ' + c.pci)),
      h('div', { className: 'dbm' }, c.signal == null ? '' : c.signal, c.signal != null && h('span', {}, ' dBm'))),
      h('div', { style: 'margin:0 4px 10px' }, chip(me ? 'En uso ahora' : 'Ya no la usas', me ? '--brand' : '--muted'), alerts.length ? chip(plural(alerts.length, 'alerta', 'alertas'), '--bad') : chip('Sin alertas', '--ok'),
        c.cipher === 0 && chip('Sin cifrar', '--bad'), c.cipher > 0 && chip('Cifrada', '--ok'), c.barred && chip('Acceso restringido', '--warn'), c.marked && chip('Marcada', '--warn'))]);
    const meters = c.advance == null ? null : Math.round(c.advance * 78.12);
    block(this.keys, 'aSignal', [c.signal, c.rsrq, c.sinr, c.cqi, meters], () => { const f = (k, v, u, s) => v == null ? null : h('div', {}, h('span', {}, k), h('strong', {}, v + u), h('p', { className: 's' }, s));
      const l = [f('RSSI', c.rssi, ' dBm', 'Total recibido'), f('Potencia (RSRP)', c.signal ?? c.rsrp, ' dBm', word), f('Calidad (RSRQ)', c.rsrq, ' dB', c.rsrq >= -10 ? 'Buena' : c.rsrq >= -15 ? 'Regular' : 'Mala'), f('Señal a ruido', c.sinr, ' dB', c.sinr >= 13 ? 'Buena' : c.sinr >= 0 ? 'Regular' : 'Mala'),
        f('Canal (CQI)', c.cqi, ' de 15', 'Lo que tu teléfono reporta'), f('Distancia', meters, ' m', 'Estimada por el retardo')].filter(Boolean); return l.length ? [h('h2', {}, me ? 'Señal ahora' : 'Última señal'), h('div', { className: 'panel' }, h('div', { className: 'facts four', style: 'border:0' }, l))] : null; });
    block(this.keys, 'aAlerts', alerts, () => alerts.length ? [h('h2', {}, 'Alertas en esta antena'), h('div', { className: 'panel' }, alerts.slice(0, 20).map(a => alertCard(a.key, a.level, a.message, a.time)))] : null);
    kv('aSafe', 'Seguridad', r.safe); kv('aWho', 'Identidad', r.who); kv('aRadio', 'Radio', r.radio); kv('aUse', 'Actividad', r.use);
    block(this.keys, 'aNear', [c.neighbors, c.neighborsAt], () => c.neighbors && c.neighbors.length ? [h('h2', {}, 'Vecinas que mide tu teléfono'), h('div', { className: 'panel' }, c.neighbors.map(n => h('div', { className: 'near' }, h('span', {}, 'PCI ' + n.pci),
      h('div', { className: 'bar' }, h('i', { style: 'width:' + (n.signal == null ? 0 : Math.min(100, Math.max(4, (n.signal + 125) / 60 * 100))) + '%' })), h('span', { className: 'num' }, n.signal == null ? 'Sin dato' : n.signal + ' dBm')))),
      h('p', { className: 'small muted', style: 'margin:8px 4px 0' }, 'Medidas a las ' + time(c.neighborsAt))] : null);
    const key = this.key, marks = await App.call('marks').catch(() => []), ent = marks.find(m => m.key === key);
    const acts = $('aMarkActs');
    if (acts) acts.replaceChildren(
      h('button', { className: 'btn', style: 'flex:1', onclick: () => this.toggleMark(!!ent?.user) }, ent?.user ? 'Quitar tu marca' : 'Marcar antena'),
      ent?.alerts?.length ? h('p', { className: 'small muted', style: 'width:100%;margin:0' }, plural(ent.alerts.length, 'alerta guardada', 'alertas guardadas') + ' en Marcados') : null);
    const p = await App.call('history', key).catch(() => []); if (this.key !== key) return;
    if (p.length !== this.points.length || !this.drawn || (p.length && p[p.length - 1][0] !== this.points[this.points.length - 1][0])) { this.points = p; this.draw(c); }
  },
  async toggleMark(userOn) {
    const key = this.key; if (!key) return;
    await App.run(App.call('mark', JSON.stringify({ key, on: !userOn })), userOn ? 'Marca quitada' : 'Antena marcada');
    this.update();
  },
  draw(c) {
    const e = $('trend'); if (!e) return; this.drawn = true;
    const k = devicePixelRatio, w = e.clientWidth, H = e.clientHeight, x = e.getContext('2d'), css = getComputedStyle(document.documentElement), v = n => css.getPropertyValue(n).trim(), p = this.points;
    e.width = w * k; e.height = H * k; x.scale(k, k); x.font = '13px "sans-serif-condensed",Roboto,sans-serif';
    const vals = p.map(q => q[1]), hi = Math.max(-70, ...vals) + 4, lo = Math.min(-110, ...vals) - 4, L = 46, Y = d => 12 + (hi - d) / (hi - lo) * (H - 24);
    x.lineWidth = 1;
    for (const d of [-80, -100, -120]) if (d < hi && d > lo) { x.strokeStyle = v('--line'); x.beginPath(); x.moveTo(L, Y(d)); x.lineTo(w - 16, Y(d)); x.stroke(); x.fillStyle = v('--muted'); x.fillText(d, 14, Y(d) + 4); }
    const note = t => $('aLegend').replaceChildren(...t.map(s => h('span', {}, s)));
    if (p.length < 2) { x.fillStyle = v('--muted'); x.textAlign = 'center'; x.fillText('Aún no hay suficientes mediciones', w / 2 + 14, H / 2 + 22); note(['La señal se mide cada 5 segundos mientras la usas']); return; }
    const t0 = p[0][0], t1 = p[p.length - 1][0], X = t => L + (t - t0) / (t1 - t0) * (w - L - 26);
    x.strokeStyle = v('--brand'); x.lineWidth = 2.5; x.lineJoin = x.lineCap = 'round'; x.beginPath();
    /* A gap means another antenna was in use: do not draw a line across it. */
    p.forEach((q, i) => i && q[0] - p[i - 1][0] < 12e3 ? x.lineTo(X(q[0]), Y(q[1])) : x.moveTo(X(q[0]), Y(q[1]))); x.stroke();
    x.fillStyle = v('--brand'); x.beginPath(); x.arc(X(t1), Y(p[p.length - 1][1]), 5, 0, 7); x.fill();
    note([time(t0) + ' a ' + time(t1), 'Peor ' + c.lowest + ', mejor ' + c.best + ' dBm']);
  },
};

const Marked = {
  async show() {
    const items = await App.call('marks');
    const row = m => {
      const cell = m.cell || {}, parts = (m.key || '').split('/'), earfcn = cell.earfcn ?? +parts[0], pci = cell.pci ?? +parts[1];
      const b = band(earfcn), alerts = m.alerts || [];
      const sub = [m.user && 'Tu marca', alerts.length && plural(alerts.length, 'alerta', 'alertas')].filter(Boolean).join(' · ')
        || 'Sin detalle';
      return h('button', { className: 'item', onclick: () => { if (App.st?.cells?.find(c => c.earfcn + '/' + c.pci === m.key)) Antenna.open(m.key); else this.detail(m); } },
        h('div', {}, h('p', { className: 't' }, b.name + ', PCI ' + pci), h('p', { className: 's' }, sub)));
    };
    const panel = kids => h('div', { className: 'panel' }, kids);
  $('view').replaceChildren(h('h1', {}, 'Marcados'),
      h('p', { className: 'muted', style: 'margin-bottom:16px' }, 'Se guardan en el teléfono (sin CSV). Las alertas se añaden solas; puedes marcar antenas a mano.'),
      items.length ? panel(items.map(row)) : h('div', { className: 'empty' }, h('b', {}, 'Nada marcado aún'), 'Las alertas y tus marcas aparecerán aquí.'),
      h('h2', {}, 'En el dispositivo'),
      panel(
        h('p', { className: 'small muted', style: 'margin:8px 4px' }, 'Archivo principal: captures/marks.json · Espejo: marks-export-latest.json'),
        h('button', { className: 'item', onclick: async () => { const r = await App.run(App.call('exportMarks'), 'Copia guardada'); if (r) this.toast(r.name + ' en captures'); } }, h('div', {}, h('p', { className: 't' }, 'Guardar copia fechada'), h('p', { className: 's' }, 'Otro JSON en captures/, además del archivo principal.'))),
        h('button', { className: 'item', onclick: () => App.run(App.call('shareMark', ''), null) }, h('div', {}, h('p', { className: 't' }, 'Compartir…'), h('p', { className: 's' }, 'Opcional; el original sigue en el teléfono.')))));
  },
  detail(m) {
    const cell = m.cell || {}, lines = [];
    if (m.user) lines.push(['Marcada por ti', time(m.userAt)]);
    (m.alerts || []).slice().reverse().forEach(a => lines.push([a.detector + ' (' + a.level + ')', time(a.time) + (a.lat != null ? ', ' + a.lat + ', ' + a.lon : '')]));
    App.sheet('Marcado', h('div', { className: 'panel' }, lines.map(([k, v]) => h('div', { className: 'kv' }, h('span', {}, k), h('strong', {}, v)))),
      cell.plmn && h('p', { className: 'muted' }, 'Red ' + cell.plmn + ', TAC ' + cell.tac),
      h('button', { className: 'btn danger', style: 'width:100%;margin-top:20px', onclick: async () => {
        if (await App.ask('¿Quitar de Marcados?', 'Borra este registro del teléfono.', 'Quitar', true)) {
          await App.run(App.call('removeMark', m.key), 'Quitado'); App.back(); this.show();
        }
      } }, 'Quitar de Marcados'));
  },
  toast: t => App.toast(t),
};

const Recordings = {
  async show() {
    const all = await App.call('recordings'), list = App.onlyAlerts ? all.filter(r => r.max > 0) : all, days = new Map();
    for (const r of list) { const d = day(r.start || r.stop); if (!days.has(d)) days.set(d, []); days.get(d).push(r); }
    if (App.tab !== 'recordings') return;
    const seg = (t, v) => h('button', { 'aria-pressed': String(App.onlyAlerts === v), onclick: () => { App.onlyAlerts = v; this.show(); } }, t);
    $('view').replaceChildren(h('h1', {}, 'Grabaciones'), h('p', { className: 'muted', style: 'margin-bottom:16px' }, plural(all.length, 'grabación', 'grabaciones') + ', ' + size(all.reduce((n, r) => n + r.size, 0))),
      h('div', { className: 'seg' }, seg('Todas', false), seg('Con alertas', true)),
      ...(list.length ? [...days].flatMap(([d, rs]) => [h('h2', {}, d), h('div', { className: 'panel' }, rs.map(r => this.item(r)))])
        : [h('div', { className: 'empty' }, h('b', {}, App.onlyAlerts ? 'Ninguna grabación con alertas' : 'Sin grabaciones'), App.onlyAlerts ? '' : 'Cada vez que vigilas se guarda una aquí.')]),
      ...(all.length ? [h('button', { className: 'btn danger', style: 'width:100%;margin-top:28px', onclick: () => this.wipe(all.length) }, 'Borrar todas')] : []));
  },
  item(r) {
    return h('button', { className: 'item', onclick: () => this.open(r) }, h('span', { className: 'dot l' + (r.max || 0) + (r.max == null ? ' none' : '') }),
      h('div', {}, h('p', { className: 't' }, r.start ? time(r.start) : r.name.replace('_', ' ')), h('p', { className: 's' }, (r.live ? 'Grabando ahora' : r.start ? 'Duró ' + span(r.stop - r.start) : 'Versión anterior') + (r.uploaded ? ', subida a WebDAV' : ''))),
      h('div', { style: 'text-align:right' }, h('p', { className: r.max ? 'lvl l' + r.max : 'num' }, r.alerts ? plural(r.alerts, 'alerta', 'alertas') : r.max == null ? 'Sin analizar' : 'Sin alertas'), h('p', { className: 'num' }, size(r.size))));
  },
  async open(r) {
    const rows = r.report ? await App.run(App.call('report', r.name)) : [], meta = rows && rows[0], keys = meta ? meta.analyzers.map(a => a.key) : [], events = [], skipped = new Map(); let nSkipped = 0;
    if (!rows) return;
    for (const row of rows.slice(1)) {
      if (row.skipped_message_reason) { nSkipped++; const m = row.skipped_message_reason.replace(/^in packet \d+, /, ''); skipped.set(m, (skipped.get(m) || 0) + 1); }
      (row.events || []).forEach((e, i) => { if (e) events.push({ key: keys[i], level: e.event_type, message: e.message, ms: Date.parse(row.packet_timestamp) }); });
    }
    const warn = events.filter(e => e.level !== 'Informational'), info = events.filter(e => e.level === 'Informational');
    const share = async kind => { if (await App.ask('Contiene datos personales', 'Puede incluir identificadores de tu SIM y tu teléfono, y las antenas donde estuviste. Compártela solo con alguien de confianza.', 'Compartir')) App.run(App.call('share', JSON.stringify({ name: r.name, kind }))); };
    const fact = (k, v) => h('div', {}, h('span', {}, k), h('strong', {}, v));
    App.sheet(r.start ? day(r.start) + ', ' + time(r.start) : r.name.replace('_', ' '),
      h('div', { className: 'panel' }, h('div', { className: 'facts', style: 'border:0' }, fact('Duración', r.live ? 'En curso' : r.start ? span(r.stop - r.start) : 'Sin dato'), fact('Mensajes', r.messages == null ? 'Sin dato' : r.messages), fact('Tamaño', size(r.size)))),
      !r.report && h('div', { className: 'note' }, h('p', {}, 'Esta grabación no tiene reporte. Analízala para ver si hay alertas.')),
      r.report && h('h2', {}, warn.length ? 'Alertas' : 'Sin alertas'), warn.length > 0 && h('div', { className: 'panel' }, warn.slice(0, 200).map(e => alertCard(e.key, e.level, e.message, e.ms))),
      info.length > 0 && h('details', {}, h('summary', {}, 'Eventos informativos (' + info.length + ')'), h('div', { className: 'panel' }, info.slice(0, 200).map(e => alertCard(e.key, e.level, e.message, e.ms)))),
      nSkipped > 0 && h('details', {}, h('summary', {}, 'Mensajes sin decodificar (' + nSkipped + ')'), h('div', { className: 'panel' }, [...skipped].map(([m, n]) => h('div', { className: 'item' }, h('div', {}, h('p', { className: 's' }, m)), h('span', { className: 'num' }, n))))),
      meta && h('details', {}, h('summary', {}, 'Detectores usados (' + keys.length + ')'), h('div', { className: 'panel' }, meta.analyzers.map(a => h('div', { className: 'item' }, h('div', {}, h('p', { className: 't' }, name(a.key)), h('p', { className: 's' }, a.name)), h('span', { className: 'num' }, 'v' + a.version))))),
      h('h2', {}, 'Compartir'), h('div', { className: 'panel' }, [['pcap', 'Mensajes (PCAP)', 'Se abre con Wireshark'], ['ndjson', 'Reporte (NDJSON)', 'El formato de análisis de Rayhunter'], ['zip', 'Todo (ZIP)', r.gps ? 'Mensajes, reporte y ubicación' : 'Mensajes y reporte']]
        .filter(([k]) => k !== 'ndjson' || r.report).map(([k, t, s]) => h('button', { className: 'item', onclick: () => share(k) }, h('div', {}, h('p', { className: 't' }, t), h('p', { className: 's' }, s))))),
      !r.live && h('div', { className: 'row', style: 'margin-top:24px' },
        h('button', { className: 'btn', onclick: async e => { e.target.disabled = true; const v = await App.run(App.call('reanalyze', r.name), v => 'Analizados ' + plural(v.messages, 'mensaje', 'mensajes') + ', ' + plural(v.alerts, 'alerta', 'alertas')); e.target.disabled = false; if (v) this.open((await App.call('recordings')).find(x => x.name === r.name)); } }, 'Volver a analizar'),
        h('button', { className: 'btn danger', onclick: async () => { if (await App.ask('¿Borrar esta grabación?', 'No se puede recuperar.', 'Borrar', true)) { await App.run(App.call('delete', r.name), 'Grabación borrada'); App.back(); } } }, 'Borrar')));
  },
  async wipe(n) { if (await App.ask('¿Borrar ' + plural(n, 'grabación', 'grabaciones') + '?', 'No se pueden recuperar. La que esté en curso se conserva.', 'Borrar todas', true)) { await App.run(App.call('deleteAll'), 'Grabaciones borradas'); this.show(); } },
};

function toggle(title, help, on, change) {
  const i = h('input', { type: 'checkbox', role: 'switch', checked: on, 'aria-label': title, onchange: async () => { if (await change(i.checked) === false) i.checked = !i.checked; } });
  return h('div', { className: 'item' }, h('div', {}, h('p', { className: 't' }, title), help && h('p', { className: 's' }, help)), h('span', { className: 'sw' }, i, h('i')));
}

const Detectors = {
  show() {
    const by = {}; for (const a of (App.st ? App.st.alerts : [])) by[a.key] = (by[a.key] || 0) + 1;
    const on = a => { const v = App.cfg.analyzers[a.key]; return v == null ? a.default_enabled : v; };
    const extra = ['diagnostic_analyzer', 'no_nas_messages', 'test_analyzer'];
    const item = a => toggle(name(a.key), (DETECTORS[a.key] || [0, a.description])[1] + (by[a.key] ? ' Alertas en esta grabación: ' + by[a.key] + '.' : ''), on(a), v => App.save(c => { c.analyzers[a.key] = v; }));
    $('view').replaceChildren(h('h1', {}, 'Detectores'), h('p', { className: 'muted' }, 'Los mismos de Rayhunter ' + App.cat.rayhunter.rayhunter_version + '. Si cambias uno mientras vigilas, empieza una grabación nueva.'),
      h('h2', {}, 'Buscan antenas falsas'), h('div', { className: 'panel' }, App.cat.analyzers.filter(a => !extra.includes(a.key)).map(item)),
      h('h2', {}, 'Ayudan a revisar'), h('div', { className: 'panel' }, App.cat.analyzers.filter(a => extra.includes(a.key)).map(item)));
  },
};

const Settings = {
  async show() {
    const [sys, perm] = await Promise.all([App.call('system'), App.call('permissions')]), c = App.cfg, w = c.webdav, again = () => App.go('settings', true);
    if (App.tab !== 'settings') return;
    const panel = (...k) => h('div', { className: 'panel' }, k);
    const text = (label, get, set, o = {}) => { const id = 'f' + label.replace(/\W/g, ''), i = h('input', { id, type: o.type || 'text', inputMode: o.mode || '', placeholder: o.hint || '', value: get() == null ? '' : get(), autocapitalize: 'off', autocomplete: 'off', spellcheck: false,
      onchange: async () => { const v = o.num ? (i.value.trim() === '' ? null : Number(i.value.replace(',', '.'))) : i.value.trim(); if (o.num && Number.isNaN(v)) { App.toast('Escribe un número'); i.value = get(); return; } if (await App.save(x => set(x, v))) { App.toast('Guardado'); if (o.redo) again(); } else i.value = get() == null ? '' : get(); } });
      return h('div', { className: 'field' }, h('label', { htmlFor: id }, label), i, o.help && h('p', { className: 's' }, o.help)); };
    const pick = (label, key, opts, help, after) => { const s = h('select', { id: 's' + key, onchange: async () => { await App.save(x => { x[key] = Number(s.value); }); if (after) after(); again(); } }, opts.map(([v, t]) => h('option', { value: v, selected: c[key] === v }, t)));
      return h('div', { className: 'field' }, h('label', { htmlFor: 's' + key }, label), s, help && h('p', { className: 's' }, help)); };
    const link = (t, s, f, right) => h('button', { className: 'item', onclick: f }, h('div', {}, h('p', { className: 't' }, t), s && h('p', { className: 's' }, s)), right && h('span', { className: 'num' }, right));
    const fact = (t, v) => h('div', { className: 'item' }, h('div', {}, h('p', { className: 't' }, t)), h('span', { className: 'num' }, v));
    const kind = (k, t, s) => toggle(t, s, c.enabled_notifications.includes(k), v => App.save(x => { x.enabled_notifications = x.enabled_notifications.filter(y => y !== k).concat(v ? [k] : []); }));
    const plain = u => u.startsWith('http://') ? 'Esta dirección no cifra lo que envías. Úsala solo en tu red local.' : '';
    const u = sys.update;
    $('view').replaceChildren(h('h1', {}, 'Ajustes'),
      h('h2', {}, 'Apariencia'), panel(
        h('div', { className: 'field' }, h('div', { className: 'seg' }, [['system', 'Sistema'], ['dark', 'Oscuro'], ['light', 'Claro']].map(([v, t]) => h('button', { 'aria-pressed': String(c.theme === v), onclick: async () => { await App.save(x => { x.theme = v; }); App.theme(); again(); } }, t)))),
        pick('Indicador en pantalla', 'ui_level', [[0, 'Invisible'], [1, 'Línea de color sobre todo'], [2, 'Orca animada'], [3, 'Logo de la EFF'], [4, 'Alta visibilidad']],
          ['Solo queda una notificación discreta, que Android obliga a mostrar. Las alertas sí se ven.', 'Una línea fina arriba de la pantalla, en cualquier app: verde sin alertas, blanca esperando, amarilla o roja con alertas.', 'La orca de Rayhunter en el centro del sonar.', 'El logo de la EFF en el centro del sonar.', 'La pantalla Vigilar se llena con el color del estado.'][c.ui_level]),
        c.ui_level === 1 && !perm.overlay && link('Permitir la línea de color', 'Android pide permiso para mostrarla sobre otras apps', () => App.run(App.call('ask', 'overlay')), 'Abrir'),
        toggle('Modo para daltonismo', 'Azul en lugar de verde', c.colorblind_mode, async v => { const ok = await App.save(x => { x.colorblind_mode = v; }); App.theme(); return ok; }),
        toggle('Doble toque al botón de encendido', 'Empieza una grabación nueva mientras vigilas. Si tu teléfono abre la cámara con ese gesto, desactívalo en Android.', c.key_input_mode === 1, v => App.save(x => { x.key_input_mode = v ? 1 : 0; }))),
      h('h2', {}, 'Vigilancia'), panel(
        pick('Despertar LTE', 'wake_lte_secs', [[60, 'Tras 1 minuto en silencio'], [300, 'Tras 5 minutos en silencio'], [0, 'Nunca']], 'Con Wi-Fi el módem duerme y no hay nada que analizar. Esto hace una consulta DNS mínima por datos móviles para que vuelva a hablar con la antena.'),
        !perm.phone && link('Permiso de teléfono', 'MCC, RSSI, registro y vecinas del módem (como AT+CPSI/CEREG)', () => App.run(App.call('ask', 'phone')), 'Pedir')),
      h('h2', {}, 'Avisos por ntfy'), panel(
        text('Dirección', () => c.ntfy_url, (x, v) => { x.ntfy_url = v; }, { hint: 'https://ntfy.sh/mi-tema', type: 'url', redo: true, help: plain(c.ntfy_url) || 'Este teléfono siempre te avisa. Con ntfy los avisos llegan también a otros. Quien conozca la dirección podrá leerlos.' }),
        c.ntfy_url && [kind('Warning', 'Alertas'), kind('LowBattery', 'Batería baja', 'Al llegar al 10 % mientras vigilas'), kind('Update', 'Versiones nuevas'),
          link('Enviar una prueba', null, () => App.run(App.call('testNtfy'), 'Prueba enviada'))]),
      h('h2', {}, 'Almacenamiento'), panel(
        text('Espacio mínimo para empezar (MB)', () => c.min_space_to_start_recording_mb, (x, v) => { x.min_space_to_start_recording_mb = v; }, { num: true, mode: 'numeric' }),
        text('Espacio mínimo para continuar (MB)', () => c.min_space_to_continue_recording_mb, (x, v) => { x.min_space_to_continue_recording_mb = v; }, { num: true, mode: 'numeric', help: 'Por debajo de esto la vigilancia se detiene y te avisa.' })),
      h('h2', {}, 'Subida a WebDAV'), panel(
        text('Servidor', () => w.url, (x, v) => { x.webdav.url = v; }, { hint: 'https://dav.ejemplo.com/rayhunter/', type: 'url', redo: true, help: plain(w.url) || 'Sube las grabaciones cerradas. La carpeta debe existir.' }),
        w.url && [text('Usuario', () => w.username, (x, v) => { x.webdav.username = v; }), text('Contraseña', () => w.password, (x, v) => { x.webdav.password = v; }, { type: 'password', help: 'Sin usuario, la subida va sin autenticación.' }),
          text('Límite por archivo (segundos)', () => w.upload_timeout_secs, (x, v) => { x.webdav.upload_timeout_secs = v; }, { num: true, mode: 'numeric' }),
          text('Revisar cada (segundos)', () => w.poll_interval_secs, (x, v) => { x.webdav.poll_interval_secs = v; }, { num: true, mode: 'numeric', help: 'Android no permite menos de 900.' }),
          text('Antigüedad mínima (segundos)', () => w.min_age_secs, (x, v) => { x.webdav.min_age_secs = v; }, { num: true, mode: 'numeric', help: 'Tiempo que debe llevar cerrada una grabación antes de subirla.' }),
          toggle('Borrar del teléfono al subir', null, w.delete_on_upload, v => App.save(x => { x.webdav.delete_on_upload = v; })),
          link('Subir ahora', 'Sin esperar la antigüedad mínima', () => App.run(App.call('upload'), n => n ? 'Subidas: ' + n : 'No había nada pendiente'))]),
      h('h2', {}, 'Ubicación'), panel(
        pick('Guardar posición', 'gps_mode', [[0, 'No'], [1, 'Coordenadas fijas'], [2, 'GPS del teléfono']], ['Las grabaciones no llevan ubicación.', c.gps_fixed_latitude == null || c.gps_fixed_longitude == null ? 'Escribe las dos coordenadas; mientras falte una no se guarda nada.' : 'Se guardan siempre estas coordenadas.', 'Se guarda tu recorrido junto a cada grabación. Gasta más batería.'][c.gps_mode]),
        c.gps_mode === 2 && !perm.location && link('Permitir la ubicación', 'Sin este permiso no se guarda nada', () => App.run(App.call('ask', 'location')), 'Permitir'),
        c.gps_mode === 1 && [text('Latitud', () => c.gps_fixed_latitude, (x, v) => { x.gps_fixed_latitude = v; }, { num: true, redo: true, hint: '19.4326' }), text('Longitud', () => c.gps_fixed_longitude, (x, v) => { x.gps_fixed_longitude = v; }, { num: true, redo: true, hint: '-99.1332' })]),
      h('h2', {}, 'Actualizaciones'), panel(
        toggle('Buscar versiones nuevas', 'Pregunta a GitHub cada 6 horas', c.auto_check_updates, v => App.save(x => { x.auto_check_updates = v; })),
        link('Buscar ahora', u ? (u.newer ? 'Hay una versión nueva: ' + u.latest + '. Para usarla hay que recompilar esta app.' : 'Tienes la más reciente. Revisado: ' + day(u.checked).toLowerCase()) : 'Nunca se ha buscado', async () => { if (await App.run(App.call('checkUpdate'))) again(); }, App.cat.rayhunter.rayhunter_version),
        u && u.newer && link('Ver las novedades', null, () => App.run(App.call('open', 'release')))),
      h('h2', {}, 'Sistema'), panel(fact('Batería', sys.battery + ' %' + (sys.plugged ? ', cargando' : '') + ', ' + sys.temperature + ' °C'), fact('Espacio libre', size(sys.diskFree) + ' de ' + size(sys.diskTotal)), fact('Grabaciones', size(sys.recordings)),
        fact('Memoria libre', size(sys.memFree) + ' de ' + size(sys.memTotal)), fact('Memoria de la app', size(sys.app)), fact('Encendido hace', span(sys.uptime)), fact('Teléfono', sys.model + ', Android ' + sys.android),
        link('Registro de la app', 'Qué hizo y qué falló', async () => { const t = await App.run(App.call('log')); if (t != null) App.sheet('Registro', h('button', { className: 'btn', style: 'width:100%;margin-bottom:16px', onclick: () => App.run(App.call('copy', t), 'Copiado') }, 'Copiar'), h('pre', {}, t.trim().split('\n').reverse().slice(0, 500).join('\n') || 'Vacío')); }, 'Abrir')),
      h('h2', {}, 'De esto se encarga Android'), panel(link('Red Wi-Fi y DNS', 'Rayhunter los configura porque corre en un módem portátil', () => App.run(App.call('open', 'wifi')), 'Abrir'), link('Fecha y hora', 'Tu teléfono ya las sincroniza con la red', () => App.run(App.call('open', 'date')), 'Abrir')),
      h('h2', {}, 'Rayhunter'), panel(link('Documentación', 'En inglés', () => App.run(App.call('open', 'docs'))), link('Reportar un problema a la EFF', 'Solo del motor de detección; esta app no es oficial', () => App.run(App.call('open', 'issues'))), link('Donar a la EFF', null, () => App.run(App.call('open', 'donate')))));
  },
};
window.App = App; // a const is not a property of window, and Java looks it up there
App.start().catch(e => App.toast(e.message));
