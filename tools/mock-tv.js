// Local stand-in for the TV's web server, used only to test the website pages in a browser.
// Mirrors the API in WebServer.kt (in memory). Run: node tools/mock-tv.js [port]
const http = require('http'), fs = require('fs'), path = require('path');
const WEB = path.join(__dirname, '../tv-app/app/src/main/assets/web');
const PIN = '123456', TOKENS = new Set();
const files = new Map();             // path -> {text, cues:[[s,e,t]], meta}
const folders = new Set(['']);
let style = { font: 'cairo', bold: true, size: 5.2, color: '#FFFFFF', bg: 'shadow', bgColor: '#000000', bgOpacity: 0.65, outline: true, outlineColor: '#000000', outlineWidth: 3, position: 'bottom', margin: 7 };
let pb = { path: null, offset: 0, running: false, base: 0, startedAt: 0, autoSync: true, hidden: false };

function decode(buf) {
  try { return [new TextDecoder('utf-8', { fatal: true }).decode(buf).replace(/^﻿/, ''), 'utf-8']; }
  catch (e) { return [new TextDecoder('windows-1256').decode(buf), 'windows-1256']; }
}
function ts(s) { const p = s.trim().replace(',', '.').split(':').map(Number); return Math.round((p.length === 3 ? p[0] * 3600 + p[1] * 60 + p[2] : p[0] * 60 + p[1]) * 1000); }
function parse(t) {
  const out = [], L = t.replace(/\r/g, '').split('\n'), re = /((?:\d+:)?\d{1,2}:\d{1,2}[.,]\d+)\s*-->\s*((?:\d+:)?\d{1,2}:\d{1,2}[.,]\d+)/;
  for (let i = 0; i < L.length; i++) { const m = L[i].match(re); if (!m) continue; const b = []; let j = i + 1; while (j < L.length && L[j].trim() && !re.test(L[j]) && !(/^\d+$/.test(L[j].trim()) && re.test(L[j + 1] || ''))) b.push(L[j++]); const x = b.join('\n').replace(/<[^>]*>/g, '').trim(); if (x) out.push([ts(m[1]), ts(m[2]), x]); i = j - 1; }
  return out.sort((a, b) => a[0] - b[0]);
}
const now = () => Date.now();
const mt = () => pb.running ? pb.base + (now() - pb.startedAt) : pb.base;
function info(p) { const f = files.get(p); return { name: p.split('/').pop().replace(/\.srt$/, ''), path: p, size: f.text.length, cues: f.cues.length, pos: f.pos || 0, offset: f.off || 0, last: f.last || 0 }; }
function state() {
  const o = { active: !!pb.path, overlayPermission: true, autoSync: pb.autoSync, sync: { granted: true, app: null, position: false } };
  if (!pb.path) return o;
  const cues = files.get(pb.path).cues, t = mt(), sub = t - pb.offset;
  let idx = -1; cues.forEach((c, i) => { if (c[0] <= sub) idx = i; });
  return Object.assign(o, { path: pb.path, title: info(pb.path).name, mode: 'overlay', running: pb.running, time: t, offset: pb.offset, index: idx, count: cues.length, end: cues.length ? cues[cues.length - 1][1] : 0, text: cues.filter(c => c[0] <= sub && c[1] > sub).map(c => c[2]).join('\n'), hidden: pb.hidden });
}
const norm = p => (p || '').split('/').filter(Boolean).join('/');
const join = (d, n) => d ? d + '/' + n : n;
function err(res, code, msg) { res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8' }); res.end(JSON.stringify({ error: msg })); }
function ok(res, o) { res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' }); res.end(JSON.stringify(o)); }
function setRun(r) { pb.base = mt(); pb.startedAt = now(); pb.running = r; }
function seek(t) { pb.base = Math.max(0, t); pb.startedAt = now(); }

http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  const chunks = []; req.on('data', c => chunks.push(c)); req.on('end', () => {
    const buf = Buffer.concat(chunks); const q = k => u.searchParams.get(k);
    const J = () => { try { return JSON.parse(buf.toString('utf8') || '{}'); } catch (e) { return {}; } };
    if (!u.pathname.startsWith('/api/')) {
      let p = u.pathname === '/' ? 'index.html' : u.pathname === '/remote' ? 'remote.html' : u.pathname.slice(1);
      const f = path.join(WEB, p);
      if (!fs.existsSync(f)) { res.writeHead(404); return res.end(); }
      const types = { html: 'text/html; charset=utf-8', js: 'application/javascript', css: 'text/css' };
      res.writeHead(200, { 'Content-Type': types[p.split('.').pop()] || 'application/octet-stream' }); return res.end(fs.readFileSync(f));
    }
    const name = u.pathname.slice(5), tok = req.headers['x-token'];
    if (name === 'info') return ok(res, { app: 'سطر', version: 1, device: 'mock', paired: TOKENS.has(tok) });
    if (name === 'pair') { if (J().pin !== PIN) return err(res, 403, 'الرمز غلط'); const t = 't' + Math.random().toString(16).slice(2); TOKENS.add(t); return ok(res, { token: t }); }
    if (!TOKENS.has(tok)) return err(res, 401, 'لازم تربط');
    const b = req.method === 'POST' && name !== 'upload' ? J() : {};
    switch (name) {
      case 'list': { const d = norm(q('path')); if (!folders.has(d)) return err(res, 404, 'المجلد غير موجود');
        const fo = [...folders].filter(x => x && x.split('/').slice(0, -1).join('/') === d).sort().map(x => ({ name: x.split('/').pop(), path: x, count: [...folders, ...files.keys()].filter(y => y.startsWith(x + '/') && !y.slice(x.length + 1).includes('/')).length }));
        const fi = [...files.keys()].filter(x => x.split('/').slice(0, -1).join('/') === d).sort().map(info);
        return ok(res, { path: d, folders: fo, files: fi }); }
      case 'search': return ok(res, { files: [...files.keys()].filter(p => p.split('/').pop().toLowerCase().includes((q('q') || '').toLowerCase())).map(info) });
      case 'recent': return ok(res, { files: [...files.keys()].filter(p => files.get(p).last).sort((a, c) => files.get(c).last - files.get(a).last).map(info) });
      case 'file': { const p = norm(q('path')); if (!files.has(p)) return err(res, 404, 'غير موجود'); return ok(res, Object.assign(info(p), { lines: files.get(p).cues })); }
      case 'upload': { const d = norm(q('dir')); const [text, enc] = decode(buf); const cues = parse(text); if (!cues.length) return err(res, 400, 'ما لقيت أي جملة مترجمة في الملف');
        let base = (q('name') || 'x').replace(/\.[^.]+$/, ''), n = base + '.srt', i = 2; while (files.has(join(d, n))) n = `${base} (${i++}).srt`;
        files.set(join(d, n), { text, cues }); return ok(res, { path: join(d, n), cues: cues.length, encoding: enc }); }
      case 'mkdir': { const p = join(norm(b.dir), b.name.trim()); if (folders.has(p)) return err(res, 409, 'فيه شي بنفس الاسم'); folders.add(p); return ok(res, { path: p }); }
      case 'rename': case 'move': {
        const p = norm(b.path); const isF = files.has(p);
        let np = name === 'rename' ? join(p.split('/').slice(0, -1).join('/'), b.name + (isF && !b.name.endsWith('.srt') ? '.srt' : '')) : join(norm(b.to), p.split('/').pop());
        if (isF) { files.set(np, files.get(p)); files.delete(p); }
        else { for (const f of [...folders]) if (f === p || f.startsWith(p + '/')) { folders.delete(f); folders.add(np + f.slice(p.length)); }
               for (const f of [...files.keys()]) if (f.startsWith(p + '/')) { files.set(np + f.slice(p.length), files.get(f)); files.delete(f); } }
        return ok(res, { path: np }); }
      case 'delete': { const p = norm(b.path); files.delete(p); for (const f of [...folders]) if (f === p || f.startsWith(p + '/')) folders.delete(f); for (const f of [...files.keys()]) if (f.startsWith(p + '/')) files.delete(f); if (pb.path === p) pb.path = null; return ok(res, { ok: true }); }
      case 'style': if (req.method === 'POST') style = Object.assign(style, b); return ok(res, style);
      case 'state': return ok(res, state());
      case 'cmd': {
        switch (b.cmd) {
          case 'start': { const f = files.get(b.path); f.last = now(); pb = Object.assign(pb, { path: b.path, offset: f.off || 0, running: false, base: b.resume ? f.pos || 0 : 0, startedAt: now() }); break; }
          case 'toggle': setRun(!pb.running); break; case 'play': setRun(true); break; case 'pause': setRun(false); break;
          case 'seek': seek(b.t); break; case 'nudge': seek(mt() + b.d); break;
          case 'shift': pb.offset += b.d; break; case 'offset': pb.offset = b.v; break;
          case 'jump': { const c = files.get(pb.path).cues[b.i]; if (c) seek(c[0] + pb.offset + 50); break; }
          case 'hide': pb.hidden = b.v; break; case 'autosync': pb.autoSync = b.v; break;
          case 'stop': pb.path = null; break; case 'test': break; case 'playUrl': break;
          default: return err(res, 400, 'أمر غير معروف');
        }
        if (pb.path) { files.get(pb.path).off = pb.offset; files.get(pb.path).pos = mt(); }
        return ok(res, state()); }
      default: return err(res, 404, 'غير موجود');
    }
  });
}).listen(Number(process.argv[2] || 8765), () => console.log('mock tv ready'));
