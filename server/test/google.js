'use strict';
process.env.ALLOW_LEGACY_REGISTER = '1';
const assert = require('assert');
const http = require('http');
const crypto = require('crypto');
const { createApp, makeCtl } = require('../server.js');
const { MemoryStore } = require('../store.js');
const { Hub } = require('../hub.js');
const { makeGoogleVerifier } = require('../google.js');

const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'k1', alg: 'RS256', use: 'sig' };
const b64 = (o) => Buffer.from(typeof o === 'string' ? o : JSON.stringify(o)).toString('base64url');
function token(claims, key = privateKey) {
  const h = b64({ alg: 'RS256', kid: 'k1', typ: 'JWT' }); const p = b64(claims);
  const sig = crypto.sign('RSA-SHA256', Buffer.from(h + '.' + p), key).toString('base64url');
  return `${h}.${p}.${sig}`;
}
const CLIENT = 'client-123.apps.googleusercontent.com';
const base = (extra) => ({ iss: 'https://accounts.google.com', aud: CLIENT, exp: Math.floor(Date.now() / 1000) + 600, sub: 'sub-A', name: 'Monica Singh', email: 'monica328@gmail.com', email_verified: true, ...extra });
const verify = makeGoogleVerifier({ clientId: CLIENT, fetchJwks: async () => [jwk] });
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const server = createApp(store, hub, { legacyAuth: true, ctl, banned, googleVerifier: verify });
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
  assert.ok(await verify(token(base())));
  assert.strictEqual(await verify(token(base({ aud: 'dusra' }))), null);
  assert.strictEqual(await verify(token(base({ iss: 'evil.com' }))), null);
  assert.strictEqual(await verify(token(base({ exp: 1 }))), null);
  assert.strictEqual(await verify(token(base(), crypto.generateKeyPairSync('rsa', { modulusLength: 2048 }).privateKey)), null);
  assert.strictEqual(await verify('abc.def'), null);
  ok('टोकन की जाँच: सही चला; ग़लत audience, issuer, पुराना समय, ग़लत हस्ताक्षर नामंज़ूर');

  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port; const C = (m, p, b, t) => call(port, m, p, b, t);
  let r = await C('POST', '/api/login/google', { idToken: token(base()) });
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.name, 'Monica Singh'); assert.strictEqual(r.body.verified, false); assert.strictEqual(r.body.needBirthYear, true);
  const rec = await store.getUser(r.body.id);
  assert.strictEqual(rec.email, 'monica328@gmail.com'); assert.ok(!JSON.stringify(rec).includes('sub-A')); assert.strictEqual(rec.googleKey.length, 64);
  assert.strictEqual((await C('POST', '/api/login/google', { idToken: token(base()) })).body.id, r.body.id);
  assert.strictEqual((await C('POST', '/api/login/google', { idToken: 'nakli' })).status, 401);
  r = await C('POST', '/api/login/google', { idToken: token(base({ sub: 'sub-B', email: 'm2@gmail.com' })) });
  assert.strictEqual(r.body.name, 'Monica Singh2');
  ok('Google से नया खाता: नाम Google से, ईमेल सिर्फ़ ईमेल भेजने के लिए सहेजा, Google आईडी का सिर्फ़ हैश, दोबारा वही खाता, समान नाम पर संख्या');

  r = await C('POST', '/api/login/google', { idToken: token(base({ sub: 'sub-O', email: 'bits.headquarter505@gmail.com', name: 'Koi Aur' })) });
  assert.strictEqual(r.body.name, 'Blind Indian Tech Support'); assert.strictEqual(r.body.verified, true);
  r = await C('POST', '/api/login/google', { idToken: token(base({ sub: 'sub-O2', email: 'bits.headquarter505@gmail.com', email_verified: false })) });
  assert.strictEqual(r.body.verified, false); assert.notStrictEqual(r.body.name, 'Blind Indian Tech Support');
  r = await C('POST', '/api/login/google', { idToken: token(base({ sub: 'sub-N', name: 'Blind Indian Tech Support', email: 'nakli@gmail.com' })) });
  assert.strictEqual(r.body.verified, false); assert.ok(!/blind indian tech support/i.test(r.body.name));
  ok('आधिकारिक ईमेल पर "Blind Indian Tech Support" और verified; नक़ल वाले को वह नाम नहीं मिलता');

  const old = (await C('POST', '/api/register', { name: 'Purana', password: 'abcd1234', birthYear: 1990 })).body;
  await store.adjustBalance(old.id, 777); const bal = await store.getBalance(old.id);
  r = await C('POST', '/api/google/link', { idToken: token(base({ sub: 'sub-P', email: 'purana@gmail.com', name: 'Purana G' })) }, old.token); assert.strictEqual(r.status, 200);
  r = await C('POST', '/api/login/google', { idToken: token(base({ sub: 'sub-P', email: 'purana@gmail.com', name: 'Purana G' })) });
  assert.strictEqual(r.body.id, old.id); assert.strictEqual(r.body.name, 'Purana'); assert.strictEqual(await store.getBalance(old.id), bal);
  const other = (await C('POST', '/api/register', { name: 'Doosra', password: 'abcd1234', birthYear: 1990 })).body;
  assert.strictEqual((await C('POST', '/api/google/link', { idToken: token(base({ sub: 'sub-P' })) }, other.token)).status, 409);
  ok('पुराना खाता Google से जुड़ा: वही खाता, नाम और गेम रुपये; वही Google खाता दूसरे में नहीं जुड़ता');

  assert.strictEqual((await C('POST', '/api/register', { name: 'BITS', password: 'abcd1234', birthYear: 1990 })).status, 403);
  assert.strictEqual((await C('POST', '/api/register', { name: 'Bits Official', password: 'abcd1234', birthYear: 1990 })).status, 403);
  assert.strictEqual((await C('POST', '/api/username/change', { name: 'Naya Naam' }, old.token)).status, 200);
  r = await C('POST', '/api/username/change', { name: 'Phir Naya' }, old.token); assert.strictEqual(r.status, 429); assert.ok(r.body.days >= 9);
  assert.strictEqual((await C('POST', '/api/username/change', { name: 'BITS Admin' }, other.token)).status, 403);
  assert.strictEqual((await C('POST', '/api/username/change', { name: 'Naya Naam' }, other.token)).status, 409);
  ok('आरक्षित नाम नामंज़ूर; नाम बदलना 10 दिन में एक बार; भरा हुआ नाम नहीं');

  await store.setSetting('shopOpen', '1');
  const buyer = (await C('POST', '/api/register', { name: 'Gaadiwala', password: 'abcd1234', birthYear: 1990 })).body;
  await store.adjustBalance(buyer.id, 5000);
  assert.strictEqual((await C('POST', '/api/race/create', { vehicle: 'car_sport' }, buyer.token)).status, 200);
  let st = await C('GET', '/api/race/state', null, buyer.token); assert.strictEqual(st.body.you.vehicle, 'bike_nimble');
  await C('POST', '/api/race/leave', {}, buyer.token);
  assert.strictEqual((await C('POST', '/api/shop/buy', { item: 'veh_car_sport' }, buyer.token)).status, 200);
  await C('POST', '/api/race/create', { vehicle: 'car_sport' }, buyer.token);
  st = await C('GET', '/api/race/state', null, buyer.token); assert.strictEqual(st.body.you.vehicle, 'car_sport');
  r = await C('GET', '/api/spend', null, buyer.token); assert.strictEqual(r.body.monthTotal, 1000); assert.strictEqual(r.body.items[0].item, 'veh_car_sport');
  ok('गाड़ी ख़रीदे बिना रेस में नहीं चलती; ख़रीदने पर चलती है; इस महीने का ख़र्च दिखता है');
  console.log('\nसारी Google और खाता जाँचें पास'); server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
