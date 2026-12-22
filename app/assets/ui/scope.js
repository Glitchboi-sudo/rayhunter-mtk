// SPDX-License-Identifier: GPL-3.0-only
'use strict';
/* The phone sits in the middle. Each antenna's angle comes from its PCI and frequency, and its distance from the
   signal it had when last served; every message is a dot travelling the way it really went. */
const Scope = {
  pings: [], cells: [], current: null, frame: 0,
  mount(canvas) {
    this.canvas = canvas; this.spots = [];
    canvas.addEventListener('click', e => {
      const far = s => Math.hypot(s.x - e.offsetX, s.y - e.offsetY), near = this.spots.slice().sort((a, b) => far(a) - far(b))[0];
      if (near && far(near) < 36) Antenna.open(near.key);
    });
    this.draw();
  },
  set(cells, current) { this.cells = cells; this.current = current; this.draw(); },
  ping(m, delay) {
    if (this.pings.length < 40 && !matchMedia('(prefers-reduced-motion:reduce)').matches) this.pings.push({ up: m.up, level: m.level, at: performance.now() + delay });
    this.loop();
  },
  loop() {
    if (this.frame || !this.canvas || !this.canvas.isConnected) return;
    this.frame = requestAnimationFrame(() => { this.frame = 0; this.draw(); if (this.pings.length) this.loop(); });
  },
  draw() {
    const c = this.canvas; if (!c || !c.isConnected) return;
    const ratio = devicePixelRatio, w = c.clientWidth, h = c.clientHeight, x = c.getContext('2d');
    if (c.width !== Math.round(w * ratio)) { c.width = Math.round(w * ratio); c.height = Math.round(h * ratio); }
    x.setTransform(ratio, 0, 0, ratio, 0, 0); x.clearRect(0, 0, w, h);
    const css = getComputedStyle(c.parentElement), v = n => css.getPropertyValue(n).trim();
    const fill = document.getElementById('hero').classList.contains('fill');
    const ink = fill ? (document.documentElement.dataset.theme === 'light' ? '#fff' : '#000') : v('--text');
    const grid = fill ? ink : v('--line'), brand = fill ? ink : v('--brand'), down = fill ? ink : v('--ok');
    const cx = w / 2, cy = h / 2, R = Math.min(w, h) / 2 - 12;
    const logo = document.querySelector('#scope img'), core = logo ? 54 : 18;
    x.lineWidth = 1.2; x.strokeStyle = grid; x.globalAlpha = fill ? .35 : 1;
    for (let i = 1; i <= 4; i++) { x.beginPath(); x.arc(cx, cy, core + (R - core) * i / 4, 0, 7); x.stroke(); }
    x.globalAlpha = 1;
    const place = a => {
      const dbm = a.signal == null ? -105 : a.signal, far = Math.min(1, Math.max(.22, (-60 - dbm) / 60));
      const t = (a.pci + a.earfcn) * 2.399963, r = core + (R - core) * far; // golden angle keeps neighbours apart
      return [cx + Math.cos(t) * r, cy + Math.sin(t) * r];
    };
    const now = Date.now(); this.spots = [];
    x.font = '600 14px "sans-serif-condensed",Roboto,sans-serif'; x.textAlign = 'center';
    for (const a of this.cells) {
      const [px, py] = place(a), me = this.current && a.pci === this.current.pci && a.earfcn === this.current.earfcn;
      this.spots.push({ x: px, y: py, key: a.earfcn + '/' + a.pci });
      x.globalAlpha = me ? 1 : Math.max(.3, .8 - (now - a.last) / 9e5);
      x.fillStyle = me ? brand : ink;
      if (me) { x.strokeStyle = brand; x.lineWidth = 1.5; x.beginPath(); x.moveTo(cx, cy); x.lineTo(px, py); x.globalAlpha = .4; x.stroke(); x.globalAlpha = 1; }
      x.beginPath(); x.arc(px, py, me ? 8 : 4.5, 0, 7); x.fill();
      if (me) { x.fillStyle = ink; x.fillText(band(a.earfcn).name + ', PCI ' + a.pci, Math.min(w - 50, Math.max(50, px)), py < cy ? py - 15 : py + 25); }
    }
    x.globalAlpha = 1;
    if (!logo) { x.fillStyle = v('--status'); if (fill) x.fillStyle = ink; x.beginPath(); x.arc(cx, cy, 7, 0, 7); x.fill(); }
    const t = performance.now(), cur = this.current && this.cells.find(a => a.pci === this.current.pci && a.earfcn === this.current.earfcn);
    this.pings = this.pings.filter(p => t - p.at < 900);
    if (cur) for (const p of this.pings) {
      const k = (t - p.at) / 900; if (k < 0) continue;
      const [px, py] = place(cur), f = p.up ? k : 1 - k;
      x.fillStyle = p.level ? v('--bad') : p.up ? brand : down;
      x.beginPath(); x.arc(cx + (px - cx) * f, cy + (py - cy) * f, p.level ? 7 : 4, 0, 7); x.fill();
      if (!p.up) { x.strokeStyle = x.fillStyle; x.globalAlpha = (1 - k) * .55; x.lineWidth = 2; x.beginPath(); x.arc(px, py, 8 + k * 34, 0, 7); x.stroke(); x.globalAlpha = 1; }
    }
  },
};
