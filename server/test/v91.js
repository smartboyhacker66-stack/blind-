'use strict';
process.env.ALLOW_LEGACY_REGISTER = '1';
const assert = require('assert');
const http = require('http');
const crypto = require('crypto');
const { createApp, makeCtl } = require('../server.js');
const { MemoryStore } = require('../store.js');
const { Hub } = require('../hub.js');
const { Race } = require('../race.js');
const auth = require('../auth.js');

let clock = 0;
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const race = new Race(() => clock);
const server = createApp(store, hub, { ctl, banned, race, mailer: { welcome() {}, nameVerified() {}, suspended() {}, reactivated() {}, banned() {}, notice() {}, firstPurchase() {} } });
function call(port, method, path, body, tok) {
  return new Promise((resolve, reject) => {
    const data = body ? JSON.stringify(body) : null;
    const req = http.request({ host: '127.0.0.1', port, method, path, headers: { 'Content-Type': 'application/json', ...(tok ? { Authorization: 'Bearer ' + tok } : {}), ...(data ? { 'Content-Length': Buffer.byteLength(data) } : {}) } }, (res) => {
      let b = ''; res.on('data', (c) => (b += c)); res.on('end', () => resolve({ status: res.statusCode, body: b ? JSON.parse(b) : {} }));
    });
    req.on('error', reject); if (data) req.write(data); req.end();
  });
}
let n = 0; const ok = (m) => console.log(`${++n} ठीक: ${m}`);
(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port; const C = (m, p, b, t) => call(port, m, p, b, t);
  const G = (sub, name) => C('POST', '/api/register', { name, password: 'abcd1234', birthYear: 1990, telegramUsername: 'tg_' + sub.replace(/[^a-z0-9]/gi, '').slice(0, 20) });
  await store.setSetting('shopOpen', '1');
  const give = async (id, rupees) => { await store.adjustBalance(id, -(await store.getBalance(id))); await store.adjustBalance(id, rupees); };

  const p1 = (await G('sub-P1', 'Puncturer')).body; const p2 = (await G('sub-P2', 'Gold Victim')).body;
  await store.updateUser(p2.id, { goldenUntil: Date.now() + 86400000 });
  await give(p1.id, 30);
  let r = await C('POST', '/api/puncture/buy', { qty: 1 }, p1.token); assert.strictEqual(r.status, 402);
  await give(p1.id, 100);
  r = await C('POST', '/api/puncture/buy', { qty: 1 }, p1.token); assert.strictEqual(r.status, 200); assert.strictEqual(r.body.balance, 60); assert.strictEqual(r.body.punctures, 1); assert.ok(r.body.invoice);
  assert.strictEqual((await C('GET', '/api/me', null, p1.token)).body.punctures, 1);
  ok('पंचर पैच 40 गेम रुपये का; पैसे कम हों तो रद्द; ख़रीद पर इनवॉइस');

  const room = (await C('POST', '/api/race/create', { max: 2, length: 3000 }, p1.token)).body.code;
  await C('POST', '/api/race/join', { code: room }, p2.token);
  clock = 1000; await C('GET', '/api/race/state', null, p1.token);
  clock = 7000; await C('GET', '/api/race/state', null, p1.token);
  for (const t of [p1, p2]) await C('POST', '/api/race/input', { gas: true }, t.token);
  clock = 12000;
  const before = (await C('GET', '/api/race/state', null, p2.token)).body.you.pos;
  r = await C('POST', '/api/race/puncture', { target: 'Gold Victim' }, p1.token);
  assert.strictEqual(r.status, 200, 'Golden Pass पंचर से नहीं बचाता'); assert.strictEqual(r.body.left, 0);
  assert.strictEqual((await C('POST', '/api/race/puncture', { target: 'Gold Victim' }, p1.token)).body.error, 'no_puncture');
  const ev = (await C('GET', '/api/race/state', null, p2.token)).body.events.find((e) => e.type === 'puncture'); assert.ok(ev && ev.toYou === true);
  clock = 20000; const mid = (await C('GET', '/api/race/state', null, p2.token)).body.you.pos;
  const norm = (await C('GET', '/api/race/state', null, p1.token)).body.you.pos;
  assert.ok(mid < norm, 'पंचर वाली बाइक धीमी'); assert.ok(mid >= before);
  ok('पंचर पैच Golden Pass वाले पर भी चला; सामने वाली बाइक धीमी हुई; पैच एक बार में ख़त्म');

  const srv2 = createApp(new MemoryStore(), new Hub(), {}); await new Promise((r2) => srv2.listen(0, '127.0.0.1', r2));
  r = await call(srv2.address().port, 'GET', '/api/ping'); assert.strictEqual(r.body.version, '1.1.1'); assert.strictEqual(r.body.google, undefined);
  srv2.close();
  ok('/api/ping में अब Google का कोई संकेत नहीं, version 1.1.1');

  console.log('\nसारी v9.1 जाँचें पास'); server.close(); process.exit(0);
})().catch((e) => { console.error(e); process.exit(1); });
