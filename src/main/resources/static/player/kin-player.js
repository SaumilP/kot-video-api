/*
 * <kin-player> — small, dependency-free embeddable video player that shows real progress.
 *
 *   <script type="module" src="kin-player.js"></script>
 *   <kin-player src="/videos/start?fl=intro.mp4" poster="intro.jpg" title="Intro"
 *               chapters='[{"t":0,"label":"Welcome"},{"t":42,"label":"Vows"}]'></kin-player>
 *   <kin-player variant="mini" src="..."></kin-player>
 *
 * Attributes
 *   src, poster, title        media + labels
 *   variant                   "full" (default, blog embed) | "mini" (compact bar for a website)
 *   chapters                  JSON array of {t: seconds, label}
 *   sticky                    full variant docks to a corner mini player when scrolled away while playing
 *   resume                    remember position per src in localStorage (on by default; resume="off")
 *   video-id                  id sent with playback events
 *   events-url                POST /playback/events endpoint (batched, idempotent)
 *   session-url               POST endpoint that returns {session_id, anon_id?, token}, e.g. /playback/sessions/anonymous
 *   session-id, session-token, user-id, anon-id   alternatively, a session issued by the host page
 *
 * DOM events (bubble, composed): kp-progress {watchedPct, position, duration}, kp-ended
 * Theming: --kp-accent, --kp-bg, --kp-fg, --kp-track, --kp-buffer, --kp-watched, --kp-radius, --kp-font
 */
