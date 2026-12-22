// SPDX-License-Identifier: GPL-3.0-only
'use strict';
/* Made-up data for screenshots: test network 001-01, no real antenna. Paste it into the page of a
   DEBUG=1 build (chrome://inspect). Reload the app to go back to real data. */
(() => {
  const now = Date.now(), real = App.call.bind(App), start = now - 754e3;
  const cell = (earfcn, pci, cid, signal, ago) => ({ earfcn, pci, cid, tac: 1234, plmn: '001-01', signal, last: now - ago, first: start,
    plmns: ['001-01', '001-02'], operator: 'Operador de prueba', barred: false, closed: false, tdd: false, minimum: -128, power: 23, sibs: [2, 3, 4, 5], bandwidth: 15, cipher: 2, integrity: 2,
    rsrq: -9, sinr: 17, cqi: 12, advance: 9, best: -78, lowest: -97, served: 684e3, visits: 3, messages: 412, connections: 9,
    neighbors: [{ pci: 77, signal: -94 }, { pci: 230, signal: -101 }, { pci: 41, signal: -113 }], neighborsAt: now - 21e3 });
  const cells = [cell(1300, 41, 25857, -112, 5e5), cell(5110, 230, 25858, -98, 3e5), cell(66786, 77, 26113, -104, 2e5), cell(3050, 112, 26114, -83, 0)];
  const kinds = [['MIB', 3, 0], ['SIB', 41, 0], ['RRC UL-CCCH', 6, 1], ['RRC DL-CCCH', 32, 0], ['NAS', 4, 1], ['RRC DL-DCCH', 88, 0], ['RRC UL-DCCH', 8, 1]];
  const alert = { key: 'null_cipher', detector: 'Null Cipher', level: 'High', message: 'Cell suggested use of null cipher (packet 212)', time: now - 6e4, earfcn: 3050, pci: 112, cid: 26114 };
  let seq = 1000;
  const recording = (h, m, o) => { const s = new Date(); s.setHours(h, m, 12); return { name: 'demo-' + h, start: +s, stop: +s + o.mins * 6e4, report: true, live: false, alerts: 0, max: 0, ...o }; };
  window.Demo = { alert: false };
  App.call = async (method, arg) => {
    if (method === 'state') {
      const k = kinds[seq % kinds.length], m = { seq: ++seq, time: Date.now(), up: !!k[2], channel: k[0], size: k[1], skipped: false };
      return { phase: 'LISTENING', detail: '', recording: 'demo', messages: seq - 260, undecoded: 6, startedAt: start, lastMessageAt: Date.now(), worst: Demo.alert ? 3 : 0,
        signal: -83, cell: cells[3], cells, alerts: Demo.alert ? [alert] : [], recent: [m], seq, operator: 'Operador de prueba', home: '001-01' };
    }
    if (method === 'history') return Array.from({ length: 120 }, (_, i) => [now - (120 - i) * 5000, Math.round(-86 + 6 * Math.sin(i / 11) + 4 * Math.sin(i / 3.7))]);
    if (method === 'recordings') return [recording(18, 4, { mins: 42, size: 184e3, messages: 1902, live: true, max: 0 }), recording(13, 20, { mins: 95, size: 412e3, messages: 4120, alerts: 1, max: 3 }), recording(8, 51, { mins: 38, size: 160e3, messages: 1644 })];
    return real(method, arg);
  };
  App.poll();
})();
