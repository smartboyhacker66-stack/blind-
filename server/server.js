'use strict';
const crypto = require('crypto');
const http = require('http');
const auth = require('./auth.js');
const { createStore, START_BALANCE } = require('./store.js');
const { Hub } = require('./hub.js');
const { createAdmin, setupWebhook, botUsername } = require('./admin.js');
const { Race, VEHICLES } = require('./race.js');
const { makeGoogleVerifier, fetchGoogleJwks, makeFirebaseVerifier, fetchFirebaseJwks } = require('./google.js');
const { makeMailer } = require('./mail.js');

const levelOf = (wins) => Math.floor((wins || 0) / 9) + 1;

function makeCtl(store, banned = new Set(), hub = null) {
  const linkCodes = new Map();
  return {
    linkCodes,
    botName: '',
    async linkTelegram(code, chatId) {
      const key = String(code).toUpperCase();
      const c = linkCodes.get(key);
      if (!c || c.exp < Date.now()) return null;
      linkCodes.delete(key);
      await store.updateUser(c.id, { tgChat: String(chatId) });
      const rec = await store.getUser(c.id);
      return rec ? rec.name : null;
    },
    async setBanned(id, on) {
      await store.updateUser(id, { banned: on });
      if (on) { banned.add(id); if (hub) hub.leave({ id }); } else banned.delete(id);
    },
  };
}