const css = `
:host{display:block;--kp-accent:#e11d48;--kp-bg:#0b0b0f;--kp-fg:#f5f5f7;--kp-track:rgba(255,255,255,.18);
 --kp-buffer:rgba(255,255,255,.38);--kp-watched:rgba(225,29,72,.45);--kp-radius:12px;
 --kp-font:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;font-family:var(--kp-font);color:var(--kp-fg)}
*{box-sizing:border-box}
.wrap{position:relative;background:var(--kp-bg);border-radius:var(--kp-radius);overflow:hidden;outline:none}
.wrap:focus-visible{box-shadow:0 0 0 3px var(--kp-accent)}
video{display:block;width:100%;height:auto;aspect-ratio:16/9;background:#000;object-fit:contain}
button{all:unset;cursor:pointer;display:grid;place-items:center;border-radius:999px}
button:focus-visible{outline:2px solid var(--kp-accent);outline-offset:2px}
svg{width:20px;height:20px;fill:currentColor}
.big{position:absolute;inset:0;margin:auto;width:68px;height:68px;background:rgba(0,0,0,.55);backdrop-filter:blur(4px);transition:opacity .2s}
.big svg{width:30px;height:30px}
.playing .big{opacity:0;pointer-events:none}
.bar{position:absolute;left:0;right:0;bottom:0;padding:28px 12px 10px;background:linear-gradient(transparent,rgba(0,0,0,.75));
 display:flex;flex-direction:column;gap:6px;transition:opacity .25s}
.playing.idle .bar{opacity:0}
.row{display:flex;align-items:center;gap:10px;font-size:13px;font-variant-numeric:tabular-nums}
.row .title{flex:1;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;opacity:.9}
.row button{width:32px;height:32px}
.track{position:relative;height:18px;cursor:pointer;touch-action:none}
.track:focus-visible{outline:2px solid var(--kp-accent);outline-offset:2px;border-radius:4px}
.rail{position:absolute;left:0;right:0;top:7px;height:4px;border-radius:2px;background:var(--kp-track);overflow:hidden;transition:height .15s,top .15s}
.track:hover .rail,.track.drag .rail{height:6px;top:6px}
.layer{position:absolute;top:0;bottom:0}
.buf{background:var(--kp-buffer)} .seen{background:var(--kp-watched)} .cur{left:0;background:var(--kp-accent)}
.tick{position:absolute;top:0;bottom:0;width:2px;background:var(--kp-bg);opacity:.8}
.knob{position:absolute;top:3px;width:12px;height:12px;margin-left:-6px;border-radius:50%;background:var(--kp-accent);transform:scale(0);transition:transform .15s}
.track:hover .knob,.track.drag .knob,.track:focus-visible .knob{transform:scale(1)}
.tip{position:absolute;bottom:22px;transform:translateX(-50%);background:rgba(0,0,0,.85);padding:3px 7px;border-radius:6px;font-size:12px;
 white-space:nowrap;pointer-events:none;opacity:0;transition:opacity .1s}
.track:hover .tip,.track.drag .tip{opacity:1}
.meta{opacity:.75;font-size:12px}
.err{position:absolute;inset:0;display:none;place-items:center;text-align:center;padding:16px;background:rgba(0,0,0,.8);font-size:14px}
.error .err{display:grid}
/* mini */
:host([variant=mini]) .wrap{display:flex;align-items:center;gap:10px;padding:8px 12px 8px 8px;min-height:56px}
:host([variant=mini]) video{width:96px;aspect-ratio:16/9;border-radius:calc(var(--kp-radius) - 4px);flex:none;object-fit:cover}
:host([variant=mini]) .big{position:relative;inset:auto;margin:0;width:40px;height:40px;flex:none;opacity:1!important;pointer-events:auto!important;background:var(--kp-accent)}
:host([variant=mini]) .big svg{width:18px;height:18px}
:host([variant=mini]) .bar{position:static;padding:0;background:none;flex:1;min-width:0;opacity:1!important;gap:2px}
:host([variant=mini]) .row .ctl{display:none}
/* docked (sticky) */
.wrap.docked{position:fixed;right:16px;bottom:16px;width:min(320px,calc(100vw - 32px));z-index:2147483000;box-shadow:0 12px 40px rgba(0,0,0,.45)}
.ph{display:none}.docked+.ph{display:block}
.close{display:none;position:absolute;top:6px;right:6px;width:28px;height:28px;background:rgba(0,0,0,.6);z-index:2}
.docked .close{display:grid}
@media (prefers-reduced-motion:reduce){*{transition:none!important}}
`;
const I = {
  play: '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>',
  pause: '<svg viewBox="0 0 24 24"><path d="M6 5h4v14H6zm8 0h4v14h-4z"/></svg>',
  replay: '<svg viewBox="0 0 24 24"><path d="M12 5V1L7 6l5 5V7a6 6 0 1 1-6 6H4a8 8 0 1 0 8-8z"/></svg>',
  mute: '<svg viewBox="0 0 24 24"><path d="M3 9v6h4l5 5V4L7 9zm13.5 3A4.5 4.5 0 0 0 14 8v8a4.5 4.5 0 0 0 2.5-4z"/></svg>',
  muted: '<svg viewBox="0 0 24 24"><path d="M3 9v6h4l5 5V4L7 9zm18.3 6.9L19.4 14l1.9-1.9-1.4-1.4-1.9 1.9-1.9-1.9-1.4 1.4 1.9 1.9-1.9 1.9 1.4 1.4 1.9-1.9 1.9 1.9z"/></svg>',
  fs: '<svg viewBox="0 0 24 24"><path d="M5 5h5V3H3v7h2zm9-2v2h5v5h2V3zm5 16h-5v2h7v-7h-2zM5 14H3v7h7v-2H5z"/></svg>',
  x: '<svg viewBox="0 0 24 24"><path d="M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z"/></svg>',
};
const fmt = (s) => {
  if (!isFinite(s) || s < 0) s = 0;
  s = Math.floor(s);
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), x = String(s % 60).padStart(2, '0');
  return h ? `${h}:${String(m).padStart(2, '0')}:${x}` : `${m}:${x}`;
};
const uuid = () => (crypto.randomUUID ? crypto.randomUUID() :
  'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => { const r = (Math.random() * 16) | 0; return (c === 'x' ? r : (r & 3) | 8).toString(16); }));

/** Merges [start,end] intervals. Used to count seconds actually watched, not just the furthest position. */
export function addRange(ranges, a, b) {
  if (!(b > a)) return ranges;
  const out = []; let s = a, e = b, placed = false;
  for (const [x, y] of ranges) {
    if (y < s) out.push([x, y]);
    else if (x > e) { if (!placed) { out.push([s, e]); placed = true; } out.push([x, y]); }
    else { s = Math.min(s, x); e = Math.max(e, y); }
  }
  if (!placed) out.push([s, e]);
  return out;
}
const total = (r) => r.reduce((n, [a, b]) => n + (b - a), 0);

class Telemetry {
  constructor(el) { this.el = el; this.q = []; this.pending = null; this.session = null; }
  get enabled() { return !!this.el.getAttribute('events-url'); }
  async ensureSession() {
    if (this.session) return this.session;
    const a = (n) => this.el.getAttribute(n);
    if (a('session-id')) return (this.session = { session_id: a('session-id'), user_id: a('user-id'), anon_id: a('anon-id'), token: a('session-token') });
    if (!a('session-url')) return null;
    const r = await fetch(a('session-url'), { method: 'POST', credentials: this.credentials, headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ video_id: this.videoId, device: 'web', user_agent: navigator.userAgent }) });
    if (!r.ok) throw new Error('session ' + r.status);
    const j = await r.json();
    this.session = { session_id: j.session_id, user_id: j.anon_id ? null : (j.user_id ?? a('user-id')), anon_id: j.anon_id ?? a('anon-id'), token: j.token };
    if (j.heartbeat_cadence_seconds) this.el._hbEvery = j.heartbeat_cadence_seconds * 1000;
    return this.session;
  }
  /** Cookies/basic auth go only to the page's own origin; cross-origin embeds rely on the session token. */
  get credentials() { return 'same-origin'; }
  get videoId() { return this.el.getAttribute('video-id') || this.el.getAttribute('src') || ''; }
  push(type, v) {
    if (!this.enabled) return;
    this.q.push({ event_id: uuid(), event_type: type, video_id: this.videoId, client_ts: new Date().toISOString(),
      position_ms: Math.round((v.currentTime || 0) * 1000), duration_ms: isFinite(v.duration) ? Math.round(v.duration * 1000) : null,
      buffer_ms: Math.round(bufferAhead(v) * 1000), device: 'web' });
    if (type !== 'progress' && type !== 'heartbeat') this.flush();
    else if (this.q.length >= 20) this.flush();
  }
  /** Sends one batch at a time. A failed batch keeps its idempotency key, so a retry cannot double count. */
  async flush(final = false) {
    if (!this.enabled || (this.pending && !final)) return;
    if (!this.batch && !this.q.length) return;
    let s; try { s = await this.ensureSession(); } catch { return; }
    if (!s) return;
    if (!this.batch) {
      const events = this.q.splice(0, 500).map((e) => ({ ...e, session_id: s.session_id,
        ...(s.user_id ? { user_id: s.user_id } : { anon_id: s.anon_id }) }));
      this.batch = { idempotency_key: uuid(), events };
    }
    const body = JSON.stringify(this.batch);
    this.pending = fetch(this.el.getAttribute('events-url'), { method: 'POST', keepalive: final, credentials: this.credentials,
      headers: { 'Content-Type': 'application/json', ...(s.token ? { 'X-Playback-Token': s.token } : {}) }, body })
      .then((r) => { if (r.ok || (r.status >= 400 && r.status < 500 && r.status !== 429)) this.batch = null; })
      .catch(() => {})
      .finally(() => { this.pending = null; if (this.q.length && !final) this.flush(); });
    return this.pending;
  }
}
function bufferAhead(v) {
  const b = v.buffered, t = v.currentTime;
  for (let i = 0; i < b.length; i++) if (b.start(i) <= t + 0.25 && b.end(i) >= t) return b.end(i) - t;
  return 0;
}

