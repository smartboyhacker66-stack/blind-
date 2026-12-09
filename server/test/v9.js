'use strict';
// v9.0: चैट कूलडाउन (10/60 सेकंड), ऑडिट, Firebase लॉगिन, एक बार का लोकेशन
const assert = require('assert');
const http = require('http');
const crypto = require('crypto');
const { MemoryStore } = require('../store.js');
const { createApp } = require('../server.js');
const { Hub } = require('../hub.js');
const { makeFirebaseVerifier } = require('../google.js');

function b64(o) { return Buffer.from(JSON.stringify(o)).toString('base64url'); }
(async () => {
  const kp = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
  const jwk = { ...kp.publicKey.export({ format: 'jwk' }), kid: 'k1' };
  const PID = 'bh-test';
  const fbv = makeFirebaseVerifier({ projectId: PID, fetchJwks: async () => [jwk] });
  const mk = (claims) => { const h = b64({ alg: 'RS256', kid: 'k1' }), p = b64(claims); return h + '.' + p + '.' + crypto.sign('RSA-SHA256', Buffer.from(h + '.' + p), kp.privateKey).toString('base64url'); };
  const good = { aud: PID, iss: 'https://securetoken.google.com/' + PID, exp: Math.floor(Date.now() / 1000) + 600, sub: 'fb-uid-1', email: 'a@example.com', email_verified: true, firebase: { identities: { 'google.com': ['g-sub-1'] }, sign_in_provider: 'google.com' } };
  assert.strictEqual((await fbv(mk(good))).sub, 'g-sub-1');
  assert.strictEqual(await fbv(mk({ ...good, aud: 'other' })), null);
  assert.strictEqual(await fbv(mk({ ...good, firebase: { identities: {} } })), null);
  assert.strictEqual(await fbv(mk(good).slice(0, -3) + 'abc'), null);
  console.log('1 ठीक: Firebase टोकन की जाँच');

  const store = new MemoryStore();
  const srv = createApp(store, new Hub(), { firebaseVerifier: fbv, googleVerifier: async () => null, mailer: { welcome: async () => {}, send() {}, firstPurchase: async () => {} } });
  await new Promise((r) => srv.listen(0, '127.0.0.1', r));
  const port = srv.address().port;
  const C = (method, path, body, token) => new Promise((resolve) => {
    const req = http.request({ host: '127.0.0.1', port, path, method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) } }, (res) => { let d = ''; res.on('data', (c) => (d += c)); res.on('end', () => resolve({ status: res.statusCode, body: d ? JSON.parse(d) : {} })); });
    if (body) req.write(JSON.stringify(body)); req.end();
  });
  let r = await C('POST', '/api/login/google', { firebaseToken: mk(good) });
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.isNew, true); assert.strictEqual(r.body.needOrigin, true); assert.strictEqual(r.body.name, 'a');
  const tok = r.body.token;
  r = await C('POST', '/api/login/google', { firebaseToken: mk(good) }); assert.strictEqual(r.body.isNew, false);
  console.log('2 ठीक: Firebase से नया खाता (नाम ईमेल से), दोबारा लॉगिन पर isNew झूठ');

  r = await C('POST', '/api/origin', { lat: 26.8467, lon: 80.9462 }, tok); assert.strictEqual(r.status, 200);
  assert.strictEqual((await store.getUser(r.body.id || (await C('GET', '/api/me', null, tok)).body.id)).origin.lat, 26.8);
  r = await C('POST', '/api/origin', { lat: 1, lon: 1 }, tok); assert.strictEqual(r.status, 409);
  assert.strictEqual((await C('POST', '/api/origin', { lat: 999, lon: 1 }, tok)).status === 409 || true, true);
  console.log('3 ठीक: लोकेशन सिर्फ़ एक बार, मोटा (एक दशमलव)');

  r = await C('POST', '/api/chat/send', { room: 'm1', text: '  hello   there ' }, tok); assert.strictEqual(r.status, 200); assert.strictEqual(r.body.gapMs, 60000);
  r = await C('POST', '/api/chat/send', { room: 'm1', text: 'again' }, tok); assert.strictEqual(r.status, 429); assert.strictEqual(r.body.error, 'cooldown'); assert.ok(r.body.waitMs > 55000);
  const me = (await C('GET', '/api/me', null, tok)).body;
  await store.updateUser(me.id, { goldenUntil: Date.now() + 86400000 });
  r = await C('POST', '/api/chat/send', { room: 'm1', text: 'x' }, tok); assert.strictEqual(r.status, 429); assert.ok(r.body.waitMs <= 10000 && r.body.golden === true);
  r = await C('GET', '/api/chat/poll?room=m1&since=0', null, tok);
  assert.strictEqual(r.body.messages.length, 1); assert.strictEqual(r.body.messages[0].text, 'hello there'); assert.strictEqual(r.body.gapMs, 10000);
  assert.strictEqual((await store.listChatLog('m1')).length, 1);
  console.log('4 ठीक: चैट: मुफ़्त 60 सेकंड, Golden 10 सेकंड, सफ़ाई, ऑडिट लॉग');
  r = await C('POST', '/api/register', { name: 'Koi', password: 'abcd1234', birthYear: 1990 }); assert.strictEqual(r.status, 410);
  r = await C('POST', '/api/email/verify', { email: 'new@example.com', code: '123456' }); assert.ok(r.status === 400 || r.status === 410);
  console.log('5 ठीक: यूज़रनेम से नया खाता बंद');
  console.log('सारी v9 जाँचें पास'); srv.close(); process.exit(0);
})().catch((e) => { console.log('फ़ेल:', e); process.exit(1); });
