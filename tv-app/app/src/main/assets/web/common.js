// سطر — shared helpers: talking to the TV, pairing with the 6-digit code, small UI bits.
'use strict';
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

function clock(ms) {
  const neg = ms < 0; let a = Math.floor(Math.abs(ms) / 1000);
  const s = Math.floor(a / 3600) + ':' + String(Math.floor(a / 60) % 60).padStart(2, '0') + ':' + String(a % 60).padStart(2, '0');
  return neg ? '-' + s : s;
}
/** "1:12:30", "12:30", "90" -> ms, or null */
function parseClock(v) {
  v = String(v).trim().replace(/[٠-٩]/g, d => '٠١٢٣٤٥٦٧٨٩'.indexOf(d)).replace(/[.,٫]/g, ':');
  if (!/^\d+(:\d+){0,2}$/.test(v)) return null;
  return v.split(':').map(Number).reduce((a, x) => a * 60 + x, 0) * 1000;
}

const store = {
  get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); } catch (e) {} },
  del(k) { try { localStorage.removeItem(k); } catch (e) {} },
};

let toastTimer;
function toast(msg, bad) {
  let t = $('#toast');
  if (!t) { t = document.createElement('div'); t.id = 'toast'; t.className = 'toast'; t.setAttribute('role', 'status'); document.body.append(t); }
  t.textContent = msg; t.classList.toggle('bad', !!bad); t.classList.add('on');
  clearTimeout(toastTimer); toastTimer = setTimeout(() => t.classList.remove('on'), bad ? 5000 : 2600);
}

class NeedPair extends Error {}

async function api(path, opt = {}) {
  const headers = { 'X-Token': store.get('satr-token') || '' };
  let body;
  if (opt.json !== undefined) { headers['Content-Type'] = 'application/json'; body = JSON.stringify(opt.json); }
  else if (opt.body !== undefined) body = opt.body;
  let r;
  try { r = await fetch('/api/' + path, { method: body !== undefined ? 'POST' : 'GET', headers, body, cache: 'no-store' }); }
  catch (e) { throw new Error('ما قدرت أوصل للتلفزيون. تأكد إنه شغّال وإنك على نفس الواي فاي'); }
  let j = {};
  try { j = await r.json(); } catch (e) {}
  if (r.status === 401) { showPair(); throw new NeedPair(j.error || 'لازم الربط'); }
  if (!r.ok) throw new Error(j.error || ('خطأ ' + r.status));
  return j;
}

let pairResolve;
function showPair(msg) {
  let d = $('#pairBox');
  if (!d) {
    d = document.createElement('div');
    d.id = 'pairBox';
    d.innerHTML = `<div class="pair card"><h1>اربط جوالك بالتلفزيون</h1>
      <p class="mute">اكتب رمز الربط اللي يطلع على شاشة التلفزيون في تطبيق سطر. تكتبه مرة وحدة بس.</p>
      <form id="pairForm"><input id="pinIn" class="pin" type="text" inputmode="numeric" autocomplete="one-time-code" maxlength="7" placeholder="••••••" aria-label="رمز الربط">
      <p id="pairMsg" class="small" style="color:var(--bad);min-height:1.5em"></p>
      <button class="btn main" style="width:100%">ربط</button></form></div>`;
    document.body.append(d);
    $('#pairForm').addEventListener('submit', async e => {
      e.preventDefault();
      const pin = $('#pinIn').value.replace(/\D/g, '');
      try { await pair(pin); d.hidden = true; $('main')?.removeAttribute('hidden'); pairResolve && pairResolve(); }
      catch (err) { $('#pairMsg').textContent = err.message; }
    });
  }
  $('main')?.setAttribute('hidden', '');
  d.hidden = false;
  if (msg) $('#pairMsg').textContent = msg;
  setTimeout(() => $('#pinIn')?.focus(), 50);
}

async function pair(pin) {
  const r = await fetch('/api/pair', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ pin }) });
  const j = await r.json().catch(() => ({}));
  if (!r.ok || !j.token) throw new Error(j.error || 'الرمز غلط');
  store.set('satr-token', j.token);
}

/** Pairs from the QR code (#pin=123456) or asks for the code; resolves once we're allowed in. */
async function ensurePaired() {
  const m = location.hash.match(/pin=(\d{6})/);
  if (m) {
    try { await pair(m[1]); } catch (e) {}
    history.replaceState(null, '', location.pathname);
  }
  let info;
  try { info = await (await fetch('/api/info', { headers: { 'X-Token': store.get('satr-token') || '' } })).json(); }
  catch (e) { info = { paired: false }; }
  if (info.paired) return info;
  return new Promise(res => { pairResolve = () => res(info); showPair(); });
}

function encLabel(e) {
  return e === 'windows-1256' ? 'كان بترميز عربي ويندوز وتحوّل' : e === 'utf-16' ? 'كان UTF-16 وتحوّل' : 'UTF-8';
}