class KinPlayer extends HTMLElement {
  static get observedAttributes() { return ['src', 'poster', 'title', 'chapters', 'variant']; }
  constructor() {
    super();
    this.watched = []; this._last = null; this._hbEvery = 15000; this.tel = new Telemetry(this);
    const r = this.attachShadow({ mode: 'open' });
    r.innerHTML = `<style>${css}</style>
<div class="wrap" part="player" tabindex="0">
  <button class="close" aria-label="Close mini player">${I.x}</button>
  <video part="video" playsinline preload="none"></video>
  <button class="big" part="play" aria-label="Play">${I.play}</button>
  <div class="bar" part="controls">
    <div class="track" role="slider" tabindex="0" aria-label="Seek" aria-valuemin="0" aria-valuemax="0" aria-valuenow="0">
      <div class="rail"><div class="layers"></div><div class="layer seen-wrap"></div><div class="layer cur"></div></div>
      <div class="knob"></div><div class="tip"></div>
    </div>
    <div class="row">
      <button class="ctl pp" aria-label="Play">${I.play}</button>
      <span class="time">0:00 / 0:00</span>
      <span class="title"></span>
      <span class="meta watched" aria-live="off"></span>
      <button class="ctl mu" aria-label="Mute">${I.mute}</button>
      <button class="ctl fs" aria-label="Full screen">${I.fs}</button>
    </div>
  </div>
  <div class="err" role="alert">This video could not be loaded.</div>
</div><div class="ph"></div>`;
    const $ = (s) => r.querySelector(s);
    Object.assign(this, { $wrap: $('.wrap'), $v: $('video'), $big: $('.big'), $pp: $('.pp'), $time: $('.time'), $title: $('.title'),
      $watched: $('.watched'), $track: $('.track'), $rail: $('.rail'), $layers: $('.layers'), $seen: $('.seen-wrap'), $cur: $('.cur'),
      $knob: $('.knob'), $tip: $('.tip'), $mu: $('.mu'), $fs: $('.fs'), $ph: $('.ph'), $close: $('.close') });
  }
  pause() { this.$v.pause(); }
  play() { return this.$v.play(); }
  get chapters() { try { return (JSON.parse(this.getAttribute('chapters') || '[]')).sort((a, b) => a.t - b.t); } catch { return []; } }
  get key() { return 'kp:' + (this.getAttribute('video-id') || this.getAttribute('src')); }

