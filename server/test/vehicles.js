'use strict';
process.env.ALLOW_LEGACY_REGISTER = '1';
const assert = require('assert');
const http = require('http');
const { createApp, makeCtl } = require('../server.js');
const { MemoryStore } = require('../store.js');
const { Hub } = require('../hub.js');
const { createAdmin } = require('../admin.js');
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const admin = createAdmin({ store, hub, token: '123456789:AAFakeVehTokenWW', ctl, passHash: undefined, send: async () => true, sendFile: async () => true });
const server = createApp(store, hub, { legacyAuth: true, admin, ctl, banned });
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
  await store.setSetting('adminChatId', '555'); await store.setSetting('shopOpen', '1');
  let r = await C('GET', '/api/vehicles'); assert.strictEqual(r.body.vehicles.bike_nimble.price, 0);
  await admin.handleUpdate({ message: { chat: { id: 555 }, text: '/vehicle veh_car_sport 3500', message_id: 1 } });
  r = await C('GET', '/api/shop'); assert.strictEqual(r.body.prices.veh_car_sport, 3500);
  const u = (await C('POST', '/api/register', { name: 'Chalak', password: 'abcd1234', telegramUsername: 'tg_test_user',  birthYear: 1995 })).body;
  await store.adjustBalance(u.id, -(await store.getBalance(u.id))); await store.adjustBalance(u.id, 3500);
  r = await C('POST', '/api/shop/buy', { item: 'veh_car_sport' }, u.token); assert.strictEqual(r.status, 200);
  console.log('गाड़ी की कीमत और गुण कॉन्फ़िग से बदलते हैं, बिल्ड के बिना'); server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
