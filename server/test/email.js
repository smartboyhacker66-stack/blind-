'use strict';
const assert = require('assert');
const http = require('http');
const { createApp, makeCtl } = require('../server.js');
const { MemoryStore } = require('../store.js');
const { Hub } = require('../hub.js');
const sent = []; let mailOk = true;
const mailer = { enabled: true, send: async (to, s, t) => { if (!mailOk) return false; sent.push({ to, s, t }); return true; }, welcome: async () => {}, notice: async () => {}, suspended: async () => {}, reactivated: async () => {}, banned: async () => {}, nameVerified: async () => {}, firstPurchase: async () => {} };
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const server = createApp(store, hub, { ctl, banned, mailer });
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
  assert.strictEqual((await C('POST', '/api/email/start', { email: 'bad' })).status, 400);
  assert.strictEqual((await C('POST', '/api/email/start', { email: 'Player.One@Example.com' })).body.ok, true);
  const mail = sent.at(-1); assert.strictEqual(mail.to, 'player.one@example.com');
  const code = /(\d{6})/.exec(mail.t)[1];
  assert.strictEqual((await C('POST', '/api/email/verify', { email: 'player.one@example.com', code: '000000' })).status, 400);
  const r = await C('POST', '/api/email/verify', { email: 'player.one@example.com', code });
  assert.strictEqual(r.status, 200); assert.ok(r.body.token); assert.strictEqual(r.body.name, 'playerone');
  assert.ok(/activated/i.test(r.body.message));
  assert.strictEqual((await C('POST', '/api/email/verify', { email: 'player.one@example.com', code })).status, 400);
  const again = await C('POST', '/api/email/start', { email: 'player.one@example.com' });
  const c2 = /(\d{6})/.exec(sent.at(-1).t)[1];
  const r2 = await C('POST', '/api/email/verify', { email: 'player.one@example.com', code: c2 });
  assert.strictEqual(r2.body.id, r.body.id);
  // मेल सच में न जाए तो "भेज दिया" नहीं कहना है: 503 mail_failed, और कोई कोड सहेजा नहीं जाए
  mailOk = false;
  const bad = await C('POST', '/api/email/start', { email: 'fail.case@example.com' });
  assert.strictEqual(bad.status, 503); assert.strictEqual(bad.body.error, 'mail_failed');
  assert.strictEqual((await C('POST', '/api/email/verify', { email: 'fail.case@example.com', code: '123456' })).status, 400);
  mailOk = true;
  console.log('ईमेल कोड लॉगिन: 6 अंक का कोड भेजा, गलत कोड नामंज़ूर, सही पर खाता सक्रिय, दोबारा वही खाता'); server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