  connectedCallback() {
    const v = this.$v;
    this.apply();
    const toggle = () => (v.paused || v.ended ? v.play().catch(() => {}) : v.pause());
    this.$big.onclick = this.$pp.onclick = toggle;
    v.onclick = () => this.getAttribute('variant') !== 'mini' && toggle();
    this.$mu.onclick = () => { v.muted = !v.muted; };
    this.$fs.onclick = () => (document.fullscreenElement ? document.exitFullscreen() : this.$wrap.requestFullscreen?.());
    this.$close.onclick = () => { this._undocked = true; this.dock(false); v.pause(); };

    v.addEventListener('loadedmetadata', () => { this.restore(); this.render(); });
    v.addEventListener('progress', () => this.render());
    v.addEventListener('timeupdate', () => this.tick());
    v.addEventListener('volumechange', () => { this.$mu.innerHTML = v.muted ? I.muted : I.mute; });
    v.addEventListener('play', () => { document.querySelectorAll('kin-player').forEach((o) => o !== this && o.pause?.()); this._last = v.currentTime; this.state(); this.tel.push('play', v); this.startHb(); });
    v.addEventListener('pause', () => { this.tick(); this._last = null; this.state(); if (!v.ended) this.tel.push('pause', v); this.stopHb(); this.save(); });
    v.addEventListener('seeking', () => { this._last = null; });
    v.addEventListener('seeked', () => { if (!v.paused) this._last = v.currentTime; this.tel.push('seek', v); this.render(); });
    v.addEventListener('ended', () => { this.tick(); this.state(); this.tel.push('ended', v); this.stopHb(); localStorage.removeItem(this.key);
      this.emit('kp-ended', this.progress()); });
    v.addEventListener('error', () => { this.$wrap.classList.add('error'); this.tel.push('error', v); });

    this.seekUI();
    this.keys();
    this.idle();
    this.lazy();
    this._hide = () => { if (document.visibilityState === 'hidden') { this.save(); this.tel.flush(true); } };
    document.addEventListener('visibilitychange', this._hide);
    window.addEventListener('pagehide', this._hide);
  }
  disconnectedCallback() {
    this.stopHb(); this._io?.disconnect(); this._dockIo?.disconnect();
    document.removeEventListener('visibilitychange', this._hide); window.removeEventListener('pagehide', this._hide);
    this.tel.flush(true);
  }
  attributeChangedCallback() { if (this.isConnected) this.apply(); }
  apply() {
    const v = this.$v, src = this.getAttribute('src');
    if (this.getAttribute('poster')) v.poster = this.getAttribute('poster');
    this.$title.textContent = this.getAttribute('title') || '';
    if (src && this._loaded && v.getAttribute('src') !== src) { v.src = src; this.watched = []; }
    this._src = src;
    this.$layers.querySelectorAll('.tick').forEach((t) => t.remove());
    this.render();
  }
  /** Loads nothing until the player is near the viewport, then only metadata (a couple of small Range requests). */
  lazy() {
    const go = () => { if (this._loaded || !this._src) return; this._loaded = true; v.preload = 'metadata'; v.src = this._src; };
    const v = this.$v;
    if (!('IntersectionObserver' in window)) return go();
    this._io = new IntersectionObserver((es) => es.some((e) => e.isIntersecting) && (go(), this._io.disconnect()), { rootMargin: '300px' });
    this._io.observe(this);
    this.$big.addEventListener('click', go, { capture: true });
    if (this.hasAttribute('sticky') && this.getAttribute('variant') !== 'mini') {
      this._dockIo = new IntersectionObserver(([e]) => this.dock(!e.isIntersecting && !v.paused && !this._undocked), { threshold: 0.25 });
      this._dockIo.observe(this);
    }
  }
  dock(on) {
    if (on === this.$wrap.classList.contains('docked')) return;
    if (on) this.$ph.style.height = this.$wrap.offsetHeight + 'px';
    this.$wrap.classList.toggle('docked', on);
  }
  state() {
    const v = this.$v, playing = !v.paused && !v.ended;
    this.$wrap.classList.toggle('playing', playing);
    const icon = v.ended ? I.replay : playing ? I.pause : I.play, label = v.ended ? 'Replay' : playing ? 'Pause' : 'Play';
    for (const b of [this.$big, this.$pp]) { b.innerHTML = icon; b.setAttribute('aria-label', label); }
    if (!playing) this.$wrap.classList.remove('idle');
  }
  /** Adds the span just played to the watched set. Seeks and stalls do not count. */
  tick() {
    const v = this.$v, t = v.currentTime;
    if (this._last != null && !v.seeking) {
      const d = t - this._last;
      if (d > 0 && d < 1.5 * Math.max(1, v.playbackRate)) this.watched = addRange(this.watched, this._last, t);
    }
    if (!v.paused) this._last = t;
    this.render();
    const now = performance.now();
    if (!this._lastEmit || now - this._lastEmit > 1000) { this._lastEmit = now; this.emit('kp-progress', this.progress()); }
    if (!this._lastSave || now - this._lastSave > 5000) { this._lastSave = now; this.save(); }
  }
  progress() {
    const d = this.$v.duration;
    return { position: this.$v.currentTime, duration: d, watchedSeconds: total(this.watched),
      watchedPct: isFinite(d) && d > 0 ? Math.min(100, (total(this.watched) / d) * 100) : 0, watchedRanges: this.watched.map((r) => [...r]) };
  }
  emit(n, detail) { this.dispatchEvent(new CustomEvent(n, { detail, bubbles: true, composed: true })); }
  render() {
    const v = this.$v, d = v.duration, ok = isFinite(d) && d > 0, pct = (x) => `${ok ? Math.min(100, (x / d) * 100) : 0}%`;
    const span = (cls, a, b) => `<div class="layer ${cls}" style="left:${pct(a)};width:calc(${pct(b)} - ${pct(a)})"></div>`;
    let html = '';
    for (let i = 0; i < v.buffered.length; i++) html += span('buf', v.buffered.start(i), v.buffered.end(i));
    if (ok) for (const c of this.chapters) if (c.t > 0 && c.t < d) html += `<div class="tick" style="left:${pct(c.t)}"></div>`;
    this.$layers.innerHTML = html;
    this.$seen.innerHTML = this.watched.map(([a, b]) => span('seen', a, b)).join('');
    this.$cur.style.width = pct(v.currentTime);
    this.$knob.style.left = pct(v.currentTime);
    this.$time.textContent = `${fmt(v.currentTime)} / ${fmt(d)}`;
    const p = this.progress().watchedPct;
    this.$watched.textContent = ok && p >= 1 ? `${Math.floor(p)}% watched` : '';
    const ch = this.chapterAt(v.currentTime);
    this.$track.setAttribute('aria-valuemax', String(Math.floor(ok ? d : 0)));
    this.$track.setAttribute('aria-valuenow', String(Math.floor(v.currentTime)));
    this.$track.setAttribute('aria-valuetext', `${fmt(v.currentTime)} of ${fmt(d)}${ch ? ', ' + ch.label : ''}`);
  }
  chapterAt(t) { let c = null; for (const x of this.chapters) if (x.t <= t) c = x; return c; }
  seekUI() {
    const tr = this.$track, v = this.$v;
    const at = (e) => { const r = tr.getBoundingClientRect(); return Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)); };
    const tip = (f) => { const t = f * (v.duration || 0), c = this.chapterAt(t);
      this.$tip.textContent = c ? `${fmt(t)} · ${c.label}` : fmt(t); this.$tip.style.left = `${f * 100}%`; };
    tr.addEventListener('pointermove', (e) => { tip(at(e)); if (tr.classList.contains('drag')) this.$cur.style.width = this.$knob.style.left = `${at(e) * 100}%`; });
    tr.addEventListener('pointerdown', (e) => { tr.setPointerCapture(e.pointerId); tr.classList.add('drag'); tip(at(e)); });
    tr.addEventListener('pointerup', (e) => { tr.classList.remove('drag'); if (isFinite(v.duration)) v.currentTime = at(e) * v.duration; });
    tr.addEventListener('pointercancel', () => tr.classList.remove('drag'));
  }
  keys() {
    const v = this.$v;
    this.$wrap.addEventListener('keydown', (e) => {
      const d = v.duration || 0, step = { ArrowRight: 5, ArrowLeft: -5, ArrowUp: 10, ArrowDown: -10, PageUp: 30, PageDown: -30 }[e.key];
      if (e.key === ' ' || e.key === 'k') { if (e.target.tagName === 'BUTTON' && e.key === ' ') return; e.preventDefault(); this.$pp.click(); }
      else if (step) { e.preventDefault(); v.currentTime = Math.max(0, Math.min(d, v.currentTime + step)); }
      else if (e.key === 'Home') { e.preventDefault(); v.currentTime = 0; }
      else if (e.key === 'End') { e.preventDefault(); v.currentTime = d; }
      else if (e.key === 'm') v.muted = !v.muted;
      else if (e.key === 'f') this.$fs.click();
      else if (/^[0-9]$/.test(e.key) && d) v.currentTime = (Number(e.key) / 10) * d;
    });
  }
  idle() {
    let t; const w = this.$wrap;
    const wake = () => { w.classList.remove('idle'); clearTimeout(t); t = setTimeout(() => w.classList.add('idle'), 2500); };
    ['pointermove', 'pointerdown', 'keydown', 'focusin'].forEach((n) => w.addEventListener(n, wake));
  }
  startHb() {
    this.stopHb();
    this._pg = setInterval(() => this.tel.push('progress', this.$v), 5000);
    this._hb = setInterval(() => { this.tel.push('heartbeat', this.$v); this.tel.flush(); }, this._hbEvery);
  }
  stopHb() { clearInterval(this._pg); clearInterval(this._hb); }
  save() {
    if (this.getAttribute('resume') === 'off') return;
    const v = this.$v; if (!isFinite(v.duration) || v.currentTime < 3) return;
    try { localStorage.setItem(this.key, JSON.stringify({ t: v.currentTime, w: this.watched, at: Date.now() })); } catch {}
  }
  restore() {
    if (this.getAttribute('resume') === 'off') return;
    try {
      const s = JSON.parse(localStorage.getItem(this.key) || 'null');
      if (!s || Date.now() - s.at > 30 * 864e5) return;
      this.watched = Array.isArray(s.w) ? s.w : [];
      if (s.t < this.$v.duration - 5) this.$v.currentTime = s.t;
    } catch {}
  }
}
if (!customElements.get('kin-player')) customElements.define('kin-player', KinPlayer);
export { KinPlayer };