function createApp(store, hub, opts = {}) {
  const ctl = opts.ctl || makeCtl(store);
  const race = opts.race || new Race();
  const resetCodes = new Map();
  const OFFICIAL_EMAIL = (process.env.OFFICIAL_EMAIL || 'bits.headquarter505@gmail.com').toLowerCase();
  const OFFICIAL_NAME = 'Blind Indian Tech Support';
  const googleVerify = opts.googleVerifier || makeGoogleVerifier({ clientId: process.env.GOOGLE_WEB_CLIENT_ID || '', fetchJwks: fetchGoogleJwks });
  const googleConfigured = !!(opts.googleVerifier || opts.firebaseVerifier || process.env.GOOGLE_WEB_CLIENT_ID || process.env.FIREBASE_PROJECT_ID);
  const firebaseVerify = opts.firebaseVerifier || makeFirebaseVerifier({ projectId: process.env.FIREBASE_PROJECT_ID || '', fetchJwks: fetchFirebaseJwks });
  const legacyAuth = opts.googleOnly !== true && opts.legacyAuth !== false && process.env.ALLOW_LEGACY_LOGIN !== '0';   // यूज़रनेम लॉगिन बंद; ईमेल कोड से लॉगिन चालू   // उत्पादन में हमेशा बंद: यूज़रनेम/पासवर्ड से रजिस्टर और लॉगिन नहीं
  const googleOnly = !legacyAuth;
  const mailer = opts.mailer || makeMailer(process.env);
  const adminPanelToken = opts.adminToken !== undefined ? opts.adminToken : (process.env.ADMIN_PANEL_TOKEN || '');
  const makeInvoice = () => 'BITS-INV-' + Date.now() + '-' + crypto.randomBytes(3).toString('hex').toUpperCase();
  const FREE_VEHICLES = ['bike_nimble'];
  const DEFAULT_PRICES = { engine_fast: 3000, engine_heavy: 3000, engine_super: 5000, veh_bike_sprint: 1000, veh_bike_cruiser: 1000, veh_car_sedan: 1000, veh_car_heavy: 1000, veh_car_sport: 1000, name_verify: 300, gem_pack: 500, golden_1: 30, golden_5: 150, patch_gems: 20, puncture_patch: 40 };
  const squash = (n) => String(n || '').normalize('NFC').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
  // "Blind Indian Tech Support" या BITS जैसे नाम सिर्फ़ आधिकारिक खाते के लिए
  const reservedName = (n) => { const q = squash(n); return q.includes('blindindiantechsupport') || q === 'bits' || q.startsWith('bitsofficial') || q.includes('bitsadmin'); };
  const hashSub = (sub) => crypto.createHash('sha256').update('bh-google:' + sub).digest('hex');
  async function uniqueName(base) {
    let name = (base || 'Player').slice(0, 16).trim() || 'Player';
    if (reservedName(name)) name = 'Player';
    if (await store.getVerifiedBySquash(squash(name))) name = 'Anonymous';   // किसी का सत्यापित नाम हो तो नया खिलाड़ी Anonymous
    let n = 1, cand = name;
    while (await store.getUserByName(auth.nameKey(cand))) { n += 1; cand = name.slice(0, 16 - String(n).length) + n; }
    return cand;
  }
  // गाड़ी की कीमत और गुण: एडमिन बॉट से बदलें (/vehicle), बिल्ड की ज़रूरत नहीं
  const VIP_ID = 'vip_super_bike';
  const FUEL = { standard: 50, heavy: 900 };
  const VIP_PRICE_DEFAULT = 50000;
  async function vipPrice() { return Number((JSON.parse((await store.getSetting('vehicleConfig')) || '{}')[VIP_ID] || {}).price) || VIP_PRICE_DEFAULT; }
  const VEHICLE_DEFAULTS = { bike_nimble: { price: 0, label: 'Nimble bike', free: true }, veh_bike_sprint: { price: 1000, label: 'Sprint bike' }, veh_bike_cruiser: { price: 1000, label: 'Cruiser bike' }, veh_car_sedan: { price: 1000, label: 'Sedan car' }, veh_car_sport: { price: 1000, label: 'Sport car' }, veh_car_heavy: { price: 1000, label: 'Heavy car' } };
  async function getVehicleConfig() { return { ...VEHICLE_DEFAULTS, ...JSON.parse((await store.getSetting('vehicleConfig')) || '{}') }; }
  async function getPrices() { const c = await getVehicleConfig(); const out = { ...DEFAULT_PRICES, ...JSON.parse((await store.getSetting('prices')) || '{}') }; for (const [k, v] of Object.entries(c)) if (!v.free) out[k] = v.price; return out; }
  async function raceSetup(uid, v) {
    const rec = await store.getUser(uid);
    const owned = (rec && rec.owned) || [];
    let vehicle = 'bike_nimble';
    if (VEHICLES[v]) {
      if (v === VIP_ID) { if (owned.includes(VIP_ID)) vehicle = v; }
      else if (FREE_VEHICLES.includes(v) || owned.includes('veh_' + v)) vehicle = v;
    }
    const dm = ((rec && rec.damaged) || {})[vehicle];
    const f = (rec && rec.fuel) || {};
    const fuel = vehicle === VIP_ID ? (f.heavy || 0) : (f.standard || 0) + 6;
    return { vehicle, fuel, damaged: dm && dm.length ? dm : null };
  }
  async function raceAfter(uid) {
    const bill = race.bill(uid);
    if (bill) {
      const rec = await store.getUser(uid); const f = { ...((rec && rec.fuel) || {}) };
      const kind = bill.vehicle === VIP_ID ? 'heavy' : 'standard';
      const charge = Math.max(0, bill.used - (kind === 'standard' ? 6 : 0));
      f[kind] = Math.max(0, Math.round(((f[kind] || 0) - charge) * 10) / 10);
      await store.updateUser(uid, { fuel: f });
    }
    const dmg = race.damage(uid);
    if (dmg) { const rec = await store.getUser(uid); const d = { ...((rec && rec.damaged) || {}) }; d[dmg.vehicle] = dmg.parts; await store.updateUser(uid, { damaged: d }); }
  }
  async function recordPurchase(rec, item, price) {
    const invoice = makeInvoice();
    const prev = (rec && rec.history) || [];
    const hist = [...prev, { item, price, at: Date.now(), invoice }].slice(-100);
    if (prev.length === 0 && rec && rec.email) mailer.firstPurchase(rec.email, rec.name, invoice, item, price);
    return { invoice, hist };
  }
  const PART_DEFAULTS = { tire_set: { price: 100, label: 'Tire Set' }, brake_pads: { price: 150, label: 'Brake Pads' }, standard_suspension: { price: 250, label: 'Standard Suspension' }, servicing: { price: 150, label: 'Servicing' }, hp_suspension: { price: 5000, label: 'High-Performance Suspension', vip: true }, titanium_exhaust: { price: 4000, label: 'Titanium Exhaust', vip: true }, alloy_wheel: { price: 3500, label: 'Super Alloy Wheel', vip: true }, nitro_head: { price: 8000, label: 'Turbo Nitro Engine Head', vip: true }, vip_servicing: { price: 2500, label: 'VIP Servicing', vip: true } };
  async function getParts() {
    const cfg = JSON.parse((await store.getSetting('partsConfig')) || '{}'); const out = {};
    for (const [k, v] of Object.entries(PART_DEFAULTS)) out[k] = { ...v, ...(cfg[k] || {}) };
    return out;
  }
  async function getRoutes() { return JSON.parse((await store.getSetting('routes')) || '{}'); }
  async function saveRoutes(r) { await store.setSetting('routes', JSON.stringify(r)); }
  const banned = opts.banned || new Set();
  const admin = opts.admin || null;
  let notifCache = { at: 0, list: [] };
  const sessions = new Map();           // tokenKey -> {id}
  const users = new Map();
  const chatLast = new Map();
  const chatRooms = new Map();
  let chatSeq = 0;
  ctl.onConsent = (id, status) => { const u = users.get(id); if (u) u.consent = status; };
  const DAY = 86400000;
  const payFails = new Map();
  const emailCodes = new Map();
  async function reactivate(id, why) {
    const rec = await store.getUser(id);
    if (!rec || rec.permaBanned) return rec && rec.permaBanned ? 'permanent' : null;
    await store.updateUser(id, { banned: false, suspendedAt: 0, suspendedUntil: 0, suspendReason: '' });
    banned.delete(id); const u = users.get(id); if (u) users.delete(id);
    if (rec.email) mailer.reactivated(rec.email, rec.name, Date.now());
    return 'ok';
  }
  // समय पूरा हो चुका निलंबन अपने-आप हटाना (लॉगिन, सेशन जाँच और हर मिनट की सफ़ाई में)
  async function refreshSuspension(rec) {
    if (rec && rec.banned && !rec.permaBanned && rec.suspendedUntil && rec.suspendedUntil <= Date.now()) { await reactivate(rec.id); return { ...rec, banned: false, suspendedUntil: 0 }; }
    return rec;
  }
  const suspended = new Map();
  ctl.suspend = async (id, days, reason) => {
    const rec = await store.getUser(id);
    if (!rec || rec.permaBanned) return null;
    const at = Date.now(); const until = at + days * DAY;
    await store.updateUser(id, { banned: true, suspendedAt: at, suspendedUntil: until, suspendReason: reason || '' });
    banned.add(id); if (hub) hub.leave({ id }); suspended.set(id, until);
    if (rec.email) mailer.suspended(rec.email, rec.name, at, days, until, reason || '');
    return { at, until };
  };
  ctl.reactivate = reactivate;
  ctl.permaBan = async (id, reason) => {
    const rec = await store.getUser(id);
    if (!rec) return null;
    await store.updateUser(id, { banned: true, permaBanned: true, banReason: reason || '' });
    banned.add(id); if (hub) hub.leave({ id }); suspended.delete(id);
    if (rec.email) mailer.banned(rec.email, rec.name, reason || '', Date.now());
    return true;
  };
  setInterval(async () => { for (const [id, until] of Array.from(suspended.entries())) { if (until <= Date.now()) { suspended.delete(id); await reactivate(id); } } }, 60000).unref();
  ctl.notifyEmail = async (id, text) => { const rec = await store.getUser(id); if (rec && rec.email) await mailer.notice(rec.email, rec.name, text); };              // id -> {id, name}
  const failures = new Map();           // id -> {n, until}
  const ipHits = new Map();             // ip -> [timestamps]

  function limited(ip, max, windowMs) {
    const t = Date.now();
    const arr = (ipHits.get(ip) || []).filter((x) => t - x < windowMs);
    arr.push(t);
    ipHits.set(ip, arr);
    return arr.length > max;
  }

  async function userFromToken(req) {
    const h = req.headers['authorization'] || '';
    const m = /^Bearer (.+)$/.exec(h);
    if (!m) return null;
    const key = auth.tokenKey(m[1]);
    let s = sessions.get(key);
    if (!s) {
      s = await store.getSession(key);
      if (!s) return null;
      sessions.set(key, s);
    }
    let u = users.get(s.id);
    if (!u) {
      const rec = await store.getUser(s.id);
      if (!rec) return null;
      if (rec.banned && !rec.permaBanned && rec.suspendedUntil && rec.suspendedUntil <= Date.now()) { rec.banned = false; store.updateUser(rec.id, { banned: false, suspendedAt: 0, suspendedUntil: 0, suspendReason: '' }); if (rec.email) mailer.reactivated(rec.email, rec.name, Date.now()); }
      if (rec.banned) banned.add(rec.id);
      u = { id: rec.id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na' };
      users.set(u.id, u);
    }
    if (banned.has(u.id)) return null;
    return { user: u, key };
  }

  async function newSession(id) {
    const token = auth.newToken();
    const key = auth.tokenKey(token);
    const s = { id, createdAt: Date.now() };
    sessions.set(key, s);
    await store.putSession(key, s);
    return token;
  }

  function readBody(req, max = 8192) {
    return new Promise((resolve, reject) => {
      let data = '';
      req.on('data', (c) => { data += c; if (data.length > max) { reject(new Error('big')); req.destroy(); } });
      req.on('end', () => { try { resolve(data ? JSON.parse(data) : {}); } catch (e) { reject(e); } });
      req.on('error', reject);
    });
  }

  function send(res, code, obj) {
    const body = JSON.stringify(obj);
    res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
    res.end(body);
  }

  const errStatus = { not_found: 404, already_in_room: 409, room_full: 409, own_room: 409, not_waiting: 409,
    not_playing: 409, not_your_turn: 409, too_soon: 429, bad_shot: 400, banned: 403 };

  async function handle(req, res) {
    const url = new URL(req.url, 'http://x');
    const path = url.pathname;
    const ip = (req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').toString().split(',')[0].trim();

    if (path === '/' ) { res.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' }); return res.end('Blind Carrom server is running'); }
    if (path === '/api/vehicles' && req.method === 'GET') { const v = await getVehicleConfig(); delete v[VIP_ID]; return send(res, 200, { vehicles: v }); }
    if (path === '/api/shop' && req.method === 'GET') {
      const routes = await getRoutes();
      const list = Object.entries(routes).filter(([, r]) => r.active).map(([id, r]) => ({ id, name: r.name, from: r.from, to: r.to, stationCount: r.stations.length, totalKm: r.stations[r.stations.length - 1].km, price: r.price }));
      return send(res, 200, { open: (await store.getSetting('shopOpen')) === '1', opensOn: '12 December 2026', prices: await getPrices(), routes: list });
    }

    if (path === '/api/coins/rate' && req.method === 'GET') {
      return send(res, 200, { on: (await store.getSetting('convertOn')) === '1', rate: Number(await store.getSetting('coinRate')) || 5 });
    }

    if (path === '/admin' && req.method === 'GET') {
      const esc = (x) => String(x == null ? '' : x).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
      const tok = url.searchParams.get('token') || '';
      const okTok = adminPanelToken && tok.length === adminPanelToken.length && crypto.timingSafeEqual(Buffer.from(tok), Buffer.from(adminPanelToken));
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      res.setHeader('Cache-Control', 'no-store');
      if (!okTok) { res.statusCode = 403; return res.end('<!doctype html><html lang="hi"><meta charset="utf-8"><title>एडमिन पैनल</title><body><main><h1>एडमिन पैनल</h1><p>सही टोकन चाहिए. पता के अंत में ?token=आपका_टोकन जोड़िए.</p></main></body></html>'); }
      const vc = await getVehicleConfig(); const fuelP = FUEL; const pc = await getParts();
      const users = await store.listUsers(200);
      const rows = (o, fmt) => Object.entries(o).map(([k, v]) => `<tr><th scope="row">${esc(k)}</th><td>${esc(fmt(v))}</td></tr>`).join('');
      const html = `<!doctype html><html lang="hi"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>एडमिन पैनल - Blind Hub</title><style>body{font-family:sans-serif;font-size:1.1rem;line-height:1.6;max-width:60rem;margin:auto;padding:1rem}table{border-collapse:collapse;width:100%;margin-bottom:2rem}th,td{border:1px solid #666;padding:.5rem;text-align:left}a:focus,button:focus{outline:3px solid #06c}</style></head><body><main><h1>Blind Hub एडमिन पैनल</h1><p>बदलाव के लिए Telegram बॉट के आदेश इस्तेमाल करें: /vehicle, /price, /shop, /promo.</p>
<h2>गाड़ियों की कीमत (गेम रुपये)</h2><table><tbody>${rows(vc, (v) => (v.free ? 'मुफ़्त' : v.price))}</tbody></table>
<h2>ईंधन की कीमत (प्रति लीटर)</h2><table><tbody>${rows(fuelP, (v) => v)}</tbody></table>
<h2>पुर्ज़ों की कीमत</h2><table><tbody>${rows(pc, (v) => v.label + ': ' + v.price + (v.vip ? ' (VIP)' : ''))}</tbody></table>
<h2>खिलाड़ी (${users.length})</h2><table><thead><tr><th scope="col">नाम</th><th scope="col">गेम रुपये</th><th scope="col">मिली चीज़ें</th><th scope="col">सत्यापित</th></tr></thead><tbody>${users.map((u) => `<tr><td>${esc(u.name)}</td><td>${esc(u.balance)}</td><td>${esc(((u.owned) || []).length)}</td><td>${u.official ? 'हाँ' : 'नहीं'}</td></tr>`).join('')}</tbody></table></main></body></html>`;
      return res.end(html);
    }

    if (path === '/api/ping') return send(res, 200, { ok: true, t: Date.now(), store: store.kind, google: googleConfigured, firebase: !!(opts.firebaseVerifier || process.env.FIREBASE_PROJECT_ID), version: '9.1' });

    if (admin && req.method === 'POST' && path === `/tg/${admin.secret}`) {
      if (req.headers['x-telegram-bot-api-secret-token'] !== admin.secret) return send(res, 403, { error: 'forbidden' });
      let upd = {};
      try { upd = await readBody(req); } catch (e) { return send(res, 400, { error: 'bad_request' }); }
      send(res, 200, { ok: true });
      admin.handleUpdate(upd).catch((e) => console.error('बॉट त्रुटि:', e && e.message));
      return;
    }

    if (path === '/api/notifications' && req.method === 'GET') {
      if (Date.now() - notifCache.at > 20000) {
        notifCache = { at: Date.now(), list: await store.listNotifications(100) };
      }
      return send(res, 200, { notifications: notifCache.list });
    }

    let body = {};
    if (req.method === 'POST') {
      try { body = await readBody(req, path === '/api/consent' ? 6000000 : 8192); } catch (e) { return send(res, 400, { error: 'bad_request' }); }
    }

    if (path === '/api/login/google' && req.method === 'POST') {
      if (limited(ip + ':glogin', 30, 3600000)) return send(res, 429, { error: 'too_many' });
      const g = (body.firebaseToken ? await firebaseVerify(body.firebaseToken) : null) || await googleVerify(body.idToken);
      if (!g) return send(res, googleConfigured ? 401 : 503, { error: googleConfigured ? 'bad_google' : 'google_not_configured' });
      const key = hashSub(g.sub);
      let rec = await store.getUserByGoogleKey(key);
      let isNew = false;
      rec = await refreshSuspension(rec);
      const dev = { model: String((body.device && body.device.model) || '').slice(0, 40), android: String((body.device && body.device.android) || '').slice(0, 12) };
      const official = g.emailVerified && g.email === OFFICIAL_EMAIL;
      if (!rec) {
        let id;
        for (let i = 0; i < 5; i++) { id = auth.genId(); if (!(await store.getUser(id))) break; }
        let name = official ? OFFICIAL_NAME : await uniqueName(g.name || (g.email || '').split('@')[0].replace(/[^\p{L}\p{N}_]/gu, '').slice(0, 16) || 'Player');
        if (official) { const taken = await store.getUserByName(auth.nameKey(OFFICIAL_NAME)); if (taken) name = await uniqueName('Admin'); }
        rec = { id, name, nameLower: auth.nameKey(name), googleKey: key, createdAt: Date.now(), wins: 0, losses: 0, balance: START_BALANCE, birthYear: 0, minor: false, guardian: '', consent: 'na', official, nameChangedAt: 0, email: g.emailVerified ? g.email : '', device: dev, nameVerified: official, nameSquash: official ? squash(name) : '' };
        await store.putUser(rec);
        isNew = true;
        if (rec.email) mailer.welcome(rec.email, rec.name, dev);
      } else if (official && !rec.official) { await store.updateUser(rec.id, { official: true }); rec.official = true; }
      if (rec && !rec.email && g.emailVerified) { await store.updateUser(rec.id, { email: g.email }); rec.email = g.email; }
      if (rec.banned) return send(res, 403, rec.permaBanned ? { error: 'banned', permanent: true, reason: rec.banReason || '' } : { error: 'suspended', until: rec.suspendedUntil || 0, reason: rec.suspendReason || '' });
      const token = await newSession(rec.id);
      users.set(rec.id, { id: rec.id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na' });
      return send(res, 200, { id: rec.id, name: rec.name, token, wins: rec.wins || 0, losses: rec.losses || 0, level: levelOf(rec.wins), verified: !!rec.official, minor: !!rec.minor, consent: rec.consent || 'na', needBirthYear: !rec.birthYear, isNew, needOrigin: !rec.origin });
    }

    if (path === '/api/email/start' && req.method === 'POST') {
      const em = String(body.email || '').trim().toLowerCase();
      if (!/^[^\s@]{1,64}@[^\s@]{3,255}$/.test(em)) return send(res, 400, { error: 'bad_email' });
      if (limited(ip + ':eml', 8, 3600000) || limited('em:' + em, 5, 3600000)) return send(res, 429, { error: 'too_many' });
      const code = String(100000 + crypto.randomInt(900000));
      emailCodes.set(em, { hash: crypto.createHash('sha256').update(code).digest('hex'), exp: Date.now() + 600000, tries: 0 });
      mailer.send(em, 'Your Blind Hub login code', `Hello,\n\nYour Blind Hub login code is: ${code}\n\nThis code is valid for 10 minutes. Enter it in the app to sign in.\nIf you did not request this code, you can ignore this email.`);
      return send(res, 200, { ok: true });
    }

    if (path === '/api/email/verify' && req.method === 'POST') {
      const em = String(body.email || '').trim().toLowerCase();
      const c = emailCodes.get(em);
      if (!c || c.exp < Date.now() || c.tries >= 5) return send(res, 400, { error: 'bad_code' });
      if (crypto.createHash('sha256').update(String(body.code || '').trim()).digest('hex') !== c.hash) { c.tries += 1; return send(res, 400, { error: 'bad_code' }); }
      emailCodes.delete(em);
      const key = hashSub('email:' + em);
      let rec = await store.getUserByGoogleKey(key);
      rec = await refreshSuspension(rec);
      const dev = { model: String((body.device && body.device.model) || '').slice(0, 40), android: String((body.device && body.device.android) || '').slice(0, 12) };
      if (!rec) {
        // v9: नए खाते सिर्फ़ Google (Firebase) से बनते हैं; ईमेल-कोड सिर्फ़ पहले से बने खातों के लिए
        if (opts.emailSignup !== true && process.env.ALLOW_EMAIL_SIGNUP !== '1') return send(res, 410, { error: 'use_google' });
        let id;
        for (let i = 0; i < 5; i++) { id = auth.genId(); if (!(await store.getUser(id))) break; }
        const base = em.split('@')[0].replace(/[^\p{L}\p{N}_]/gu, '').slice(0, 16) || 'Player';
        const name = await uniqueName(base);
        rec = { id, name, nameLower: auth.nameKey(name), googleKey: key, createdAt: Date.now(), wins: 0, losses: 0, balance: START_BALANCE, birthYear: 0, minor: false, guardian: '', consent: 'na', official: false, nameChangedAt: 0, email: em, device: dev, nameVerified: false, nameSquash: '', loginType: 'email' };
        await store.putUser(rec);
        mailer.welcome(em, name, dev);
      }
      if (rec.banned) return send(res, 403, rec.permaBanned ? { error: 'banned', permanent: true, reason: rec.banReason || '' } : { error: 'suspended', until: rec.suspendedUntil || 0, reason: rec.suspendReason || '' });
      const token = await newSession(rec.id);
      users.set(rec.id, { id: rec.id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na' });
      mailer.send(em, 'Blind Hub account activated', `Hello ${rec.name},\n\nYour login was successful and your Blind Hub account is activated.\n\nIf this was not you, contact bits.headquarter505@gmail.com.`);
      return send(res, 200, { id: rec.id, name: rec.name, token, wins: rec.wins || 0, losses: rec.losses || 0, level: levelOf(rec.wins), verified: !!rec.official, minor: !!rec.minor, consent: rec.consent || 'na', needBirthYear: !rec.birthYear, message: 'Login successful. Your account is activated.' });
    }

    if (path === '/api/legacy/claim' && req.method === 'POST') {
      if (limited(ip + ':claim', 10, 3600000)) return send(res, 429, { error: 'too_many' });
      const g = await googleVerify(body.idToken);
      if (!g) return send(res, 401, { error: 'bad_google' });
      let id = auth.normaliseId(body.username);
      if (!auth.isOurId(id)) { const by = await store.getUserByName(auth.nameKey(body.username || '')); if (by) id = by.id; }
      const rec = auth.isOurId(id) ? await store.getUser(id) : null;
      const f = failures.get(id || '');
      if (f && f.until > Date.now()) return send(res, 429, { error: 'locked' });
      if (!rec || !rec.hash || !auth.verifyPassword(String(body.password || ''), rec.salt, rec.hash)) {
        if (id) { const n = ((f && f.n) || 0) + 1; failures.set(id, { n: n >= 5 ? 0 : n, until: n >= 5 ? Date.now() + 5 * 60000 : 0 }); }
        return send(res, 401, { error: 'bad_login' });
      }
      if (rec.googleKey) return send(res, 409, { error: 'already_linked' });
      const key = hashSub(g.sub);
      const other = await store.getUserByGoogleKey(key);
      if (other && other.id !== rec.id) return send(res, 409, { error: 'google_in_use' });
      if (rec.banned) return send(res, 403, { error: 'banned' });
      const official = g.emailVerified && g.email === OFFICIAL_EMAIL;
      const patch = { googleKey: key, salt: '', hash: '' };      // पुराना पासवर्ड हमेशा के लिए हट गया
      if (g.emailVerified) patch.email = g.email;
      if (official) patch.official = true;
      await store.updateUser(rec.id, patch);
      failures.delete(id);
      const token = await newSession(rec.id);
      users.set(rec.id, { id: rec.id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na' });
      return send(res, 200, { id: rec.id, name: rec.name, token, wins: rec.wins || 0, losses: rec.losses || 0, level: levelOf(rec.wins), verified: !!official || !!rec.official, minor: !!rec.minor, consent: rec.consent || 'na', needBirthYear: !rec.birthYear });
    }

    if (path === '/api/register' && req.method === 'POST') {
      // v9: नए खाते सिर्फ़ Google (Firebase) से; यूज़रनेम से नया खाता बंद (पुराने खाते लॉगिन कर सकते हैं)
      if (googleOnly || (opts.legacyRegister !== true && process.env.ALLOW_LEGACY_REGISTER !== '1')) return send(res, 410, { error: 'google_only' });
      if (limited(ip + ':reg', 20, 3600000)) return send(res, 429, { error: 'too_many' });
      const name = auth.validateName(body.name);
      if (!name) return send(res, 400, { error: 'bad_name' });
      if (!auth.validatePassword(body.password)) return send(res, 400, { error: 'bad_password' });
      const birthYear = Number(body.birthYear) || 0;
      const guardian = String(body.guardian || '').trim().slice(0, 40);
      const nowYear = new Date().getFullYear();
      if (birthYear && (birthYear < nowYear - 120 || birthYear > nowYear)) return send(res, 400, { error: 'bad_birth' });
      const minor = birthYear > 0 && (nowYear - birthYear) < 13;
      if (minor && guardian.length < 3) return send(res, 400, { error: 'guardian_needed' });
      if (reservedName(name)) return send(res, 403, { error: 'reserved_name' });
      const nameLower = auth.nameKey(name);
      if (await store.getUserByName(nameLower)) return send(res, 409, { error: 'name_taken' });
      let id;
      for (let i = 0; i < 5; i++) {
        const cand = auth.genId();
        if (!(await store.getUser(cand))) { id = cand; break; }
      }
      if (!id) return send(res, 500, { error: 'try_again' });
      const { salt, hash } = auth.hashPassword(body.password);
      await store.putUser({ id, name, salt, hash, createdAt: Date.now(), wins: 0, losses: 0, balance: START_BALANCE,
        birthYear, minor, guardian: minor ? guardian : '', nameLower, consent: minor ? 'none' : 'na' });
      const token = await newSession(id);
      users.set(id, { id, name, minor, consent: minor ? 'none' : 'na' });
      if (admin) admin.notifyAdmin(`नया खाता बना: ${name}`);
      return send(res, 200, { id, name, token, wins: 0, losses: 0, level: 1, minor, consent: minor ? 'none' : 'na' });
    }

    if (path === '/api/login' && req.method === 'POST') {
      if (googleOnly) return send(res, 410, { error: 'google_only' });
      if (limited(ip + ':login', 30, 600000)) return send(res, 429, { error: 'too_many' });
      let id = auth.normaliseId(body.id);
      if (!auth.isOurId(id) && body.username) {
        const byName = await store.getUserByName(auth.nameKey(body.username));
        if (byName) id = byName.id;
      }
      if (googleOnly && auth.isOurId(id)) { const gr = await store.getUser(id); if (gr && gr.googleKey) return send(res, 403, { error: 'use_google' }); }
      if (!auth.isOurId(id) || !auth.validatePassword(body.password)) return send(res, 401, { error: 'bad_login' });
      const f = failures.get(id);
      if (f && f.until > Date.now()) return send(res, 429, { error: 'locked', retryMs: f.until - Date.now() });
      const rec = await store.getUser(id);
      if (!rec || !auth.verifyPassword(body.password, rec.salt, rec.hash)) {
        const n = ((f && f.n) || 0) + 1;
        failures.set(id, { n, until: n >= 5 ? Date.now() + 5 * 60000 : 0 });
        if (n >= 5) failures.set(id, { n: 0, until: Date.now() + 5 * 60000 });
        return send(res, 401, { error: 'bad_login' });
      }
      if (rec.banned) return send(res, 403, { error: 'banned' });
      failures.delete(id);
      const token = await newSession(id);
      users.set(id, { id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na' });
      return send(res, 200, { id, name: rec.name, token, wins: rec.wins || 0, losses: rec.losses || 0, level: levelOf(rec.wins), minor: !!rec.minor, consent: rec.consent || 'na' });
    }

    if (path === '/api/password/forgot' && req.method === 'POST') {
      if (googleOnly) return send(res, 410, { error: 'google_only' });
      if (limited(ip + ':forgot', 10, 3600000)) return send(res, 429, { error: 'too_many' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      if (rec && rec.tgChat && admin && !limited(rec.id + ':fcode', 1, 60000)) {
        const code = String(Math.floor(100000 + Math.random() * 900000));
        resetCodes.set(rec.id, { hash: crypto.createHash('sha256').update(code).digest('hex'), exp: Date.now() + 600000, tries: 0 });
        admin.sendTo(rec.tgChat, `Blind Hub: आपका पासवर्ड बदलने का कोड ${code} है. यह 10 मिनट चलेगा. किसी को मत बताइए.`);
      }
      return send(res, 200, { ok: true });
    }

    if (path === '/api/password/reset' && req.method === 'POST') {
      if (googleOnly) return send(res, 410, { error: 'google_only' });
      if (limited(ip + ':reset', 20, 3600000)) return send(res, 429, { error: 'too_many' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      const c = rec && resetCodes.get(rec.id);
      if (!rec || !c || c.exp < Date.now() || c.tries >= 5) return send(res, 400, { error: 'bad_code' });
      if (!auth.validatePassword(body.newPassword)) return send(res, 400, { error: 'bad_password' });
      if (crypto.createHash('sha256').update(String(body.code || '')).digest('hex') !== c.hash) { c.tries += 1; return send(res, 400, { error: 'bad_code' }); }
      resetCodes.delete(rec.id);
      const pw = auth.hashPassword(body.newPassword);
      await store.updateUser(rec.id, { salt: pw.salt, hash: pw.hash });
      await store.deleteSessionsOf(rec.id);
      for (const [k, sess] of Array.from(sessions.entries())) if (sess.id === rec.id) sessions.delete(k);
      users.delete(rec.id);
      return send(res, 200, { ok: true });
    }

    // आगे के सारे रास्तों में लॉगिन ज़रूरी
    const a = await userFromToken(req);
    if (!a) return send(res, 401, { error: 'unauthorized' });
    const user = a.user;
    hub.touch(user.id);

    const gated = path.startsWith('/api/rooms') || path === '/api/shoot' || path === '/api/state' || path.startsWith('/api/race');
    if (gated && user.minor && user.consent === 'none') return send(res, 403, { error: 'consent_needed' });

    const reply = (r) => {
      if (r && r.error) return send(res, errStatus[r.error] || 400, r);
      return send(res, 200, r);
    };

    if (path === '/api/account/delete' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (!rec || !auth.verifyPassword(String(body.password || ''), rec.salt, rec.hash)) return send(res, 401, { error: 'bad_login' });
      await store.deleteUser(user.id);
      for (const [k, sess] of Array.from(sessions.entries())) if (sess.id === user.id) sessions.delete(k);
      users.delete(user.id);
      hub.leave({ id: user.id });
      return send(res, 200, { ok: true });
    }

    if (path === '/api/google/link' && req.method === 'POST') {
      const g = await googleVerify(body.idToken);
      if (!g) return send(res, 401, { error: 'bad_google' });
      const key = hashSub(g.sub);
      const other = await store.getUserByGoogleKey(key);
      if (other && other.id !== user.id) return send(res, 409, { error: 'google_in_use' });
      const official = g.emailVerified && g.email === OFFICIAL_EMAIL;
      const patch = { googleKey: key };
      if (g.emailVerified) patch.email = g.email;
      if (official) { patch.official = true; }
      await store.updateUser(user.id, patch);
      return send(res, 200, { ok: true, verified: official });
    }

    if (path === '/api/username/change' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      const name = auth.validateName(String(body.name || ''));
      if (!name) return send(res, 400, { error: 'bad_name' });
      if (reservedName(name) && !(rec && rec.official)) return send(res, 403, { error: 'reserved_name' });
      if (rec && rec.nameVerified) return send(res, 403, { error: 'name_locked' });
      const vv = await store.getVerifiedBySquash(squash(name));
      if (vv && vv.id !== user.id) return send(res, 409, { error: 'name_taken' });
      const wait = ((rec && rec.nameChangedAt) || 0) + 864000000 - Date.now();
      if (wait > 0) return send(res, 429, { error: 'too_soon', days: Math.ceil(wait / 86400000) });
      const taken = await store.getUserByName(auth.nameKey(name));
      if (taken && taken.id !== user.id) return send(res, 409, { error: 'name_taken' });
      await store.updateUser(user.id, { name, nameLower: auth.nameKey(name), nameChangedAt: Date.now() });
      user.name = name;
      return send(res, 200, { ok: true, name });
    }

    if (path === '/api/vip/buy' && req.method === 'POST') {
      if ((await store.getSetting('shopOpen')) !== '1') return send(res, 403, { error: 'shop_closed' });
      const rec = await store.getUser(user.id);
      const owned = (rec && rec.owned) || [];
      if (owned.includes(VIP_ID)) return send(res, 409, { error: 'already_owned' });
      const price = await vipPrice();
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < price) return send(res, 402, { error: 'insufficient', balance: bal || 0, price });
      const nb = await store.adjustBalance(user.id, -price);
      const fuel = { ...((rec && rec.fuel) || {}), heavy: ((rec && rec.fuel && rec.fuel.heavy) || 0) + 40 };
      const pr = await recordPurchase(rec, VIP_ID, price);
      await store.updateUser(user.id, { owned: [...owned, VIP_ID], fuel, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, heavyFuelLitres: fuel.heavy, invoice: pr.invoice });
    }

    if (path === '/api/fuel/buy' && req.method === 'POST') {
      const kind = body.kind === 'heavy' ? 'heavy' : 'standard';
      const litres = Math.floor(Number(body.litres) || 0);
      if (litres < 1 || litres > 200) return send(res, 400, { error: 'bad_litres' });
      const rec = await store.getUser(user.id);
      const owned = (rec && rec.owned) || [];
      if (kind === 'heavy' && !owned.includes(VIP_ID)) return send(res, 403, { error: 'vip_required' });
      const cost = litres * FUEL[kind];
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await store.adjustBalance(user.id, -cost);
      const fuel = { ...((rec && rec.fuel) || {}) };
      fuel[kind] = (fuel[kind] || 0) + litres;
      const pr = await recordPurchase(rec, `fuel_${kind}_${litres}L`, cost);
      await store.updateUser(user.id, { fuel, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, fuel, invoice: pr.invoice });
    }

    if (path === '/api/fuel/refuel' && req.method === 'POST') {
      // भारी ईंधन सिर्फ़ VIP बाइक में; किसी और गाड़ी में डालने पर इंजन फटता है (WRECKED)
      const target = String(body.vehicle || '');
      const kind = body.kind === 'heavy' ? 'heavy' : 'standard';
      const rec = await store.getUser(user.id);
      const fuel = { ...((rec && rec.fuel) || {}) };
      if (kind === 'heavy' && target !== VIP_ID) {
        const wrecked = [...new Set([...((rec && rec.wrecked) || []), target])];
        await store.updateUser(user.id, { wrecked });
        return send(res, 200, { ok: false, status: 'WRECKED', sound: 'loud_engine_blast' });
      }
      const litres = Math.floor(Number(body.litres) || 0);
      if (litres < 1 || (fuel[kind] || 0) < litres) return send(res, 400, { error: 'not_enough_fuel' });
      fuel[kind] -= litres;
      await store.updateUser(user.id, { fuel });
      return send(res, 200, { ok: true, status: 'REFUELED', fuel });
    }

    if (path === '/api/parts' && req.method === 'GET') {
      const rec = await store.getUser(user.id);
      const hasVip = ((rec && rec.owned) || []).includes(VIP_ID);
      const all = await getParts();
      const parts = Object.fromEntries(Object.entries(all).filter(([, v]) => !v.vip || hasVip));
      return send(res, 200, { parts, mine: (rec && rec.parts) || {}, damaged: (rec && rec.damaged) || {}, fuel: (rec && rec.fuel) || {} });
    }

    if (path === '/api/parts/buy' && req.method === 'POST') {
      const id = String(body.part || '');
      const qty = Math.max(1, Math.min(10, Math.floor(Number(body.qty) || 1)));
      const all = await getParts();
      const p = all[id];
      if (!p) return send(res, 400, { error: 'bad_part' });
      const rec = await store.getUser(user.id);
      if (p.vip && !((rec && rec.owned) || []).includes(VIP_ID)) return send(res, 403, { error: 'vip_required' });
      const cost = p.price * qty;
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await store.adjustBalance(user.id, -cost);
      const mine = { ...((rec && rec.parts) || {}) };
      mine[id] = (mine[id] || 0) + qty;
      const pr = await recordPurchase(rec, `${id} x${qty}`, cost);
      await store.updateUser(user.id, { parts: mine, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, parts: mine, invoice: pr.invoice });
    }

    if (path === '/api/workshop/repair' && req.method === 'POST') {
      const vehicle = String(body.vehicle || '');
      const rec = await store.getUser(user.id);
      const damaged = { ...((rec && rec.damaged) || {}) };
      const need = damaged[vehicle];
      if (!need || !need.length) return send(res, 200, { ok: true, status: 'ROAD_READY', note: 'no_damage' });
      const mine = { ...((rec && rec.parts) || {}) };
      const missing = need.filter((x) => !(mine[x] > 0));
      const all = await getParts();
      const feeId = vehicle === VIP_ID ? 'vip_servicing' : 'servicing';
      const fee = all[feeId].price;
      // मैकेनिक ख़ुद पुर्ज़े लगाए: quote सिर्फ़ बिल दिखाता है, auto सच में पुर्ज़े जोड़कर कुल रकम काटता है
      if (body.quote === true || body.auto === true) {
        const hasVip = ((rec && rec.owned) || []).includes(VIP_ID);
        const items = []; let total = 0;
        for (const x of need) {
          const pd = all[x]; if (!pd) return send(res, 400, { error: 'bad_part' });
          if (pd.vip && !hasVip) return send(res, 403, { error: 'vip_required' });
          const price = mine[x] > 0 ? 0 : pd.price;
          items.push({ part: x, label: pd.label, price, fromStock: price === 0 }); total += price;
        }
        items.push({ part: feeId, label: all[feeId].label, price: fee }); total += fee;
        if (body.quote === true) return send(res, 200, { ok: true, quote: true, items, total });
        const bal2 = await store.getBalance(user.id);
        if (bal2 === null || bal2 < total) return send(res, 402, { error: 'insufficient', balance: bal2 || 0, price: total });
        const nb2 = await store.adjustBalance(user.id, -total);
        need.forEach((x) => { if (mine[x] > 0) mine[x] -= 1; });
        delete damaged[vehicle];
        const pr2 = await recordPurchase(rec, `auto_repair_${vehicle}`, total);
        await store.updateUser(user.id, { parts: mine, damaged, history: pr2.hist });
        return send(res, 200, { ok: true, status: 'ROAD_READY', balance: nb2, invoice: pr2.invoice, items, total, sounds: ['wrench_turning', 'hammer_strike', 'pneumatic_drill', 'engine_rev_success'] });
      }
      if (missing.length) return send(res, 409, { error: 'parts_missing', missing });
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < fee) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: fee });
      const nb = await store.adjustBalance(user.id, -fee);
      need.forEach((x) => { mine[x] -= 1; });
      delete damaged[vehicle];
      const pr = await recordPurchase(rec, feeId, fee);
      await store.updateUser(user.id, { parts: mine, damaged, history: pr.hist });
      return send(res, 200, { ok: true, status: 'ROAD_READY', balance: nb, invoice: pr.invoice, sounds: ['wrench_turning', 'hammer_strike', 'pneumatic_drill', 'engine_rev_success'] });
    }

    if (path === '/api/me/birthyear' && req.method === 'POST') {
      const year = Math.floor(Number(body.birthYear) || 0);
      const nowY = new Date().getFullYear();
      if (year < 1900 || year > nowY) return send(res, 400, { error: 'bad_birth' });
      const minor = nowY - year < 13;
      const guardian = String(body.guardian || '').trim().slice(0, 40);
      if (minor && guardian.length < 3) return send(res, 400, { error: 'guardian_needed' });
      const rec = await store.getUser(user.id);
      const consent = minor ? ((rec && rec.consent && rec.consent !== 'na') ? rec.consent : 'none') : 'na';
      await store.updateUser(user.id, { birthYear: year, minor, guardian: minor ? guardian : '', consent });
      user.minor = minor; user.consent = consent;
      return send(res, 200, { ok: true, minor, consent });
    }

    if (path === '/api/name/verify' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (rec && rec.nameVerified) return send(res, 409, { error: 'already_verified' });
      const sq = squash(rec.name);
      const other = await store.getVerifiedBySquash(sq);
      if (other && other.id !== user.id) return send(res, 409, { error: 'name_taken' });
      const price = (await getPrices()).name_verify;
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < price) return send(res, 402, { error: 'insufficient', balance: bal || 0, price });
      const nb = await store.adjustBalance(user.id, -price);
      const pr = await recordPurchase(rec, 'name_verify', price);
      await store.updateUser(user.id, { nameVerified: true, nameSquash: sq, history: pr.hist });
      if (rec.email) mailer.nameVerified(rec.email, rec.name, pr.invoice);
      return send(res, 200, { ok: true, balance: nb, invoice: pr.invoice, name: rec.name });
    }

    if (path === '/api/gems/buy' && req.method === 'POST') {
      const packs = Math.max(1, Math.min(10, Math.floor(Number(body.packs) || 1)));
      const cost = (await getPrices()).gem_pack * packs;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await store.adjustBalance(user.id, -cost);
      const gems = ((rec && rec.gems) || 0) + 100 * packs;
      const pr = await recordPurchase(rec, `gems_${100 * packs}`, cost);
      await store.updateUser(user.id, { gems, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, gems, invoice: pr.invoice });
    }

    // ---------- मैच/लॉबी चैट: spam रोक (Golden Pass 10 सेकंड, मुफ़्त 60 सेकंड) और ऑडिट लॉग ----------
    if (path === '/api/chat/send' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (rec && rec.banned) return send(res, 403, { error: 'banned' });
      const room = String(body.room || 'lobby').replace(/[^\w-]/g, '').slice(0, 40) || 'lobby';
      const text = String(body.text || '').replace(/\s+/g, ' ').trim().slice(0, 200);
      if (!text) return send(res, 400, { error: 'empty' });
      const golden = !!(rec && rec.goldenUntil > Date.now());
      const gap = golden ? 10000 : 60000;
      const last = chatLast.get(user.id) || { at: 0, text: '' };
      const wait = last.at + gap - Date.now();
      if (wait > 0) return send(res, 429, { error: 'cooldown', waitMs: wait, golden, gapMs: gap });
      if (last.text === text.toLowerCase() && Date.now() - last.at < 120000) return send(res, 429, { error: 'duplicate' });
      chatLast.set(user.id, { at: Date.now(), text: text.toLowerCase() });
      const msg = { id: ++chatSeq, room, uid: user.id, name: user.name, text, at: Date.now(), golden };
      const arr = chatRooms.get(room) || []; arr.push(msg); if (arr.length > 200) arr.shift(); chatRooms.set(room, arr);
      await store.addChatLog({ room, uid: user.id, name: user.name, text, at: msg.at, golden });
      return send(res, 200, { ok: true, id: msg.id, gapMs: gap, golden });
    }
    if (path === '/api/chat/poll' && req.method === 'GET') {
      const room = String(url.searchParams.get('room') || 'lobby').replace(/[^\w-]/g, '').slice(0, 40) || 'lobby';
      const since = Number(url.searchParams.get('since') || 0);
      const rec = await store.getUser(user.id);
      const golden = !!(rec && rec.goldenUntil > Date.now());
      const last = chatLast.get(user.id) || { at: 0 };
      const gap = golden ? 10000 : 60000;
      return send(res, 200, { messages: (chatRooms.get(room) || []).filter((m) => m.id > since).slice(-50).map((m) => ({ id: m.id, name: m.name, text: m.text, at: m.at, mine: m.uid === user.id })), golden, gapMs: gap, waitMs: Math.max(0, last.at + gap - Date.now()) });
    }
    // सिर्फ़ खाता बनाते समय एक बार: मोटा (लगभग शहर-स्तर) लोकेशन
    if (path === '/api/origin' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (!rec) return send(res, 404, { error: 'no_user' });
      if (rec.origin) return send(res, 409, { error: 'already_logged' });
      const lat = Number(body.lat), lon = Number(body.lon);
      if (!isFinite(lat) || !isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return send(res, 400, { error: 'bad_location' });
      await store.updateUser(user.id, { origin: { lat: Math.round(lat * 10) / 10, lon: Math.round(lon * 10) / 10, at: Date.now() } });
      return send(res, 200, { ok: true });
    }

    if (path === '/api/golden/buy' && req.method === 'POST') {
      const months = Number(body.months) === 5 ? 5 : 1;
      const cost = (await getPrices())[months === 5 ? 'golden_5' : 'golden_1'];
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await store.adjustBalance(user.id, -cost);
      const until = Math.max(Date.now(), (rec && rec.goldenUntil) || 0) + months * 30 * DAY;
      const pr = await recordPurchase(rec, `golden_pass_${months}m`, cost);
      await store.updateUser(user.id, { goldenUntil: until, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, goldenUntil: until, invoice: pr.invoice });
    }

    if (path === '/api/patch/buy' && req.method === 'POST') {
      const qty = Math.max(1, Math.min(5, Math.floor(Number(body.qty) || 1)));
      const cost = (await getPrices()).patch_gems * qty;
      const rec = await store.getUser(user.id);
      if (((rec && rec.gems) || 0) < cost) return send(res, 402, { error: 'need_gems', needGems: cost });
      const pr = await recordPurchase(rec, `accident_patch x${qty}`, cost);
      const patches = ((rec && rec.patches) || 0) + qty;
      await store.updateUser(user.id, { gems: rec.gems - cost, patches, history: pr.hist });
      return send(res, 200, { ok: true, gems: rec.gems - cost, patches, invoice: pr.invoice });
    }

    // पंचर पैच: गेम रुपये से ख़रीदते हैं (40), एक बार इस्तेमाल
    if (path === '/api/puncture/buy' && req.method === 'POST') {
      const qty = Math.max(1, Math.min(5, Math.floor(Number(body.qty) || 1)));
      const cost = (await getPrices()).puncture_patch * qty;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await store.adjustBalance(user.id, -cost);
      const pr = await recordPurchase(rec, `puncture_patch x${qty}`, cost);
      const punctures = ((rec && rec.punctures) || 0) + qty;
      await store.updateUser(user.id, { punctures, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, punctures, invoice: pr.invoice });
    }

    if (path === '/api/pay/setpin' && req.method === 'POST') {
      const pin = String(body.pin || '');
      if (!/^[0-9]{8}$/.test(pin)) return send(res, 400, { error: 'bad_pin_format' });
      const rec = await store.getUser(user.id);
      if (rec.payHash && !auth.verifyPassword(String(body.oldPin || ''), rec.paySalt, rec.payHash)) return send(res, 403, { error: 'bad_pin' });
      let pid = rec.paymentId || '';
      for (let i = 0; i < 80 && !pid; i++) {
        const c = String(1000 + crypto.randomInt(9000));
        if (!(await store.getUserByPaymentId(c))) pid = c;
      }
      if (!pid) return send(res, 503, { error: 'try_again' });
      const pw = auth.hashPassword(pin);
      await store.updateUser(user.id, { paySalt: pw.salt, payHash: pw.hash, paymentId: pid });
      return send(res, 200, { ok: true, paymentId: pid });
    }

    if (path === '/api/pay/send' && req.method === 'POST') {
      if (user.minor) return send(res, 403, { error: 'minor_blocked' });
      const f = payFails.get(user.id);
      if (f && f.until > Date.now()) return send(res, 429, { error: 'locked', retryMs: f.until - Date.now() });
      const toId = String(body.toId || '');
      const amount = Math.floor(Number(body.amount) || 0);
      if (!/^[0-9]{4}$/.test(toId) || amount < 1 || amount > 1000000) return send(res, 400, { error: 'bad_request' });
      const rec = await store.getUser(user.id);
      if (!rec.payHash) return send(res, 403, { error: 'no_pin' });
      if (!auth.verifyPassword(String(body.pin || ''), rec.paySalt, rec.payHash)) {
        const n = ((f && f.n) || 0) + 1;
        payFails.set(user.id, { n: n >= 5 ? 0 : n, until: n >= 5 ? Date.now() + 15 * 60000 : 0 });
        return send(res, 401, { error: 'bad_pin' });
      }
      payFails.delete(user.id);
      const to = await store.getUserByPaymentId(toId);
      if (!to) return send(res, 404, { error: 'no_recipient' });
      if (to.id === user.id) return send(res, 400, { error: 'self' });
      if (to.minor) return send(res, 403, { error: 'recipient_blocked' });
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < amount) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: amount });
      const tax = amount > 100 ? 50 : 0;               // 100 से ऊपर के हर लेन-देन पर 50 Gems कर
      if (tax && ((rec.gems) || 0) < tax) return send(res, 402, { error: 'need_gems', needGems: tax });   // Gems कम हों तो लेन-देन रद्द
      const nb = await store.adjustBalance(user.id, -amount);
      try { await store.adjustBalance(to.id, amount); } catch (e) { await store.adjustBalance(user.id, amount); return send(res, 500, { error: 'failed' }); }
      const now = Date.now();
      await store.updateUser(user.id, { gems: (rec.gems || 0) - tax, history: [...(rec.history || []), { item: `transfer_out:${toId}`, price: amount, tax, at: now }].slice(-100) });
      const toRec = await store.getUser(to.id);
      await store.updateUser(to.id, { history: [...((toRec && toRec.history) || []), { item: 'transfer_in', price: amount, at: now }].slice(-100) });
      await store.pushInbox(to.id, `आपको ${amount} गेम रुपये मिले. भेजने वाले का पेमेंट आईडी: ${rec.paymentId}.`);
      return send(res, 200, { ok: true, balance: nb, taxGems: tax });
    }

    if (path === '/api/spend' && req.method === 'GET') {
      const rec = await store.getUser(user.id);
      const d = new Date(); const start = new Date(d.getFullYear(), d.getMonth(), 1).getTime();
      const items = ((rec && rec.history) || []).filter((h) => h.at >= start);
      return send(res, 200, { monthTotal: items.reduce((s, h) => s + h.price, 0), items: items.slice(-30).reverse() });
    }

    if (path === '/api/consent' && req.method === 'POST') {
      if (!user.minor) return send(res, 200, { ok: true });
      const buf = Buffer.from(String(body.audio || ''), 'base64');
      if (buf.length < 2000 || buf.length > 4 * 1024 * 1024) return send(res, 400, { error: 'bad_audio' });
      const ext = /^[a-z0-9]{2,5}$/i.test(String(body.ext || '')) ? String(body.ext).toLowerCase() : 'm4a';
      const rec0 = await store.getUser(user.id);
      const sent = admin ? await admin.forwardFile(buf, `consent-${user.name}.${ext}`, `अभिभावक की सहमति (ऑडियो)\nखाता: ${user.name}\nअभिभावक: ${(rec0 && rec0.guardian) || ''}\nरोकने के लिए: /suspend ${user.name}`, { inline_keyboard: [[{ text: 'मंज़ूर', callback_data: 'c_ok:' + user.id }, { text: 'नामंज़ूर', callback_data: 'c_no:' + user.id }]] }) : false;
      if (!sent) return send(res, 503, { error: 'admin_unavailable' });
      await store.updateUser(user.id, { consent: 'submitted', consentAt: Date.now() });
      user.consent = 'submitted';
      return send(res, 200, { ok: true });
    }

    if (path === '/api/telegram/link-start' && req.method === 'POST') {
      const alpha = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
      let code = '';
      for (let i = 0; i < 6; i++) code += alpha[crypto.randomInt(alpha.length)];
      ctl.linkCodes.set(code, { id: user.id, exp: Date.now() + 900000 });
      return send(res, 200, { code, bot: ctl.botName || '' });
    }

    if (path === '/api/race/create' && req.method === 'POST') {
      const su = await raceSetup(user.id, body.vehicle);
      if (su.damaged) return send(res, 409, { error: 'vehicle_damaged', parts: su.damaged });
      return reply(race.create(user, { vehicle: su.vehicle, fuel: su.fuel, max: body.max, length: body.length }));
    }
    if (path === '/api/race/lobby') return send(res, 200, { rooms: race.lobby() });
    if (path === '/api/race/start' && req.method === 'POST') return reply(race.start(user.id));
    if (path === '/api/race/join' && req.method === 'POST') {
      const su = await raceSetup(user.id, body.vehicle);
      if (su.damaged) return send(res, 409, { error: 'vehicle_damaged', parts: su.damaged });
      return reply(race.join(user, body.code, su.vehicle, su.fuel));
    }
    if (path === '/api/race/state') { const st = race.state(user.id); if (!st.error) await raceAfter(user.id); return reply(st); }
    if (path === '/api/race/slap' && req.method === 'POST') return reply(race.slap(user.id, body.target));
    if (path === '/api/race/patch' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (!rec || !(rec.patches > 0)) return send(res, 403, { error: 'no_patch' });
      const tid = race.targetId(user.id, body.target);
      if (!tid) return send(res, 404, { error: 'no_target' });
      const t = await store.getUser(tid);
      if (t && t.goldenUntil > Date.now()) return send(res, 403, { error: 'immune' });   // Golden Pass वाले सुरक्षित
      const r = race.accident(user.id, body.target);
      if (r.error) return reply(r);
      await store.updateUser(user.id, { patches: rec.patches - 1 });
      return send(res, 200, { ok: true, afterMs: r.afterMs });
    }
    if (path === '/api/race/puncture' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (!rec || !(rec.punctures > 0)) return send(res, 403, { error: 'no_puncture' });
      const r = race.puncture(user.id, body.target);   // Golden Pass वाले भी सुरक्षित नहीं
      if (r.error) return send(res, r.error === 'no_target' ? 404 : 409, { error: r.error });
      const left = rec.punctures - 1;
      await store.updateUser(user.id, { punctures: left });
      return send(res, 200, { ok: true, forMs: r.forMs, left });
    }
    if (path === '/api/race/input' && req.method === 'POST') return reply(race.input(user.id, body));
    if (path === '/api/race/leave' && req.method === 'POST') { race.leave(user.id); return send(res, 200, { ok: true }); }

    if (path === '/api/shop/buy' && req.method === 'POST') {
      if ((await store.getSetting('shopOpen')) !== '1') return send(res, 403, { error: 'shop_closed' });
      const item = String(body.item || '');
      let price = (await getPrices())[item];
      if (!price && item.startsWith('route_')) { const rr = (await getRoutes())[item]; if (rr && rr.active) price = rr.price; }
      if (!price) return send(res, 400, { error: 'bad_item' });
      const rec = await store.getUser(user.id);
      const owned = (rec && rec.owned) || [];
      if (owned.includes(item)) return send(res, 409, { error: 'already_owned' });
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < price) return send(res, 402, { error: 'insufficient', balance: bal || 0, price });
      const nb = await store.adjustBalance(user.id, -price);
      const pr = await recordPurchase(rec, item, price);
      await store.updateUser(user.id, { owned: [...owned, item], history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, item, invoice: pr.invoice });
    }

    if (path.startsWith('/api/route/') && req.method === 'GET') {
      const id = path.slice('/api/route/'.length);
      const rec = await store.getUser(user.id);
      if (!((rec && rec.owned) || []).includes(id)) return send(res, 403, { error: 'not_owned' });
      const rr = (await getRoutes())[id];
      if (!rr) return send(res, 404, { error: 'not_found' });
      return send(res, 200, { id, name: rr.name, from: rr.from, to: rr.to, trains: rr.trains, stations: rr.stations });
    }

    if (path === '/api/promo/redeem' && req.method === 'POST') {
      const code = String(body.code || '').trim().toUpperCase();
      const amount = JSON.parse((await store.getSetting('promos')) || '{}')[code];
      if (!amount) return send(res, 400, { error: 'bad_code' });
      const rec = await store.getUser(user.id);
      const used = (rec && rec.promosUsed) || [];
      if (used.includes(code)) return send(res, 409, { error: 'already_used' });
      const nb = await store.adjustBalance(user.id, amount);
      await store.updateUser(user.id, { promosUsed: [...used, code] });
      return send(res, 200, { ok: true, added: amount, balance: nb });
    }

    if (path === '/api/coins/convert' && req.method === 'POST') {
      if ((await store.getSetting('convertOn')) !== '1') return send(res, 403, { error: 'convert_off' });
      const coins = Math.floor(Number(body.coins) || 0);
      if (coins < 1 || coins > 1000) return send(res, 400, { error: 'bad_coins' });
      if (limited(user.id + ':conv', 3, 600000)) return send(res, 429, { error: 'too_many' });
      const rate = Number(await store.getSetting('coinRate')) || 5;
      const nb = await store.adjustBalance(user.id, coins * rate);
      return send(res, 200, { ok: true, added: coins * rate, balance: nb, rate });
    }

    if (path === '/api/me') {
      const rec = await store.getUser(user.id);
      return send(res, 200, { gems: (rec && rec.gems) || 0, patches: (rec && rec.patches) || 0, punctures: (rec && rec.punctures) || 0, golden: !!(rec && rec.goldenUntil > Date.now()), goldenUntil: (rec && rec.goldenUntil) || 0, nameVerified: !!(rec && rec.nameVerified), paymentId: (rec && rec.paymentId) || '', hasPin: !!(rec && rec.payHash), verified: !!(rec && rec.official), googleLinked: !!(rec && rec.googleKey), nameChangeInDays: Math.max(0, Math.ceil((((rec && rec.nameChangedAt) || 0) + 864000000 - Date.now()) / 86400000)), owned: (rec && rec.owned) || [], minor: !!(rec && rec.minor), consent: (rec && rec.consent) || 'na', telegram: !!(rec && rec.tgChat), inbox: (rec && rec.inbox) || [], id: user.id, name: user.name, balance: (rec && typeof rec.balance === 'number') ? rec.balance : START_BALANCE, wins: (rec && rec.wins) || 0, losses: (rec && rec.losses) || 0, level: levelOf(rec && rec.wins) });
    }
    if (path === '/api/balance' && req.method === 'GET') return send(res, 200, { balance: await store.getBalance(user.id) });
    // खेल का जुर्माना/इनाम. सीमाएँ: जुर्माना <= 20000, इनाम <= 1000 और इनाम की गति 20 सेकंड में एक.
    if (path === '/api/balance/apply' && req.method === 'POST') {
      const amt = Number(body.amount);
      if (!Number.isInteger(amt) || amt <= 0 || (body.kind !== 'fine' && body.kind !== 'reward')) return send(res, 400, { error: 'bad_amount' });
      if (body.kind === 'fine' && amt > 20000) return send(res, 400, { error: 'bad_amount' });
      if (body.kind === 'reward') {
        if (amt > 1000) return send(res, 400, { error: 'bad_amount' });
        if (limited(user.id + ':reward', 1, 20000)) return send(res, 429, { error: 'too_many' });
      }
      return send(res, 200, { balance: await store.adjustBalance(user.id, body.kind === 'fine' ? -amt : amt) });
    }
    if (path === '/api/logout' && req.method === 'POST') {
      sessions.delete(a.key); await store.deleteSession(a.key);
      return send(res, 200, { ok: true });
    }
    if (path === '/api/rooms' && req.method === 'GET') return send(res, 200, { rooms: hub.listPublic(), online: hub.onlineCount() });
    if (path === '/api/rooms' && req.method === 'POST') return reply(hub.createRoom(user, body));
    if (path === '/api/rooms/join' && req.method === 'POST') return reply(hub.join(user, body));
    if (path === '/api/rooms/accept' && req.method === 'POST') return reply(hub.accept(user, String(body.userId || '')));
    if (path === '/api/rooms/leave' && req.method === 'POST') return reply(hub.leave(user));
    if (path === '/api/state' && req.method === 'GET') return send(res, 200, hub.stateFor(user, Number(url.searchParams.get('seq') || 0)));
    if (path === '/api/shoot' && req.method === 'POST') return reply(hub.shoot(user, body));
    if (path === '/api/resign' && req.method === 'POST') return reply(hub.resign(user));

    return send(res, 404, { error: 'not_found' });
  }

  return http.createServer((req, res) => {
    handle(req, res).catch((e) => {
      console.error('त्रुटि:', e && e.message);
      try { send(res, 500, { error: 'server_error' }); } catch (x) { /* जवाब पहले ही जा चुका */ }
    });
  });
}

function start() {
  const store = createStore();
  const banned = new Set();
  const hub = new Hub(Date.now, (match, winner) => {
    // जीत-हार के आँकड़े
    match.players.forEach((p, i) => {
      store.getUser(p.id).then((u) => {
        if (!u) return;
        const patch = i === winner ? { wins: (u.wins || 0) + 1 } : { losses: (u.losses || 0) + 1 };
        return store.updateUser(p.id, patch);
      }).catch(() => {});
    });
  });
  const ctl = makeCtl(store, banned, hub);
  const race = new Race();
  setInterval(() => race.cleanup(), 60000).unref();
  const token = process.env.TELEGRAM_BOT_TOKEN;
  const admin = token ? createAdmin({ store, hub, token, ctl, passHash: process.env.ADMIN_PASS_HASH }) : null;
  setInterval(() => hub.tick(), 5000).unref();
  const server = createApp(store, hub, { admin, banned, ctl, race });
  const port = Number(process.env.PORT) || 10000;
  server.listen(port, '0.0.0.0', () => {
    console.log(`Blind Carrom server चालू, पोर्ट ${port}, डेटाबेस: ${store.kind}, टेलीग्राम बॉट: ${admin ? 'चालू' : 'बंद'}`);
    if (admin) {
      botUsername(token).then(async (u) => {
        ctl.botName = u || '';
        const claimed = await store.getSetting('adminChatId').catch(() => null);
        if (claimed) console.log('टेलीग्राम एडमिन पहले से तय है.');
        else if (u) console.log(`एडमिन बनने का लिंक (इसे अपने फ़ोन पर खोलिए, फिर Start दबाइए): https://t.me/${u}?start=${admin.claimCode}`);
        else console.log('बॉट का यूज़रनेम नहीं मिला. टोकन जाँचिए.');
      }).catch(() => {});
    }
    const publicUrl = process.env.RENDER_EXTERNAL_URL || process.env.PUBLIC_URL;
    if (admin && publicUrl) {
      setupWebhook(token, publicUrl)
        .then((ok) => console.log('टेलीग्राम webhook:', ok ? 'लग गया' : 'नहीं लगा'))
        .catch((e) => console.error('webhook त्रुटि:', e && e.message));
    }
  });
  return server;
}

if (require.main === module) start();
module.exports = { createApp, makeCtl };
