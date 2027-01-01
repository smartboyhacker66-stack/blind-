'use strict';
const crypto = require('crypto');
const http = require('http');
const auth = require('./auth.js');
const { createStore, START_BALANCE } = require('./store.js');
const { Hub } = require('./hub.js');
const { createAdmin, setupWebhook, botUsername } = require('./admin.js');
const { Race, VEHICLES } = require('./race.js');
const { WorldHub, validateTaker, takerPrice } = require('./world.js');
const { VoiceHub } = require('./voice.js');
const mailer = require('./mailer.js');

const levelOf = (wins) => Math.floor((wins || 0) / 9) + 1;

function makeCtl(store, banned = new Set(), hub = null) {
  const linkCodes = new Map();
  return {
    linkCodes,
    resetApproved: new Map(),
    botName: '',
    async linkTelegram(code, chatId, username) {
      const key = String(code).toUpperCase();
      let c = linkCodes.get(key);
      if (!c) { try { const raw = await store.getSetting('lk_' + key); if (raw) c = JSON.parse(raw); } catch (e) { c = null; } }
      if (!c || c.exp < Date.now()) return null;
      linkCodes.delete(key);
      await store.setSetting('lk_' + key, '').catch(() => {});
      const patch = { tgChat: String(chatId) };
      const tg = String(username || '').replace(/^@/, '');
      if (/^[A-Za-z][A-Za-z0-9_]{4,31}$/.test(tg)) patch.tgUsername = tg;
      await store.updateUser(c.id, patch);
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
  const worldHub = opts.worldHub || new WorldHub(Date.now);
  const voiceHub = opts.voiceHub || new VoiceHub(Date.now);
  // Room invite: only sent while the app is open (the app polls every few seconds)
  const worldInvites = new Map();
  const appPresence = new Map();   // userId -> time of last poll
  const INVITE_MS = 60 * 1000, PRESENT_MS = 15 * 1000;
  const resetCodes = new Map();
  const linkCodes = new Map();   // code to link an email (for accounts)
  const linkProofs = new Map();  // email code was correct, connect still pending
  const adminPanelToken = opts.adminToken !== undefined ? opts.adminToken : (process.env.ADMIN_PANEL_TOKEN || '');
  const makeInvoice = () => 'BITS-INV-' + Date.now() + '-' + crypto.randomBytes(3).toString('hex').toUpperCase();
  const FREE_VEHICLES = ['bike_nimble'];
  const DEFAULT_PRICES = { engine_fast: 3000, engine_heavy: 3000, engine_super: 5000, veh_bike_sprint: 1000, veh_bike_cruiser: 1000, veh_car_sedan: 1000, veh_car_heavy: 1000, veh_car_sport: 1000, name_verify: 300, gem_pack: 500, golden_1: 30, golden_5: 150, patch_gems: 20, puncture_patch: 40, power_patch: 1000, location_patch: 58 };
  // Telegram username: 5-32 characters, letters, digits or _, with or without @
  const normTg = (v) => { const t = String(v || '').trim().replace(/^@/, ''); return /^[A-Za-z][A-Za-z0-9_]{4,31}$/.test(t) ? t : ''; };
  const squash = (n) => String(n || '').normalize('NFC').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
  // Names like "Blind Indian Tech Support" or BITS are only for the official account
  const reservedName = (n) => { const q = squash(n); return q.includes('blindindiantechsupport') || q === 'bits' || q.startsWith('bitsofficial') || q.includes('bitsadmin'); };
  async function uniqueName(base) {
    let name = (base || 'Player').slice(0, 16).trim() || 'Player';
    if (reservedName(name)) name = 'Player';
    if (await store.getVerifiedBySquash(squash(name))) name = 'Anonymous';   // if someone has a verified name, a new player becomes Anonymous
    let n = 1, cand = name;
    while (await store.getUserByName(auth.nameKey(cand))) { n += 1; cand = name.slice(0, 16 - String(n).length) + n; }
    return cand;
  }
  // Vehicle prices and traits: change them from the admin bot (/vehicle), no build needed
  const RESERVED_NAME_KEYS = ['demon verified'];
const VIP_ID = 'vip_super_bike';
  const FUEL = { standard: 50, heavy: 900 };
  const VIP_PRICE_DEFAULT = 50000;
  async function vipPrice() { return Number((JSON.parse((await store.getSetting('vehicleConfig')) || '{}')[VIP_ID] || {}).price) || VIP_PRICE_DEFAULT; }
  const VEHICLE_DEFAULTS = { veh_car_petrol: { price: 100000, label: 'VIP car, 400 km/h' }, bike_nimble: { price: 0, label: 'Nimble bike', free: true }, veh_bike_sprint: { price: 1000, label: 'Sprint bike' }, veh_bike_cruiser: { price: 1000, label: 'Cruiser bike' }, veh_car_sedan: { price: 1000, label: 'Sedan car' }, veh_car_sport: { price: 1000, label: 'Sport car' }, veh_car_heavy: { price: 1000, label: 'Heavy car' } };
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
    const bonus = race.takeBonus(uid);
  if (bonus) await store.adjustBalance(uid, bonus);
  const bill = race.bill(uid);
    if (bill) {
      const rec = await store.getUser(uid); const f = { ...((rec && rec.fuel) || {}) };
      const kind = bill.vehicle === VIP_ID ? 'heavy' : 'standard';
      const charge = Math.max(0, bill.used - (kind === 'standard' ? 6 : 0));
      f[kind] = Math.max(0, Math.round(((f[kind] || 0) - charge) * 10) / 10);
      await store.updateUser(uid, { fuel: f });
    }
    const dmg = race.damage(uid);
    if (dmg) { const rec = await store.getUser(uid); const d = { ...((rec && rec.damaged) || {}) }; d[dmg.vehicle] = dmg.parts; const upd = { damaged: d }; if (dmg.blast) upd.engineBlasted = { ...((rec && rec.engineBlasted) || {}), [dmg.vehicle]: true }; await store.updateUser(uid, upd); }
  }
  async function recordPurchase(rec, item, price) {
    const invoice = makeInvoice();
    const prev = (rec && rec.history) || [];
    const hist = [...prev, { item, price, at: Date.now(), invoice }].slice(-100);
    return { invoice, hist };
  }
  const PART_DEFAULTS = { tire_set: { price: 100, label: 'Tire Set' }, brake_pads: { price: 150, label: 'Brake Pads' }, standard_suspension: { price: 250, label: 'Standard Suspension' }, servicing: { price: 150, label: 'Servicing' }, hp_suspension: { price: 5000, label: 'High-Performance Suspension', vip: true }, titanium_exhaust: { price: 4000, label: 'Titanium Exhaust', vip: true }, alloy_wheel: { price: 3500, label: 'Super Alloy Wheel', vip: true }, nitro_head: { price: 8000, label: 'Turbo Nitro Engine Head', vip: true }, vip_servicing: { price: 2500, label: 'VIP Servicing', vip: true }, petrol_servicing: { price: 10000, label: 'VIP Car Servicing (4x VIP bike)', vip: true } };
  async function getParts() {
    const cfg = JSON.parse((await store.getSetting('partsConfig')) || '{}'); const out = {};
    for (const [k, v] of Object.entries(PART_DEFAULTS)) out[k] = { ...v, ...(cfg[k] || {}) };
    return out;
  }
  async function getRoutes() { return JSON.parse((await store.getSetting('routes')) || '{}'); }
  async function saveRoutes(r) { await store.setSetting('routes', JSON.stringify(r)); }
  const banned = opts.banned || new Set();
  (async () => {
    try {
      if ((await store.getSetting('unban_v1')) === '1') return;
      const all = await store.listUsers(100000);
      for (const u of all) {
        if (u.banned || u.permaBanned || (u.suspendedUntil || 0) > 0) {
          await store.updateUser(u.id, { banned: false, permaBanned: false, suspendedUntil: 0, suspendedAt: 0, suspendReason: '' });
        }
        banned.delete(u.id);
      }
      await store.setSetting('unban_v1', '1');
    } catch (e) { /* next start will retry */ }
  })();
  const admin = opts.admin || null;
  let notifCache = { at: 0, list: [] };
  const sessions = new Map();           // tokenKey -> {id}
  const users = new Map();
  const chatLast = new Map();
  const chatRooms = new Map();
  let chatSeq = 0;
  ctl.onConsent = (id, status) => { const u = users.get(id); if (u) u.consent = status; };
  ctl.onApproval = (id) => { const u = users.get(id); if (u) u.pending = false; };
  const DAY = 86400000;
  const pinResetCodes = new Map();
  const payFails = new Map();
  async function reactivate(id, why) {
    const rec = await store.getUser(id);
    if (!rec || rec.permaBanned) return rec && rec.permaBanned ? 'permanent' : null;
    await store.updateUser(id, { banned: false, suspendedAt: 0, suspendedUntil: 0, suspendReason: '' });
    notifyMail(rec, 'suspensionLifted', {});
    banned.delete(id); const u = users.get(id); if (u) users.delete(id);
    return 'ok';
  }
  // Automatically remove suspensions whose time is over (at login, in session checks, and in the every-minute cleanup)
  async function refreshSuspension(rec) {
    if (rec && rec.banned && !rec.permaBanned && rec.suspendedUntil && rec.suspendedUntil <= Date.now()) { await reactivate(rec.id); return { ...rec, banned: false, suspendedUntil: 0 }; }
    return rec;
  }
  const suspended = new Map();
  const fmtDate = (ms) => new Date(ms).toLocaleDateString('en-IN', { timeZone: 'Asia/Kolkata', day: 'numeric', month: 'long', year: 'numeric' });
  // Sends an email if the account has an email saved. If sending fails, the game does not stop.
  function notifyMail(rec, template, data) {
    const addr = rec && mailer.decryptEmail(rec.emailEnc);
    if (!addr) return;
    mailer.send(addr, template, Object.assign({ name: rec.name, username: rec.name }, data))
      .then((r) => { if (!r.ok) console.error('[mail] skipped', template, r.error || r.status); })
      .catch(() => {});
  }  ctl.suspend = async (id, days, reason) => {
    const rec = await store.getUser(id);
    if (rec && auth.nameKey(rec.name) === 'demon verified') return null; // owner account is protected
    if (!rec || rec.permaBanned) return null;
    const at = Date.now(); const until = at + days * DAY;
    await store.updateUser(id, { banned: true, suspendedAt: at, suspendedUntil: until, suspendReason: reason || '' });
    notifyMail(rec, 'suspensionTemp', { reason: reason || 'Not specified', startDate: fmtDate(at), endDate: fmtDate(until) });
    banned.add(id); if (hub) hub.leave({ id }); suspended.set(id, until);
    return { at, until };
  };
  ctl.reactivate = reactivate;
  ctl.permaBan = async (id, reason) => {
    const rec = await store.getUser(id);
    if (rec && auth.nameKey(rec.name) === 'demon verified') return null; // owner account is protected
    if (!rec) return null;
    await store.updateUser(id, { banned: true, permaBanned: true, banReason: reason || '' });
    notifyMail(rec, 'suspensionPerm', { reason: reason || 'Not specified', startDate: fmtDate(Date.now()) });
    banned.add(id); if (hub) hub.leave({ id }); suspended.delete(id);
    return true;
  };
  setInterval(async () => { for (const [id, until] of Array.from(suspended.entries())) { if (until <= Date.now()) { try { await reactivate(id); suspended.delete(id); } catch (e) { console.error('reactivate:', e && e.message); } } } }, 60000).unref();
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
      if (rec.banned && !rec.permaBanned && rec.suspendedUntil && rec.suspendedUntil <= Date.now()) { rec.banned = false; store.updateUser(rec.id, { banned: false, suspendedAt: 0, suspendedUntil: 0, suspendReason: '' }); }
      if (rec.banned) banned.add(rec.id);
      u = { id: rec.id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na', pending: !!rec.approvalPending };
      users.set(u.id, u);
    }
    if (banned.has(u.id)) return { banned: true, id: u.id };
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
  const BAN_BODY = { error: 'banned', message: 'You have been banned from Blind Hub. To get unblocked, send an appeal email to Bits.headquarter505@gmail.com.' };
  async function banBody(id) {
    const rec = await store.getUser(id);
    if (rec && !rec.permaBanned && rec.suspendedUntil && rec.suspendedUntil > Date.now()) {
      return { error: 'suspended', until: rec.suspendedUntil, reason: rec.suspendReason || '', message: 'Your account is suspended for a while. Email Bits.headquarter505@gmail.com to appeal.' };
    }
    return BAN_BODY;
  }

  // ---- Weekly Telegram report (IST) ----
  const IST_OFFSET = 330 * 60000;
  const STATS_KEY = 'stats_v1';
  let stats = null;
  async function loadStats() {
    if (stats) return stats;
    try { stats = JSON.parse((await store.getSetting(STATS_KEY)) || 'null'); } catch (e) { stats = null; }
    if (!stats) stats = { since: Date.now(), signups: {}, devices: {}, androids: {} };
    return stats;
  }
  async function saveStats() { if (stats) { try { await store.setSetting(STATS_KEY, JSON.stringify(stats)); } catch (e) { /* ignore */ } } }
  function bump(map, key) { map[key] = (map[key] || 0) + 1; }
  function recordSignup(kind, minor) {
    if (!stats) return;
    bump(stats.signups, kind + (minor ? '_13_to_17' : '_18_plus'));
  }
  function recordDevice(raw) {
    if (!stats) return;
    const parts = String(raw).split('|');
    const model = (parts[0] || 'unknown').replace(/[^\x20-\x7E]/g, '').slice(0, 40) || 'unknown';
    const android = (parts[1] || '?').replace(/[^0-9.]/g, '').slice(0, 10) || '?';
    bump(stats.devices, model);
    bump(stats.androids, 'Android ' + android);
  }
  function istText(ms) { return new Date(ms + IST_OFFSET).toISOString().slice(0, 16).replace('T', ' '); }
  async function sendReport(label) {
    if (!admin) return;
    await loadStats();
    let hist = null;
    try {
      const all = await store.listUsers(100000);
      const now = Date.now();
      hist = { total: all.length, minors: 0, telegram: 0, google: 0, pending: 0, banned: 0, suspended: 0, verified: 0 };
      for (const u of all) {
        if (u.minor) hist.minors++;
        if (u.tgChat) hist.telegram++;
        if (u.googleSub) hist.google++;
        if (u.approvalPending) hist.pending++;
        if (u.banned) hist.banned++;
        if (u.suspendedUntil && u.suspendedUntil > now) hist.suspended++;
        if (u.official) hist.verified++;
      }
    } catch (e) { hist = null; }
    const sum = (o) => Object.values(o).reduce((a, b) => a + b, 0);
    const top = (o, n) => Object.entries(o).sort((a, b) => b[1] - a[1]).slice(0, n).map(([k, v]) => k + ': ' + v).join(', ') || 'none';
    const lines = [
      'Blind Hub ' + label + ' report (IST ' + istText(Date.now()) + ')',
      'Counting since: ' + istText(stats.since) + ' IST',
      ...(hist ? ['Whole database, all accounts from the start: total ' + hist.total + ', minors ' + hist.minors + ', Telegram linked ' + hist.telegram + ', Google linked ' + hist.google + ', pending approval ' + hist.pending + ', banned ' + hist.banned + ', suspended now ' + hist.suspended + ', verified ' + hist.verified] : ['Whole database history: could not be read right now.']),
      'Device and Android stats are counted from the time they were first recorded (not for old accounts).',
      'Accounts created: ' + sum(stats.signups),
      ...Object.entries(stats.signups).map(([k, v]) => '  ' + k + ': ' + v),
      'Top devices: ' + top(stats.devices, 5),
      'Android versions: ' + top(stats.androids, 5),
      'No user names, IDs or locations are included.'
    ];
    await admin.notifyAdmin(lines.join('\n'));
    await saveStats();
  }
  loadStats().then(async () => {
    const rev = process.env.RENDER_GIT_COMMIT || process.env.LATEST_CODE || 'dev';
    const last = await store.getSetting('deployed_rev').catch(() => null);
    if (last !== rev) {
      await store.setSetting('deployed_rev', rev).catch(() => {});
      setTimeout(() => { sendReport('after update').catch(() => {}); }, 30000);
    }
  }).catch(() => {});
  let lastWeeklyDay = '';
  setInterval(() => {
    const d = new Date(Date.now() + IST_OFFSET);
    const day = d.toISOString().slice(0, 10);
    if (d.getUTCDay() === 1 && d.getUTCHours() === 9 && lastWeeklyDay !== day) {
      lastWeeklyDay = day;
      sendReport('weekly').catch(() => {});
    }
  }, 60000);
  setInterval(() => { saveStats().catch(() => {}); }, 5 * 60000);
  async function handle(req, res) {
    const url = new URL(req.url, 'http://x');
    const path = url.pathname;
    const ip = (req.headers['x-forwarded-for'] || req.socket.remoteAddress || '').toString().split(',')[0].trim();
    if (req.headers['x-device']) recordDevice(req.headers['x-device']);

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

    if (path === '/api/admin/newyear-gift' && req.method === 'POST') {
      const tok = String(req.headers['x-admin-token'] || '');
      const okTok = adminPanelToken && tok.length === adminPanelToken.length && crypto.timingSafeEqual(Buffer.from(tok), Buffer.from(adminPanelToken));
      if (!okTok) return send(res, 403, { error: 'forbidden' });
      const AMT = Math.max(1, Math.floor(Number(body.amount) || 100000));
      const all = await store.listUsers(100000);
      const plan = all.map((u) => {
        const dev = false;
        const amt = AMT;
        return { id: u.id, amt, name: u.name || '' };
      });
      const summary = {
        total: plan.length,
        amount: AMT,
        totalAmount: plan.reduce((s, p) => s + p.amt, 0),
      };
      const already = !!(await store.getSetting('newYearGift2027'));
      if (body.dry !== false || already) return send(res, 200, { dryRun: true, alreadyRun: already, ...summary });
      await store.setSetting('newYearGift2027', '1');
      const text = 'New Year gift from Blind Indian Tech Support and Blind Hub. Game rupees have been added to your account. Join us on WhatsApp: https://chat.whatsapp.com/DrTsFOlnM5HCIznCQAthdD?s=cl&p=a&iam=2 | Telegram: https://t.me/blindhub_audio_trainsim';
      let done = 0;
      for (const p of plan) {
        try {
          await store.adjustBalance(p.id, p.amt);
          await store.pushInbox(p.id, 'New Year gift: ' + p.amt + ' game rupees added. ' + text);
          done++;
        } catch (e) { console.error('gift fail', p.id, e && e.message); }
      }
      await store.addNotification(text);
      return send(res, 200, { dryRun: false, ran: true, credited: done, ...summary });
    }
    if (path === '/admin' && req.method === 'GET') {
      const esc = (x) => String(x == null ? '' : x).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
      const tok = url.searchParams.get('token') || '';
      const okTok = adminPanelToken && tok.length === adminPanelToken.length && crypto.timingSafeEqual(Buffer.from(tok), Buffer.from(adminPanelToken));
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      res.setHeader('Cache-Control', 'no-store');
      if (!okTok) { res.statusCode = 403; return res.end('<!doctype html><html lang="en"><meta charset="utf-8"><title>Admin panel</title><body><main><h1>Admin panel</h1><p>A valid token is needed. Add ?token=YOUR_TOKEN to the end of the address.</p></main></body></html>'); }
      const vc = await getVehicleConfig(); const fuelP = FUEL; const pc = await getParts();
      const users = await store.listUsers(200);
      const rows = (o, fmt) => Object.entries(o).map(([k, v]) => `<tr><th scope="row">${esc(k)}</th><td>${esc(fmt(v))}</td></tr>`).join('');
      const html = `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Admin panel - Blind Hub</title><style>body{font-family:sans-serif;font-size:1.1rem;line-height:1.6;max-width:60rem;margin:auto;padding:1rem}table{border-collapse:collapse;width:100%;margin-bottom:2rem}th,td{border:1px solid #666;padding:.5rem;text-align:left}a:focus,button:focus{outline:3px solid #06c}</style></head><body><main><h1>Blind Hub Admin Panel</h1><p>To make changes, use the Telegram bot commands: /vehicle, /price, /shop, /promo.</p>
<h2>Vehicle prices (game rupees)</h2><table><tbody>${rows(vc, (v) => (v.free ? 'Free' : v.price))}</tbody></table>
<h2>Fuel prices (per litre)</h2><table><tbody>${rows(fuelP, (v) => v)}</tbody></table>
<h2>Part prices</h2><table><tbody>${rows(pc, (v) => v.label + ': ' + v.price + (v.vip ? ' (VIP)' : ''))}</tbody></table>
<h2>Players (${users.length})</h2><table><thead><tr><th scope="col">Name</th><th scope="col">Game rupees</th><th scope="col">Items owned</th><th scope="col">Verified</th></tr></thead><tbody>${users.map((u) => `<tr><td>${esc(u.name)}</td><td>${esc(u.balance)}</td><td>${esc(((u.owned) || []).length)}</td><td>${u.official ? 'Yes' : 'No'}</td></tr>`).join('')}</tbody></table></main></body></html>`;
      return res.end(html);
    }

    if (path === '/api/ping') return send(res, 200, { ok: true, t: Date.now(), store: store.kind, version: '5.1.0', latestCode: Number(process.env.LATEST_CODE) || 301, minOnlineCode: Number(process.env.MIN_ONLINE_CODE) || 240, apkUrl: process.env.APK_URL || 'https://github.com/smartboyhacker66-stack/blind-/releases/latest', updateVersion: process.env.UPDATE_VERSION || '', updateReadyAt: process.env.UPDATE_READY_AT || '' });

    if (admin && req.method === 'POST' && path === `/tg/${admin.secret}`) {
      if (req.headers['x-telegram-bot-api-secret-token'] !== admin.secret) return send(res, 403, { error: 'forbidden' });
      let upd = {};
      try { upd = await readBody(req); } catch (e) { return send(res, 400, { error: 'bad_request' }); }
      send(res, 200, { ok: true });
      admin.handleUpdate(upd).catch((e) => console.error('Bot error:', e && e.message));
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

    if (path === '/api/register' && req.method === 'POST') {
      if (body.acceptedPolicy !== true) return send(res, 400, { error: 'policy_not_accepted' });
      if (limited(ip + ':reg', 20, 3600000)) return send(res, 429, { error: 'too_many' });
      const name = auth.validateName(body.name);
      if (!name) return send(res, 400, { error: 'bad_name' });
      if (!auth.validatePassword(body.password)) return send(res, 400, { error: 'bad_password' });
      const tgUsername = normTg(body.telegramUsername);
      const needApproval = false; // admin approval removed
      const birthYear = Number(body.birthYear) || 0;
      const guardian = String(body.guardian || '').trim().slice(0, 40);
      const nowYear = new Date().getFullYear();
      if (!birthYear || birthYear < nowYear - 120 || birthYear > nowYear) return send(res, 400, { error: 'bad_birth' });
      if (nowYear - birthYear < 13) return send(res, 403, { error: 'too_young' });
      const minor = birthYear > 0 && (nowYear - birthYear) < 18;
      if (minor && guardian.length < 3) return send(res, 400, { error: 'guardian_needed' });
      if (reservedName(name)) return send(res, 403, { error: 'reserved_name' });
      const nameLower = auth.nameKey(name);
      if (RESERVED_NAME_KEYS.includes(nameLower) || await store.getUserByName(nameLower)) return send(res, 409, { error: 'name_taken' });
      let id;
      for (let i = 0; i < 5; i++) {
        const cand = auth.genId();
        if (!(await store.getUser(cand))) { id = cand; break; }
      }
      if (!id) return send(res, 500, { error: 'try_again' });
      const { salt, hash } = auth.hashPassword(body.password);
      await store.putUser({ id, name, salt, hash, createdAt: Date.now(), wins: 0, losses: 0, balance: START_BALANCE,
        birthYear, minor, guardian: minor ? guardian : '', nameLower, consent: minor ? 'none' : 'na', tgUsername, approvalPending: needApproval });
      const token = await newSession(id);
      users.set(id, { id, name, minor, consent: minor ? 'none' : 'na', pending: needApproval });
      if (admin) admin.notifyAdmin('New account: ' + name, needApproval ? [[{ text: 'Approve', callback_data: 'ap_ok:' + id }, { text: 'Reject', callback_data: 'ap_no:' + id }]] : null);
      recordSignup(needApproval ? 'approval' : 'telegram', minor);
      return send(res, 200, { id, name, token, wins: 0, losses: 0, level: 1, minor, consent: minor ? 'none' : 'na' });
    }

    if (path === '/api/login' && req.method === 'POST') {
      if (limited(ip + ':login', 30, 600000)) return send(res, 429, { error: 'too_many' });
      let id = auth.normaliseId(body.id);
      if (!auth.isOurId(id) && body.username) {
        const byName = await store.getUserByName(auth.nameKey(body.username));
        if (byName) id = byName.id;
      }
      if (!auth.isOurId(id) || !auth.validatePassword(body.password)) return send(res, 401, { error: 'bad_login' });
      const f = failures.get(id);
      if (f && f.until > Date.now()) return send(res, 429, { error: 'locked', retryMs: f.until - Date.now() });
      const rec = await store.getUser(id);
      if (!rec || !rec.hash || !auth.verifyPassword(body.password, rec.salt, rec.hash)) {
        const n = ((f && f.n) || 0) + 1;
        failures.set(id, { n, until: n >= 5 ? Date.now() + 5 * 60000 : 0 });
        if (n >= 5) failures.set(id, { n: 0, until: Date.now() + 5 * 60000 });
        return send(res, 401, { error: 'bad_login' });
      }
      if (rec.banned) return send(res, 403, await banBody(rec.id));
      failures.delete(id);
      const token = await newSession(id);
      users.set(id, { id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na', pending: !!rec.approvalPending });
      return send(res, 200, { id, name: rec.name, token, wins: rec.wins || 0, losses: rec.losses || 0, level: levelOf(rec.wins), minor: !!rec.minor, consent: rec.consent || 'na', needTelegram: !rec.tgUsername });
    }

    const verifyGoogleToken = async (idToken) => {
      const clientId = process.env.GOOGLE_CLIENT_ID || process.env.GOOGLE_WEB_CLIENT_ID || '';
      if (!clientId || !idToken || idToken.length > 4096) return null;
      try {
        const g = await fetch('https://oauth2.googleapis.com/tokeninfo?id_token=' + encodeURIComponent(idToken));
        if (!g.ok) return null;
        const info = await g.json();
        const issOk = info.iss === 'accounts.google.com' || info.iss === 'https://accounts.google.com';
        if (info.aud !== clientId || !issOk || String(info.email_verified) !== 'true' || !info.sub) return null;
        return info;
      } catch (e) { return null; }
    };

    if (path === '/api/google/register' && req.method === 'POST') {
      if (body.acceptedPolicy !== true) return send(res, 400, { error: 'policy_not_accepted' });
      if (limited(ip + ':gReg', 10, 3600000)) return send(res, 429, { error: 'too_many' });
      const info = await verifyGoogleToken(String(body.idToken || ''));
      if (!info) return send(res, 401, { error: 'bad_google_token' });
      if (await store.getUserByGoogleSub(String(info.sub))) return send(res, 409, { error: 'google_already_linked' });
      const name = auth.validateName(body.name);
      if (!name) return send(res, 400, { error: 'bad_name' });
      if (reservedName(name)) return send(res, 403, { error: 'reserved_name' });
      const nameLower = auth.nameKey(name);
      if (RESERVED_NAME_KEYS.includes(nameLower) || await store.getUserByName(nameLower)) return send(res, 409, { error: 'name_taken' });
      const nowYear = new Date().getFullYear();
      const birthYear = Math.floor(Number(body.birthYear) || 0);
      if (!birthYear || birthYear < nowYear - 120 || birthYear > nowYear) return send(res, 400, { error: 'bad_birth' });
      if (nowYear - birthYear < 13) return send(res, 403, { error: 'too_young' });
      const minor = nowYear - birthYear < 18;
      let id;
      for (let i = 0; i < 5; i++) {
        const cand = auth.genId();
        if (!(await store.getUser(cand))) { id = cand; break; }
      }
      if (!id) return send(res, 500, { error: 'try_again' });
      const tgUsername = normTg(body.telegramUsername);
      const consent = minor ? 'none' : 'na';
      await store.putUser({ id, name, nameLower, createdAt: Date.now(), wins: 0, losses: 0, balance: START_BALANCE, birthYear, minor, guardian: '', consent, tgUsername, googleSub: String(info.sub), approvalPending: !tgUsername });
      const token = await newSession(id);
      users.set(id, { id, name, minor, consent, pending: !tgUsername });
      return send(res, 200, { id, name, token, wins: 0, losses: 0, level: levelOf(0), minor, consent, needTelegram: !tgUsername });
    }

    if (path === '/api/google/link' && req.method === 'POST') {
      if (limited(ip + ':gLink', 10, 600000)) return send(res, 429, { error: 'too_many' });
      let id = auth.normaliseId(body.id);
      if (!auth.isOurId(id) && body.username) {
        const byName = await store.getUserByName(auth.nameKey(body.username));
        if (byName) id = byName.id;
      }
      const rec = auth.isOurId(id) ? await store.getUser(id) : null;
      if (!rec || !rec.hash || !auth.verifyPassword(body.password, rec.salt, rec.hash)) return send(res, 401, { error: 'bad_login' });
      const info = await verifyGoogleToken(String(body.idToken || ''));
      if (!info) return send(res, 401, { error: 'bad_google_token' });
      const other = await store.getUserByGoogleSub(String(info.sub));
      if (other && other.id !== rec.id) return send(res, 409, { error: 'google_already_linked' });
      await store.updateUser(rec.id, { googleSub: String(info.sub) });
      return send(res, 200, { ok: true });
    }
    if (path === '/api/google/login' && req.method === 'POST') {
      if (limited(ip + ':glogin', 20, 600000)) return send(res, 429, { error: 'too_many' });
      const clientId = process.env.GOOGLE_CLIENT_ID || process.env.GOOGLE_WEB_CLIENT_ID || '';
      if (!clientId) return send(res, 503, { error: 'google_not_configured' });
      const idToken = String(body.idToken || '');
      if (!idToken || idToken.length > 4096) return send(res, 400, { error: 'bad_token' });
      let info = null;
      try {
        const g = await fetch('https://oauth2.googleapis.com/tokeninfo?id_token=' + encodeURIComponent(idToken));
        if (g.ok) info = await g.json();
      } catch (e) { info = null; }
      const issOk = info && (info.iss === 'accounts.google.com' || info.iss === 'https://accounts.google.com');
      if (!info || info.aud !== clientId || !issOk || String(info.email_verified) !== 'true' || !info.sub) return send(res, 401, { error: 'bad_google_token' });
      const rec = await store.getUserByGoogleSub(String(info.sub));
      if (!rec) return send(res, 404, { error: 'google_not_linked' });
      if (rec.banned) return send(res, 403, await banBody(rec.id));
      const token = await newSession(rec.id);
      users.set(rec.id, { id: rec.id, name: rec.name, minor: !!rec.minor, consent: rec.consent || 'na', pending: !!rec.approvalPending });
      return send(res, 200, { id: rec.id, name: rec.name, token, wins: rec.wins || 0, losses: rec.losses || 0, level: levelOf(rec.wins), minor: !!rec.minor, consent: rec.consent || 'na', needTelegram: !rec.tgUsername });
    }
    if (path === '/api/help/request' && req.method === 'POST') {
      if (limited(ip + ':help', 5, 3600000)) return send(res, 429, { error: 'too_many' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      const code = 'HLP-' + crypto.randomBytes(3).toString('hex').toUpperCase();
      if (!rec) return send(res, 200, { ok: true, code });
      const tg = String(body.tgUser || '').replace(/^@/, '').slice(0, 40);
      await store.setSetting('help_' + code, JSON.stringify({ userId: rec.id, name: rec.name, tgUser: tg, at: Date.now() }));
      if (admin) admin.notifyAdmin('New help request: ' + code + '\nUsername: ' + rec.name + (tg ? '\nTelegram: @' + tg : ''), [[{ text: 'Approve', callback_data: 'hlp_ok:' + code }, { text: 'Reject', callback_data: 'hlp_no:' + code }]]);
      return send(res, 200, { ok: true, code });
    }
    if (path === '/api/password/forgot' && req.method === 'POST') {
      if (limited(ip + ':forgot', 10, 3600000)) return send(res, 429, { error: 'too_many' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      if (rec && !rec.tgChat && admin && !limited(rec.id + ':pr', 1, 600000)) {
        admin.notifyAdmin('Password reset request: ' + rec.name, [[{ text: 'Approve reset', callback_data: 'pr_ok:' + rec.id }, { text: 'Reject', callback_data: 'pr_no:' + rec.id }]]);
      }
      if (rec && rec.tgChat && admin && !limited(rec.id + ':fcode', 1, 60000)) {
        const code = String(Math.floor(100000 + Math.random() * 900000));
        resetCodes.set(rec.id, { hash: crypto.createHash('sha256').update(code).digest('hex'), exp: Date.now() + 600000, tries: 0 });
        admin.sendTo(rec.tgChat, `Blind Hub: your password change code is ${code}. It is valid for 10 minutes. Do not share it with anyone.`);
      }
      return send(res, 200, { ok: true });
    }

    if (path === '/api/link/start' && req.method === 'POST') {
      // Starting to add an email to an old account: a code goes to that email. The reply is always the same.
      if (limited(ip + ':lstart', 5, 3600000)) return send(res, 429, { error: 'too_many' });
      const email = String(body.email || '').trim().toLowerCase();
      if (email.length > 120 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return send(res, 400, { error: 'bad_email' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      if (!rec) console.log('[link] skipped: username not found');
      else if (rec.emailEnc) console.log('[link] skipped: account already has an email');
      const blocked = rec && !rec.emailEnc && limited(rec.id + ':lcode', 3, 3600000);
      if (blocked) console.log('[link] skipped: 3 codes per hour limit');
      if (rec && !rec.emailEnc && !blocked) {
        const code = String(Math.floor(100000 + Math.random() * 900000));
        linkCodes.set(rec.id, { hash: crypto.createHash('sha256').update(code).digest('hex'), email, exp: Date.now() + 600000, tries: 0 });
        const sent = await mailer.send(email, 'verification', { name: rec.name, code, minutes: 10 });
        if (!sent.ok) {
          console.error('[link] verification email not sent:', sent.error || sent.status);
          linkCodes.delete(rec.id);
          return send(res, 502, { error: 'mail_failed' });
        }
      }
      return send(res, 200, { ok: true });
    }
    if (path === '/api/link/verify' && req.method === 'POST') {
      if (limited(ip + ':lverify', 20, 600000)) return send(res, 429, { error: 'too_many' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      const c = rec && linkCodes.get(rec.id);
      if (!c || c.exp < Date.now() || c.tries >= 5) return send(res, 400, { error: 'bad_code' });
      if (crypto.createHash('sha256').update(String(body.code || '')).digest('hex') !== c.hash) { c.tries += 1; return send(res, 400, { error: 'bad_code' }); }
      linkCodes.delete(rec.id);
      linkProofs.set(rec.id, { email: c.email, exp: Date.now() + 900000 });
      return send(res, 200, { ok: true });
    }
    if (path === '/api/link/connect' && req.method === 'POST') {
      // Proof is one of three: the correct password, a code sent on Telegram (/api/password/forgot), or admin approval.
      if (limited(ip + ':lconnect', 10, 600000)) return send(res, 429, { error: 'too_many' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      const proof = rec && linkProofs.get(rec.id);
      if (!rec || !proof || proof.exp < Date.now()) return send(res, 400, { error: 'not_verified' });
      if (rec.emailEnc) return send(res, 409, { error: 'already_linked' });
      let used = '';
      if (body.password && rec.hash && auth.verifyPassword(String(body.password), rec.salt, rec.hash)) used = 'password';
      const ap = ctl.resetApproved.get(rec.id);
      if (!used && ap && ap.exp > Date.now()) used = 'admin';
      const c = resetCodes.get(rec.id);
      if (!used && body.code && c && c.exp > Date.now() && c.tries < 5) {
        if (crypto.createHash('sha256').update(String(body.code)).digest('hex') === c.hash) used = 'telegram';
        else c.tries += 1;
      }
      if (!used) return send(res, 401, { error: 'not_authorized' });
      const enc = mailer.encryptEmail(proof.email);
      if (!enc) return send(res, 503, { error: 'email_storage_not_configured' });
      await store.updateUser(rec.id, { emailEnc: enc });
      linkProofs.delete(rec.id);
      if (used === 'admin') ctl.resetApproved.delete(rec.id);
      if (used === 'telegram') resetCodes.delete(rec.id);
      if (rec.tgChat && admin) admin.sendTo(rec.tgChat, 'Blind Hub: an email was added to your account. If this was not you, contact support immediately.');
      return send(res, 200, { ok: true });
    }
    if (path === '/api/password/reset' && req.method === 'POST') {
      if (limited(ip + ':reset', 20, 3600000)) return send(res, 429, { error: 'too_many' });
      const rec = await store.getUserByName(auth.nameKey(body.username || ''));
      const c = rec && resetCodes.get(rec.id);
      const ap = rec && ctl.resetApproved.get(rec.id);
      const approvedOk = !!(ap && ap.exp > Date.now());
      if (!rec || (!approvedOk && (!c || c.exp < Date.now() || c.tries >= 5))) return send(res, 400, { error: 'bad_code' });
      if (!auth.validatePassword(body.newPassword)) return send(res, 400, { error: 'bad_password' });
      if (!approvedOk && crypto.createHash('sha256').update(String(body.code || '')).digest('hex') !== c.hash) { c.tries += 1; return send(res, 400, { error: 'bad_code' }); }
      resetCodes.delete(rec.id); ctl.resetApproved.delete(rec.id);
      const pw = auth.hashPassword(body.newPassword);
      await store.updateUser(rec.id, { salt: pw.salt, hash: pw.hash });
      await store.deleteSessionsOf(rec.id);
      for (const [k, sess] of Array.from(sessions.entries())) if (sess.id === rec.id) sessions.delete(k);
      users.delete(rec.id);
      return send(res, 200, { ok: true });
    }

    // All further routes require login
    const a = await userFromToken(req);
    if (a && a.banned) return send(res, 403, await banBody(a.id));
    if (!a) return send(res, 401, { error: 'unauthorized' });
    const user = a.user;
    hub.touch(user.id);
    // (early /api/me removed: it shadowed the full route)

    const gated = path.startsWith('/api/rooms') || path === '/api/shoot' || path === '/api/state' || path.startsWith('/api/race') || path.startsWith('/api/world') || path.startsWith('/api/voice');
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

    // shop offer: developer switches it; while on, shop items cost at most 100 and give 2 rupees cashback
    const offerOn = async () => (await store.getSetting('shopOffer')) === '1';
    const sp = async (p) => ((await offerOn()) ? Math.min(p, 100) : p);
    const payShop = async (uid, amt) => { let nb = await store.adjustBalance(uid, -amt); if (await offerOn()) nb = await store.adjustBalance(uid, 10); return nb; };
    if (path === '/api/shop/offer') {
      const me = await store.getUser(user.id);
      const developer = !!(me && RESERVED_NAME_KEYS.includes(auth.nameKey(me.name)));
      if (req.method === 'POST') {
        if (!developer) return send(res, 403, { error: 'developer_only' });
        await store.setSetting('shopOffer', body.on === true ? '1' : '0');
      }
      return send(res, 200, { ok: true, on: await offerOn(), developer });
    }
    if (path === '/api/vip/buy' && req.method === 'POST') {
      if ((await store.getSetting('shopOpen')) !== '1') return send(res, 403, { error: 'shop_closed' });
      const rec = await store.getUser(user.id);
      const owned = (rec && rec.owned) || [];
      if (owned.includes(VIP_ID)) return send(res, 409, { error: 'already_owned' });
      const price = await sp(await vipPrice());
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < price) return send(res, 402, { error: 'insufficient', balance: bal || 0, price });
      const nb = await payShop(user.id, price);
      const fuel = { ...((rec && rec.fuel) || {}), heavy: ((rec && rec.fuel && rec.fuel.heavy) || 0) + 40 };
      const pr = await recordPurchase(rec, VIP_ID, price);
      await store.updateUser(user.id, { owned: [...owned, VIP_ID], fuel, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, heavyFuelLitres: fuel.heavy, invoice: pr.invoice });
    }

        if (path === '/api/blaster/buy' && req.method === 'POST') {
      const BLASTER_PRICE = 85;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < BLASTER_PRICE) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: BLASTER_PRICE });
      const nb = await payShop(user.id, BLASTER_PRICE);
      const blasters = ((rec && rec.blasters) || 0) + 1;
      const pr = await recordPurchase(rec, 'engine_blaster', BLASTER_PRICE);
      await store.updateUser(user.id, { blasters, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, blasters, invoice: pr.invoice });
    }
    if (path === '/api/protection/buy' && req.method === 'POST') {
      const TIERS = { heavy: { price: 2000, grants: ['patches', 'powerPatches', 'locationPatches'] }, medium: { price: 1000, grants: ['patches', 'powerPatches'] }, light: { price: 500, grants: ['patches'] } };
      const tier = TIERS[body.tier];
      if (tier) tier.price = await sp(tier.price);
      if (!tier) return send(res, 400, { error: 'bad_tier' });
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < tier.price) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: tier.price });
      const nb = await payShop(user.id, tier.price);
      const upd = {};
      for (const k of tier.grants) upd[k] = ((rec && rec[k]) || 0) + 1;
      const pr = await recordPurchase(rec, 'protection_' + body.tier, tier.price);
      await store.updateUser(user.id, { ...upd, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, granted: tier.grants, invoice: pr.invoice });
    }
    if (path === '/api/combo/buy' && req.method === 'POST') {
      const COMBO_PRICE = await sp(200);
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < COMBO_PRICE) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: COMBO_PRICE });
      const nb = await payShop(user.id, COMBO_PRICE);
      const combos = ((rec && rec.combos) || 0) + 1;
      const pr = await recordPurchase(rec, 'combo_patch', COMBO_PRICE);
      await store.updateUser(user.id, { combos, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, combos, invoice: pr.invoice });
    }
    if (path === '/api/battery/buy' && req.method === 'POST') {
      const BATTERY_PRICE = 100;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < BATTERY_PRICE) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: BATTERY_PRICE });
      const nb = await store.adjustBalance(user.id, -BATTERY_PRICE);
      const battery = ((rec && rec.battery) || 0) + 1;
      const pr = await recordPurchase(rec, 'battery_1', BATTERY_PRICE);
      await store.updateUser(user.id, { battery, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, battery, invoice: pr.invoice });
    }
    if (path === '/api/battery/charge' && req.method === 'POST') {
      const BATTERY_PRICE = 100;
      const rec = await store.getUser(user.id);
      const owned = (rec && rec.battery) || 0;
      let cost = 0; let nb = null; let pr = null; let battery = owned;
      if (owned < 1) {
        // It has no battery of its own: the mechanic fits a new battery and a bill must be paid
        const bal = await store.getBalance(user.id);
        if (bal === null || bal < BATTERY_PRICE) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: BATTERY_PRICE });
        cost = BATTERY_PRICE;
        nb = await store.adjustBalance(user.id, -cost);
        pr = await recordPurchase(rec, 'battery_mechanic_install', cost);
      }
      await store.updateUser(user.id, { batteryFull: true, battery, ...(pr ? { history: pr.hist } : {}) });
      return send(res, 200, { ok: true, charged: true, cost, balance: nb, batteryFull: true, invoice: pr ? pr.invoice : null });
    }
    if (path === '/api/battery/engine' && req.method === 'POST') {
      const ENGINE_PRICE = 3000;
      const rec = await store.getUser(user.id);
      if (rec && rec.batteryEngine) return send(res, 400, { error: 'already_upgraded' });
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < ENGINE_PRICE) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: ENGINE_PRICE });
      const nb = await store.adjustBalance(user.id, -ENGINE_PRICE);
      const pr = await recordPurchase(rec, 'battery_engine_upgrade', ENGINE_PRICE);
      await store.updateUser(user.id, { batteryEngine: true, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, batteryEngine: true, rangeKm: 3000, invoice: pr.invoice });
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
      // Heavy fuel only in the VIP bike; putting it in any other vehicle blows the engine (WRECKED)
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
      const feeId = vehicle === VIP_ID ? 'vip_servicing' : (vehicle === 'car_petrol' ? 'petrol_servicing' : 'servicing');
      const fee = all[feeId].price;
      // after an engine blast the repair bill is at least 5000
      const BLAST_MIN = 5000;
      const blasted = !!((rec && rec.engineBlasted) || {})[vehicle];
      const eb = { ...((rec && rec.engineBlasted) || {}) }; delete eb[vehicle];
      // The mechanic fits the parts himself: quote only shows the bill, auto really adds the parts and deducts the total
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
        if (blasted && total > 0) { items.push({ part: 'blast_multiplier', label: 'Blast damage x15', price: total * 14, fromStock: false }); total = total * 15; }
        if (blasted && total < BLAST_MIN) { items.push({ part: 'engine_rebuild', label: 'Engine Rebuild', price: BLAST_MIN - total, fromStock: false }); total = BLAST_MIN; }
        if (body.quote === true) return send(res, 200, { ok: true, quote: true, items, total });
        const bal2 = await store.getBalance(user.id);
        if (bal2 === null || bal2 < total) return send(res, 402, { error: 'insufficient', balance: bal2 || 0, price: total });
        const nb2 = await store.adjustBalance(user.id, -total);
        need.forEach((x) => { if (mine[x] > 0) mine[x] -= 1; });
        delete damaged[vehicle];
        const pr2 = await recordPurchase(rec, `auto_repair_${vehicle}`, total);
        await store.updateUser(user.id, { parts: mine, damaged, engineBlasted: eb, history: pr2.hist });
        return send(res, 200, { ok: true, status: 'ROAD_READY', balance: nb2, invoice: pr2.invoice, items, total, sounds: ['wrench_turning', 'hammer_strike', 'pneumatic_drill', 'engine_rev_success'] });
      }
      if (missing.length) return send(res, 409, { error: 'parts_missing', missing });
      const bal = await store.getBalance(user.id);
      const charge = blasted ? Math.max(fee, BLAST_MIN) : fee;
      if (bal === null || bal < charge) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: charge });
      const nb = await store.adjustBalance(user.id, -charge);
      need.forEach((x) => { mine[x] -= 1; });
      delete damaged[vehicle];
      const pr = await recordPurchase(rec, feeId, charge);
      await store.updateUser(user.id, { parts: mine, damaged, engineBlasted: eb, history: pr.hist });
      return send(res, 200, { ok: true, status: 'ROAD_READY', balance: nb, invoice: pr.invoice, sounds: ['wrench_turning', 'hammer_strike', 'pneumatic_drill', 'engine_rev_success'] });
    }

    if (path === '/api/me/birthyear' && req.method === 'POST') {
      const year = Math.floor(Number(body.birthYear) || 0);
      const nowY = new Date().getFullYear();
      if (year < 1900 || year > nowY) return send(res, 400, { error: 'bad_birth' });
      const minor = nowY - year < 18;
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

    // ---------- Match/lobby chat: spam limit (Golden Pass 10 seconds, free 60 seconds) and audit log ----------
    if (path === '/api/chat/send' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (rec && rec.banned) return send(res, 403, await banBody(rec.id));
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
    // Only once, when creating an account: rough (about city-level) location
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
      const cost = await sp((await getPrices())[months === 5 ? 'golden_5' : 'golden_1']);
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await payShop(user.id, cost);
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

    // Puncture patch: bought with game rupees (40), one use
    if (path === '/api/location_patch/buy' && req.method === 'POST') {
      const qty = Math.max(1, Math.min(5, Math.floor(Number(body.qty) || 1)));
      const cost = (await sp((await getPrices()).location_patch)) * qty;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await payShop(user.id, cost);
      const pr = await recordPurchase(rec, `location_patch x${qty}`, cost);
      const locationPatches = ((rec && rec.locationPatches) || 0) + qty;
      await store.updateUser(user.id, { locationPatches, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, locationPatches, invoice: pr.invoice });
    }
    if (path === '/api/gift/create' && req.method === 'POST') {
      const GIFT_ITEMS = ['power_patch', 'puncture_patch', 'location_patch'];
      const prices = await getPrices();
      const list = Array.isArray(body.items) ? body.items.slice(0, 5) : [];
      const want = {}; let cost = 0;
      for (const it of list) {
        const id = String((it && it.id) || '');
        if (!GIFT_ITEMS.includes(id)) return send(res, 400, { error: 'bad_item' });
        const q = Math.max(1, Math.min(5, Math.floor(Number(it.qty) || 1)));
        want[id] = (want[id] || 0) + q; cost += prices[id] * q;
      }
      if (!cost) return send(res, 400, { error: 'empty' });
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      let code;
      do { code = String(Math.floor(100000 + Math.random() * 900000)); } while (await store.getSetting('gift_' + code));
      const nb = await store.adjustBalance(user.id, -cost);
      const pr = await recordPurchase(rec, 'gift ' + Object.entries(want).map(([k, v]) => k + ' x' + v).join(', '), cost);
      await store.setSetting('gift_' + code, JSON.stringify({ items: want, from: user.id, exp: Date.now() + 7 * 86400000, used: false }));
      return send(res, 200, { ok: true, code, cost, balance: nb, days: 7, invoice: pr.invoice });
    }
    if (path === '/api/gift/redeem' && req.method === 'POST') {
      const code = String(body.code || '').replace(/\D/g, '').slice(0, 6);
      if (code.length !== 6) return send(res, 400, { error: 'bad_code' });
      const raw = await store.getSetting('gift_' + code);
      if (!raw) return send(res, 404, { error: 'not_found' });
      const g = JSON.parse(raw);
      if (g.used || g.exp < Date.now()) return send(res, 410, { error: 'expired_or_used' });
      if (g.from === user.id) return send(res, 409, { error: 'own_gift' });
      const rec = await store.getUser(user.id);
      const upd = {};
      for (const [k, v] of Object.entries(g.items || {})) {
        if (k === 'power_patch') upd.powerPatches = ((rec && rec.powerPatches) || 0) + v;
        else if (k === 'puncture_patch') upd.punctures = ((rec && rec.punctures) || 0) + v;
        else if (k === 'location_patch') upd.locationPatches = ((rec && rec.locationPatches) || 0) + v;
      }
      await store.updateUser(user.id, upd);
      await store.setSetting('gift_' + code, JSON.stringify({ ...g, used: true, usedAt: Date.now() }));
      return send(res, 200, { ok: true, items: g.items });
    }
    if (path === '/api/race/locpatch' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      const useBlaster = body.item === 'blaster';
      if (!rec || !(useBlaster ? rec.blasters > 0 : rec.locationPatches > 0)) return send(res, 403, { error: useBlaster ? 'no_blaster' : 'no_location_patch' });
      const r = race.locationPatch(user.id, body.target, body.at);
      if (r.error) return send(res, r.error === 'no_target' ? 404 : 409, { error: r.error });
      await store.updateUser(user.id, useBlaster ? { blasters: rec.blasters - 1 } : { locationPatches: rec.locationPatches - 1 });
      return send(res, 200, { ok: true, pos: r.pos, left: useBlaster ? rec.blasters - 1 : rec.locationPatches - 1 });
    }
    if (path === '/api/power_patch/buy' && req.method === 'POST') {
      const qty = Math.max(1, Math.min(5, Math.floor(Number(body.qty) || 1)));
      const cost = (await sp((await getPrices()).power_patch)) * qty;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await payShop(user.id, cost);
      const pr = await recordPurchase(rec, `power_patch x${qty}`, cost);
      const powerPatches = ((rec && rec.powerPatches) || 0) + qty;
      await store.updateUser(user.id, { powerPatches, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, powerPatches, invoice: pr.invoice });
    }    if (path === '/api/puncture/buy' && req.method === 'POST') {
      const qty = Math.max(1, Math.min(5, Math.floor(Number(body.qty) || 1)));
      const cost = (await sp((await getPrices()).puncture_patch)) * qty;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < cost) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: cost });
      const nb = await payShop(user.id, cost);
      const pr = await recordPurchase(rec, `puncture_patch x${qty}`, cost);
      const punctures = ((rec && rec.punctures) || 0) + qty;
      await store.updateUser(user.id, { punctures, history: pr.hist });
      return send(res, 200, { ok: true, balance: nb, punctures, invoice: pr.invoice });
    }

    if (path === '/api/pay/reset-start' && req.method === 'POST') {
      const rec0 = await store.getUser(user.id);
      if (!rec0 || !rec0.tgChat) return send(res, 409, { error: 'no_telegram' });
      if (!rec0.paymentId) return send(res, 409, { error: 'use_setpin' });
      const tok = process.env.TELEGRAM_BOT_TOKEN;
      if (!tok) return send(res, 503, { error: 'bot_off' });
      let code = '';
      for (let i = 0; i < 6; i++) code += String(crypto.randomInt(10));
      const sent = await fetch(`https://api.telegram.org/bot${tok}/sendMessage`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ chat_id: rec0.tgChat, text: `Blind Hub PIN reset code: ${code}\nThis code is valid for 10 minutes. Do not share it with anyone.` }) }).then((r) => r.ok).catch(() => false);
      if (!sent) return send(res, 502, { error: 'send_failed' });
      pinResetCodes.set(user.id, { code, exp: Date.now() + 600000, n: 0 });
      return send(res, 200, { ok: true });
    }
    if (path === '/api/pay/reset-confirm' && req.method === 'POST') {
      const entry = pinResetCodes.get(user.id);
      if (!entry || entry.exp < Date.now()) { pinResetCodes.delete(user.id); return send(res, 400, { error: 'code_expired' }); }
      if (entry.n >= 5) { pinResetCodes.delete(user.id); return send(res, 429, { error: 'too_many' }); }
      if (String(body.code || '') !== entry.code) { entry.n += 1; return send(res, 401, { error: 'bad_code' }); }
      const pin = String(body.pin || '');
      if (!/^[0-9]{8}$/.test(pin)) return send(res, 400, { error: 'bad_pin_format' });
      pinResetCodes.delete(user.id);
      const rec1 = await store.getUser(user.id);
      const pw1 = auth.hashPassword(pin);
      await store.updateUser(user.id, { paySalt: pw1.salt, payHash: pw1.hash, paymentId: rec1.paymentId });
      return send(res, 200, { ok: true, paymentId: rec1.paymentId });
    }
  if (path === '/api/pay/forgot' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (!rec || !rec.payHash) return send(res, 200, { ok: true, hasPin: false });
      if (limited(user.id + ':pinforgot', 1, 600000)) return send(res, 200, { ok: true, requested: false });
      if (admin) admin.notifyAdmin('PIN reset request: ' + rec.name, [[{ text: 'Approve PIN reset', callback_data: 'pin_ok:' + rec.id }, { text: 'Reject', callback_data: 'pin_no:' + rec.id }]]);
      return send(res, 200, { ok: true, hasPin: true, requested: true });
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
      if (!rec.payHash && body.bio !== true) return send(res, 403, { error: 'no_pin' });
      if (body.bio !== true && !auth.verifyPassword(String(body.pin || ''), rec.paySalt, rec.payHash)) {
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
      const isGolden = !!(rec && rec.goldenUntil > Date.now()); const tax = (amount > 100 && !isGolden) ? 50 : 0;               // 50 Gems tax on every transaction above 100
      if (tax && ((rec.gems) || 0) < tax) return send(res, 402, { error: 'need_gems', needGems: tax });   // transaction is cancelled if there are too few Gems
      const nb = await store.adjustBalance(user.id, -amount);
      try { await store.adjustBalance(to.id, amount); } catch (e) { await store.adjustBalance(user.id, amount); return send(res, 500, { error: 'failed' }); }
      const now = Date.now();
      await store.updateUser(user.id, { gems: (rec.gems || 0) - tax, history: [...(rec.history || []), { item: `transfer_out:${toId}`, price: amount, tax, at: now }].slice(-100) });
      const toRec = await store.getUser(to.id);
      await store.updateUser(to.id, { history: [...((toRec && toRec.history) || []), { item: 'transfer_in', price: amount, at: now }].slice(-100) });
      await store.pushInbox(to.id, `You received ${amount} game rupees. Sender's payment ID: ${rec.paymentId}.`);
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
      const sent = admin ? await admin.forwardFile(buf, `consent-${user.name}.${ext}`, `Guardian consent (audio)\nAccount: ${user.name}\nGuardian: ${(rec0 && rec0.guardian) || ''}\nTo suspend: /suspend ${user.name}`, { inline_keyboard: [[{ text: 'Approve', callback_data: 'c_ok:' + user.id }, { text: 'Reject', callback_data: 'c_no:' + user.id }]] }) : false;
      if (!sent) return send(res, 503, { error: 'admin_unavailable' });
      await store.updateUser(user.id, { consent: 'submitted', consentAt: Date.now() });
      user.consent = 'submitted';
      return send(res, 200, { ok: true });
    }

    if (path === '/api/me/telegram' && req.method === 'POST') {
      const tg = normTg(body.telegramUsername);
      if (!tg) return send(res, 400, { error: 'bad_telegram' });
      await store.updateUser(user.id, { tgUsername: tg });
      return send(res, 200, { ok: true, telegramUsername: tg });
    }

    if (path === '/api/telegram/link-start' && req.method === 'POST') {
      const alpha = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
      let code = '';
      for (let i = 0; i < 6; i++) code += alpha[crypto.randomInt(alpha.length)];
      ctl.linkCodes.set(code, { id: user.id, exp: Date.now() + 900000 });
      await store.setSetting('lk_' + code, JSON.stringify({ id: user.id, exp: Date.now() + 900000 })).catch(() => {});
      const bot = ctl.botName || '';
      return send(res, 200, { code, bot, url: bot ? `https://t.me/${bot}?start=link_${code}` : 'https://t.me/' });
    }

    if (path.startsWith('/api/world/invite') || path === '/api/world/invites') {
      const tnow = Date.now();
      for (const [iid, iv] of worldInvites) if (tnow - iv.at > INVITE_MS) worldInvites.delete(iid);
      if (path === '/api/world/invites' && req.method === 'GET') {
        appPresence.set(user.id, tnow);
        const mine = [...worldInvites.values()].filter((iv) => iv.toId === user.id && iv.state === 'pending').map((iv) => ({ id: iv.id, from: iv.fromName, code: iv.code }));
        return send(res, 200, { invites: mine.slice(0, 5) });
      }
      if (path === '/api/world/invite' && req.method === 'POST') {
        const room = worldHub.roomOf(user.id);
        if (!room) return send(res, 409, { error: 'not_in_room' });
        if (room.started) return send(res, 409, { error: 'already_started' });
        if (room.players.size >= 3) return send(res, 409, { error: 'room_full' });
        const target = await store.getUserByName(auth.nameKey(String(body.username || '').trim()));
        if (!target) return send(res, 404, { error: 'user_not_found' });
        if (target.id === user.id) return send(res, 400, { error: 'self' });
        if (!(appPresence.get(target.id) > tnow - PRESENT_MS)) return send(res, 409, { error: 'not_in_app' });
        if (worldHub.roomOf(target.id)) return send(res, 409, { error: 'already_in_room' });
        for (const iv of worldInvites.values()) if (iv.toId === target.id && iv.state === 'pending') return send(res, 409, { error: 'invite_pending' });
        if (worldInvites.size > 500) return send(res, 503, { error: 'busy_server' });
        const id = `i${tnow}${Math.random().toString(36).slice(2, 8)}`;
        worldInvites.set(id, { id, code: room.code, fromId: user.id, fromName: user.name, toId: target.id, state: 'pending', at: tnow });
        return send(res, 200, { ok: true, id, to: target.name });
      }
      if ((path === '/api/world/invite/accept' || path === '/api/world/invite/decline') && req.method === 'POST') {
        const iv = worldInvites.get(String(body.id || ''));
        if (!iv || iv.toId !== user.id || iv.state !== 'pending') return send(res, 404, { error: 'not_found' });
        if (path.endsWith('/decline')) { iv.state = 'declined'; return send(res, 200, { ok: true }); }
        const rec = await store.getUser(user.id);
        const out = worldHub.join(user, iv.code, (rec && rec.worldBag) || {}, (rec && rec.itemTaker) || null);
        if (!out || out.error) return send(res, 409, { error: (out && out.error) || 'join_failed' });
        if (rec && rec.worldBag && Object.keys(rec.worldBag).length) await store.updateUser(user.id, { worldBag: {} });
        if (rec && rec.itemTaker) await store.updateUser(user.id, { itemTaker: null });
        iv.state = 'accepted';
        // Both matches start automatically: the host and at least 2 players must be present
        const room = worldHub.roomOf(user.id);
        if (room && room.hostId === iv.fromId && room.players.size >= 2 && !room.started) worldHub.start(room.hostId);
        return send(res, 200, { ok: true, code: iv.code });
      }
    }

    if (path.startsWith('/api/voice/')) {
      // Voice chat: both players must have Golden Pass
      const isGolden = async (uid) => { const r = await store.getUser(uid); return !!(r && r.goldenUntil > Date.now()); };
      if (path === '/api/voice/state' && req.method === 'GET') {
        const since = Number(url.searchParams.get('since') || 0);
        return send(res, 200, { ...voiceHub.state(user.id, since), golden: await isGolden(user.id) });
      }
      if (path === '/api/voice/invite' && req.method === 'POST') {
        if (!(await isGolden(user.id))) return send(res, 403, { error: 'needs_golden' });
        const room = worldHub.roomOf(user.id);
        if (!room) return send(res, 409, { error: 'not_in_room' });
        const others = [...room.players.values()].filter((p) => p.id !== user.id && (!body.target || p.id === body.target));
        if (!others.length) return send(res, 404, { error: 'no_other_player' });
        const to = others[0];
        if (!(await isGolden(to.id))) return send(res, 403, { error: 'other_needs_golden' });
        const out = voiceHub.invite({ id: user.id, name: user.name }, { id: to.id, name: to.name });
        return reply(out);
      }
      if (path === '/api/voice/accept' && req.method === 'POST') return reply(voiceHub.accept(user.id, body.id));
      if (path === '/api/voice/decline' && req.method === 'POST') return reply(voiceHub.decline(user.id, body.id));
      if (path === '/api/voice/end' && req.method === 'POST') return reply(voiceHub.end(user.id, body.id));
      if (path === '/api/voice/signal' && req.method === 'POST') return reply(voiceHub.signal(user.id, body.id, String(body.kind || ''), body.data));
      return send(res, 404, { error: 'not_found' });
    }

    if (path.startsWith('/api/world/')) {
      const wnow = Date.now();
      worldHub.cleanup(wnow);
      if (path === '/api/world/create' && req.method === 'POST' || path === '/api/world/join' && req.method === 'POST') {
        // Game items bought from the shop go into this game, then become empty again
        const rec = await store.getUser(user.id);
        // The Item Taker setting also applies once in the same way, then it empties
        const extra = (rec && rec.worldBag) || {};
        const taker = (rec && rec.itemTaker) || null;
        const out = path.endsWith('/create') ? worldHub.create(user, { hard: !!body.hard, extra, taker }) : worldHub.join(user, body.code, extra, taker);
        if (out && out.code && Object.keys(extra).length) await store.updateUser(user.id, { worldBag: {} });
        if (out && out.code && taker) await store.updateUser(user.id, { itemTaker: null });
        return reply(out);
      }
      if (path === '/api/world/start' && req.method === 'POST') return reply(worldHub.start(user.id));
      if (path === '/api/world/leave' && req.method === 'POST') { worldHub.leave(user.id); return send(res, 200, { ok: true }); }
      if (path === '/api/world/act' && req.method === 'POST') {
        const room = worldHub.roomOf(user.id);
        if (!room) return reply({ error: 'not_in_room' });
        return reply(room.act(user.id, String(body.action || ''), body.arg, wnow));
      }
      if (path === '/api/world/state' && req.method === 'GET') {
        const room = worldHub.roomOf(user.id);
        if (!room) return reply({ error: 'not_in_room' });
        room.advance(wnow);
        const since = Number(url.searchParams.get('since') || 0);
        return send(res, 200, { ...room.snapshot(user.id), events: room.eventsFor(user.id, since) });
      }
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
      const autoRec = await store.getUser(user.id);
    const wantCombo = body.combo !== false && !!(autoRec && autoRec.combos > 0);
    if (wantCombo) {
      const crec = autoRec;
      const cr = race.join(user, body.code, su.vehicle, su.fuel, true);
      if (cr.error) return reply(cr);
      await store.updateUser(user.id, { combos: crec.combos - 1 });
      return reply(cr);
    }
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
      // Accident patch: no shield (including Golden Pass) stops this   // Golden Pass holders are safe
      const r = race.accident(user.id, body.target);
      if (r.error) return reply(r);
      await store.updateUser(user.id, { patches: rec.patches - 1 });
      return send(res, 200, { ok: true, afterMs: r.afterMs });
    }
    if (path === '/api/race/puncture' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (!rec || !(rec.punctures > 0)) return send(res, 403, { error: 'no_puncture' });
      const r = race.puncture(user.id, body.target);   // Golden Pass holders are not safe either
      if (r.error) return send(res, r.error === 'no_target' ? 404 : 409, { error: r.error });
      const left = rec.punctures - 1;
      await store.updateUser(user.id, { punctures: left });
      return send(res, 200, { ok: true, forMs: r.forMs, left });
    }
    if (path === '/api/race/powerpatch' && req.method === 'POST') {
      const rec = await store.getUser(user.id);
      if (!rec || !(rec.powerPatches > 0)) return send(res, 403, { error: 'no_power_patch' });
      const r = race.powerPatch(user.id, body.target, String(body.mode || ''));
      if (r.error) return send(res, r.error === 'no_target' ? 404 : 409, { error: r.error });
      const left = rec.powerPatches - 1;
      await store.updateUser(user.id, { powerPatches: left });
      return send(res, 200, { ok: true, mode: r.mode, left });
    }    if (path === '/api/race/input' && req.method === 'POST') return reply(race.input(user.id, body));
    if (path === '/api/race/leave' && req.method === 'POST') { race.leave(user.id); return send(res, 200, { ok: true }); }

    if (path === '/api/flight/reward' && req.method === 'POST') {
    const rec = await store.getUser(user.id);
    if (Date.now() - ((rec && rec.flightRewardAt) || 0) < 60000) return send(res, 429, { error: 'wait' });
    const gems = ((rec && rec.gems) || 0) + 1;
    await store.updateUser(user.id, { gems, flightRewardAt: Date.now() });
    return send(res, 200, { ok: true, gems });
  }
  if (path === '/api/inventory/restore' && req.method === 'POST') {
    if (limited(user.id + ':restore', 10, 3600000)) return send(res, 429, { error: 'too_many' });
    const rec = await store.getUser(user.id);
    const ow = [...((rec && rec.owned) || [])];
    const restored = [];
    for (const h of ((rec && rec.history) || [])) {
      const name = String((h && h.item) || '').split(' x')[0];
      if ((name.startsWith('veh_') || name.startsWith('engine_') || name === 'vip_super_bike') && !ow.includes(name)) { ow.push(name); restored.push(name); }
    }
    if (restored.length) await store.updateUser(user.id, { owned: ow });
    return send(res, 200, { ok: true, restored, owned: ow });
  }
  if (path === '/api/shop/buy-qty' && req.method === 'POST') {
      if ((await store.getSetting('shopOpen')) !== '1') return send(res, 403, { error: 'shop_closed' });
      const item = String(body.item || '');
      const qty = Math.floor(Number(body.qty));
      if (!(qty >= 1)) return send(res, 400, { error: 'bad_qty' });
      const unit = (await getPrices())[item];
      if (!unit) return send(res, 400, { error: 'bad_item' });
      if ((item.startsWith('veh_') || item.startsWith('engine_')) && qty !== 1) return send(res, 400, { error: 'qty_one_only' });
      const total = unit * qty;
      const rec = await store.getUser(user.id);
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < total) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: total });
      const patchK = Math.floor(qty / 5);
      const patchUnit = patchK > 0 ? (await getPrices()).patch_gems * patchK : 0;
      const gemsNow = (rec && rec.gems) || 0;
      const patchInGems = patchUnit > 0 && gemsNow >= patchUnit;
      const patchInRupees = patchUnit > 0 && !patchInGems ? patchUnit : 0;
      const gemsCost = patchInGems ? patchUnit : 0;
      if (bal < total + patchInRupees) return send(res, 402, { error: 'insufficient', balance: bal || 0, price: total + patchInRupees });
      const nb = await store.adjustBalance(user.id, -(total + patchInRupees));
      const pr = await recordPurchase(rec, item + ' x' + qty, total);
      const upd = { history: pr.hist, gems: gemsNow - gemsCost + (item === 'gem_pack' ? 100 * qty : 0), patches: ((rec && rec.patches) || 0) + patchK + (item === 'patch_gems' ? qty : 0) };
      if (item === 'puncture_patch') upd.punctures = ((rec && rec.punctures) || 0) + qty;
      else if (item.startsWith('veh_') || item.startsWith('engine_')) { const ow = (rec && rec.owned) || []; upd.owned = ow.includes(item) ? ow : [...ow, item]; }
      else if (item !== 'gem_pack' && item !== 'patch_gems') { const bag = { ...((rec && rec.bag) || {}) }; bag[item] = (bag[item] || 0) + qty; upd.bag = bag; }
      await store.updateUser(user.id, upd);
      return send(res, 200, { ok: true, balance: nb, item, qty, total, invoice: pr.invoice });
    }
  if (path === '/api/shop/buy' && req.method === 'POST') {
      if ((await store.getSetting('shopOpen')) !== '1') return send(res, 403, { error: 'shop_closed' });
      const item = String(body.item || '');
      // Game items (found at home + granite bomb): can be bought again every time
      // Plane: one in the bag (flown in the lobby or in a match). Item Taker: 50 + speed game rupees, buy again after changing the setting
      const WSHOP = { world_grenade: ['GRENADE', 50], world_knife: ['KNIFE', 30], world_medkit: ['MEDKIT', 40], world_magazine: ['MAGAZINE', 20], world_granite: ['GRANITE', 500], world_aeroplane: ['AEROPLANE', 3000] };
      const isTaker = item === 'world_itemtaker';
      if (WSHOP[item] || isTaker) {
        let key = null, wprice = 0, taker = null;
        if (isTaker) {
          const v = validateTaker(body.speed, body.quantities);
          if (v.error) return send(res, 400, { error: v.error });
          taker = { speed: v.speed, quantities: v.quantities };
          wprice = takerPrice(v.speed);
        } else [key, wprice] = WSHOP[item];
        const wrec = await store.getUser(user.id);
        const bal0 = await store.getBalance(user.id);
        wprice = await sp(wprice);
      if (bal0 === null || bal0 < wprice) return send(res, 402, { error: 'insufficient', balance: bal0 || 0, price: wprice });
        const nbw = await payShop(user.id, wprice);
        const prw = await recordPurchase(wrec, item, wprice);
        if (isTaker) {
          await store.updateUser(user.id, { itemTaker: taker, history: prw.hist });
        } else {
          const wbag = { ...((wrec && wrec.worldBag) || {}) };
          wbag[key] = (wbag[key] || 0) + 1;
          await store.updateUser(user.id, { worldBag: wbag, history: prw.hist });
        }
        return send(res, 200, { ok: true, balance: nbw, item, price: wprice, invoice: prw.invoice });
      }
      let price = (await getPrices())[item];
      if (!price && item.startsWith('route_')) { const rr = (await getRoutes())[item]; if (rr && rr.active) price = rr.price; }
      if (!price) return send(res, 400, { error: 'bad_item' });
      price = await sp(price);
      const rec = await store.getUser(user.id);
      const owned = (rec && rec.owned) || [];
      if (owned.includes(item)) return send(res, 409, { error: 'already_owned' });
      const bal = await store.getBalance(user.id);
      if (bal === null || bal < price) return send(res, 402, { error: 'insufficient', balance: bal || 0, price });
      const nb = await payShop(user.id, price);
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
      return send(res, 200, { developer: !!(rec && RESERVED_NAME_KEYS.includes(auth.nameKey(rec.name))), gems: (rec && rec.gems) || 0, patches: (rec && rec.patches) || 0, punctures: (rec && rec.punctures) || 0, golden: !!(rec && rec.goldenUntil > Date.now()), goldenUntil: (rec && rec.goldenUntil) || 0, nameVerified: !!(rec && rec.nameVerified), paymentId: (rec && rec.paymentId) || '', hasPin: !!(rec && rec.payHash), verified: !!(rec && rec.official), telegramUsername: (rec && rec.tgUsername) || '', needTelegram: !(rec && rec.tgUsername), nameChangeInDays: Math.max(0, Math.ceil((((rec && rec.nameChangedAt) || 0) + 864000000 - Date.now()) / 86400000)), owned: (rec && rec.owned) || [], powerPatches: (rec && rec.powerPatches) || 0, locationPatches: (rec && rec.locationPatches) || 0, minor: !!(rec && rec.minor), consent: (rec && rec.consent) || 'na', telegram: !!(rec && rec.tgChat), inbox: (rec && rec.inbox) || [], id: user.id, name: user.name, balance: (rec && typeof rec.balance === 'number') ? rec.balance : START_BALANCE, wins: (rec && rec.wins) || 0, losses: (rec && rec.losses) || 0, level: levelOf(rec && rec.wins) });
    }
    if (path === '/api/balance' && req.method === 'GET') return send(res, 200, { balance: await store.getBalance(user.id) });
    // Game fines and rewards. Limits: fine <= 20000, reward <= 1000, and reward speed is one per 20 seconds.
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

  // ?? ?? ???? ?? ???? ???? ?????? ????-????: ???-??? ???? ?? ????? ???? ?? ?? ??? ???? ????
  const queues = new Map();
  const MONEY = /^\/api\/.*(shop|vip|fuel|battery|buy|redeem|promo|repair|\/pay\/)/;
  const inTurn = (req, res) => {
    const key = req.method === 'POST' && MONEY.test(req.url) && req.headers.authorization;
    if (!key) return handle(req, res);
    const run = (queues.get(key) || Promise.resolve()).then(() => handle(req, res));
    const tail = run.catch(() => {}).then(() => { if (queues.get(key) === tail) queues.delete(key); });
    queues.set(key, tail);
    return run;
  };

  return http.createServer((req, res) => {
    inTurn(req, res).catch((e) => {
      console.error('Error:', e && e.message);
      try { send(res, 500, { error: 'server_error' }); } catch (x) { /* response already sent */ }
    });
  });
}

function start() {
  process.on('unhandledRejection', (e) => console.error('unhandled:', (e && e.stack) || e));
  const store = createStore();
  const banned = new Set();
  const hub = new Hub(Date.now, (match, winner) => {
    // Win/loss stats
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
    console.log(`Blind Carrom server running, port ${port}, database: ${store.kind}, Telegram bot: ${admin ? 'on' : 'off'}`);
    if (admin) {
      botUsername(token).then(async (u) => {
        ctl.botName = u || '';
        const claimed = await store.getSetting('adminChatId').catch(() => null);
        if (claimed) console.log('Telegram admin is already set.');
        else if (u) console.log(`Admin claim link (open it on your phone, then press Start): https://t.me/${u}?start=${admin.claimCode}`);
        else console.log('Bot username not found. Check the token.');
      }).catch(() => {});
    }
    const publicUrl = process.env.RENDER_EXTERNAL_URL || process.env.PUBLIC_URL;
    if (admin && publicUrl) {
      setupWebhook(token, publicUrl)
        .then((ok) => console.log('Telegram webhook:', ok ? 'set' : 'not set'))
        .catch((e) => console.error('webhook error:', e && e.message));
    }
  });
  return server;
}

if (require.main === module) start();
module.exports = { createApp, makeCtl };
