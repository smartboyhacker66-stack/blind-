'use strict';
process.env.ALLOW_LEGACY_REGISTER = '1';
const assert = require('assert');
const http = require('http');
const { createApp, makeCtl } = require('../server.js');
const { MemoryStore } = require('../store.js');
const { Hub } = require('../hub.js');
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const server = createApp(store, hub, { legacyAuth: true, ctl, banned });
function call(port, method, path, body, tok) {
  return new Promise((resolve, reject) => {
    const data = body ? JSON.stringify(body) : null;
    const req = http.request({ host: '127.0.0.1', port, method, path, headers: { 'Content-Type': 'application/json', ...(tok ? { Authorization: 'Bearer ' + tok } : {}), ...(data ? { 'Content-Length': Buffer.byteLength(data) } : {}) } }, (res) => {
      let b = ''; res.on('data', (c) => (b += c)); res.on('end', () => resolve({ status: res.statusCode, body: b ? JSON.parse(b) : {} }));
    });
    req.on('error', reject); if (data) req.write(data); req.end();
  });
}
(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port; const C = (m, p, b, t) => call(port, m, p, b, t);
  await store.setSetting('shopOpen', '1');
  let r = await C('GET', '/api/vehicles'); assert.ok(!('vip_super_bike' in r.body.vehicles));
  const u = (await C('POST', '/api/register', { name: 'VipWala', password: 'abcd1234', telegramUsername: 'tg_test_user',  birthYear: 1990 })).body;
  await store.adjustBalance(u.id, -(await store.getBalance(u.id)));
  r = await C('POST', '/api/fuel/buy', { kind: 'heavy', litres: 1 }, u.token); assert.strictEqual(r.status, 403);
  r = await C('POST', '/api/vip/buy', {}, u.token); assert.strictEqual(r.status, 402); assert.strictEqual(r.body.price, 50000);
  await store.adjustBalance(u.id, 50000);
  r = await C('POST', '/api/vip/buy', {}, u.token); assert.strictEqual(r.status, 200); assert.strictEqual(r.body.heavyFuelLitres, 40);
  r = await C('POST', '/api/vip/buy', {}, u.token); assert.strictEqual(r.status, 409);
  r = await C('POST', '/api/fuel/refuel', { kind: 'heavy', vehicle: 'car_sedan', litres: 5 }, u.token); assert.strictEqual(r.body.status, 'WRECKED');
  r = await C('POST', '/api/fuel/refuel', { kind: 'heavy', vehicle: 'vip_super_bike', litres: 5 }, u.token); assert.strictEqual(r.body.status, 'REFUELED'); assert.strictEqual(r.body.fuel.heavy, 35);
  await store.adjustBalance(u.id, 1000);
  r = await C('POST', '/api/fuel/buy', { kind: 'standard', litres: 10 }, u.token); assert.strictEqual(r.body.balance, 500);
  console.log('VIP बाइक, भारी ईंधन और इंजन फटने का नियम सर्वर पर जाँचा गया'); server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
