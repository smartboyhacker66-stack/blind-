'use strict';
process.env.ALLOW_LEGACY_REGISTER = '1';
const assert = require('assert');
const http = require('http');
const crypto = require('crypto');
const { createApp, makeCtl } = require('../server.js');
const { MemoryStore } = require('../store.js');
const { Hub } = require('../hub.js');
const { Race } = require('../race.js');
const { makeGoogleVerifier } = require('../google.js');

const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'k1', alg: 'RS256', use: 'sig' };
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
const CLIENT = 'cid.apps.googleusercontent.com';
function token(extra) {
  const h = b64({ alg: 'RS256', kid: 'k1', typ: 'JWT' });
  const p = b64({ iss: 'https://accounts.google.com', aud: CLIENT, exp: Math.floor(Date.now() / 1000) + 600, sub: 'sub-1', name: 'Monica Singh', email: 'monica@example.com', email_verified: true, ...extra });
  return `${h}.${p}.${crypto.sign('RSA-SHA256', Buffer.from(h + '.' + p), privateKey).toString('base64url')}`;
}
const sentMails = [];
const mailer = { enabled: true, welcome: async (to, n) => { sentMails.push(['welcome', to, n]); }, notice: async (to, n, t) => { sentMails.push(['notice', to, t]); }, firstPurchase: async (to, n, inv, item, price) => { sentMails.push(['first', to, inv, item, price]); } };
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const race = new Race();
const server = createApp(store, hub, { ctl, banned, race, mailer, googleOnly: true, adminToken: 'tok-123456', googleVerifier: makeGoogleVerifier({ clientId: CLIENT, fetchJwks: async () => [jwk] }) });
function call(port, method, path, body, tok, raw) {
  return new Promise((resolve, reject) => {
    const data = body ? JSON.stringify(body) : null;
    const req = http.request({ host: '127.0.0.1', port, method, path, headers: { 'Content-Type': 'application/json', ...(tok ? { Authorization: 'Bearer ' + tok } : {}), ...(data ? { 'Content-Length': Buffer.byteLength(data) } : {}) } }, (res) => {
      let b = ''; res.on('data', (c) => (b += c)); res.on('end', () => resolve({ status: res.statusCode, body: raw ? b : (b ? JSON.parse(b) : {}) }));
    });
    req.on('error', reject); if (data) req.write(data); req.end();
  });
}
let n = 0; const ok = (m) => console.log(`${++n} ठीक: ${m}`);
(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port; const C = (m, p, b, t, raw) => call(port, m, p, b, t, raw);
  await store.setSetting('shopOpen', '1');

  // सिर्फ़-Google मोड: नया रजिस्टर बंद, पासवर्ड रीसेट बंद
  assert.strictEqual((await C('POST', '/api/register', { name: 'Koi', password: 'abcd1234', birthYear: 1990 })).status, 410);
  assert.strictEqual((await C('POST', '/api/password/forgot', { username: 'koi' })).status, 410);
  let r = await C('POST', '/api/login/google', { idToken: token() });
  assert.strictEqual(r.status, 200); const me = r.body;
  assert.deepStrictEqual(sentMails[0].slice(0, 2), ['welcome', 'monica@example.com']);
  // Google वाला खाता पासवर्ड से नहीं खुलता
  assert.strictEqual((await C('POST', '/api/login', { id: me.id, password: 'abcd1234' })).status, 410);
  ok('सिर्फ़-Google मोड: नया रजिस्टर और पासवर्ड रीसेट बंद; Google खाता पासवर्ड से नहीं खुलता; स्वागत ईमेल गया');

  // पहली ख़रीद: इनवॉइस और पहली-ख़रीद ईमेल (सिर्फ़ एक बार)
  await store.adjustBalance(me.id, 5000);
  r = await C('POST', '/api/shop/buy', { item: 'veh_car_sport' }, me.token);
  assert.strictEqual(r.status, 200); assert.ok(/^BITS-INV-\d+-[0-9A-F]{6}$/.test(r.body.invoice));
  assert.strictEqual(sentMails.filter((m) => m[0] === 'first').length, 1);
  r = await C('POST', '/api/shop/buy', { item: 'veh_car_heavy' }, me.token);
  assert.strictEqual(r.status, 200); assert.strictEqual(sentMails.filter((m) => m[0] === 'first').length, 1);
  ok('ख़रीद पर इनवॉइस नंबर; "पहली ख़रीद" ईमेल सिर्फ़ एक बार');

  // एडमिन सूचना ईमेल
  await ctl.notifyEmail(me.id, 'नमस्ते सूचना');
  assert.deepStrictEqual(sentMails.at(-1), ['notice', 'monica@example.com', 'नमस्ते सूचना']);
  ok('एडमिन सूचना खिलाड़ी के ईमेल पर भी गई');

  // ईंधन: बिना ईंधन 6 लीटर मुफ़्त; गाड़ी चुनकर रेस, रेस के बाद बिल
  r = await C('POST', '/api/fuel/buy', { kind: 'standard', litres: 20 }, me.token); assert.strictEqual(r.status, 200);
  const buddy = (await C('POST', '/api/login/google', { idToken: token({ sub: 'sub-2', name: 'Dost', email: 'dost@example.com' }) })).body;
  r = await C('POST', '/api/race/create', { vehicle: 'car_heavy', max: 2, length: 500 }, me.token); assert.strictEqual(r.status, 200);
  let st = await C('GET', '/api/race/state', null, me.token); assert.strictEqual(st.body.you.vehicle, 'car_heavy'); assert.strictEqual(st.body.you.fuel, 26);
  const roomCode = r.body.code;
  r = await C('POST', '/api/race/join', { code: roomCode, vehicle: 'car_sport' }, buddy.token); assert.strictEqual(r.status, 200);
  assert.strictEqual((await C('GET', '/api/race/state', null, buddy.token)).body.you.vehicle, 'bike_nimble');   // ख़रीदी नहीं, इसलिए मुफ़्त वाली
  ok('गाड़ी का मालिकाना जाँच; ईंधन = ख़रीदा हुआ + 6 लीटर मुफ़्त');

  // वर्कशॉप: बिगड़े पुर्ज़े, पुर्ज़ा ख़रीद, मरम्मत, ROAD_READY
  await store.updateUser(me.id, { damaged: { car_heavy: ['tire_set', 'brake_pads'] } });
  r = await C('POST', '/api/race/create', { vehicle: 'car_heavy' }, me.token); assert.strictEqual(r.status, 409); assert.strictEqual(r.body.error, 'vehicle_damaged');
  r = await C('POST', '/api/workshop/repair', { vehicle: 'car_heavy' }, me.token); assert.strictEqual(r.status, 409); assert.deepStrictEqual(r.body.missing, ['tire_set', 'brake_pads']);
  await store.adjustBalance(me.id, 3000);
  assert.strictEqual((await C('POST', '/api/parts/buy', { part: 'tire_set' }, me.token)).status, 200);
  assert.strictEqual((await C('POST', '/api/parts/buy', { part: 'brake_pads' }, me.token)).status, 200);
  assert.strictEqual((await C('POST', '/api/parts/buy', { part: 'nitro_head' }, me.token)).status, 403);   // VIP के बिना नहीं
  r = await C('POST', '/api/workshop/repair', { vehicle: 'car_heavy' }, me.token);
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.status, 'ROAD_READY'); assert.deepStrictEqual(r.body.sounds, ['wrench_turning', 'hammer_strike', 'pneumatic_drill', 'engine_rev_success']);
  assert.ok(/^BITS-INV-/.test(r.body.invoice));
  assert.strictEqual((await C('POST', '/api/race/create', { vehicle: 'car_heavy' }, me.token)).status, 200);
  ok('वर्कशॉप: बिगड़ी गाड़ी रेस में नहीं; पुर्ज़े ख़रीदना; मरम्मत; ROAD_READY; VIP पुर्ज़े सिर्फ़ VIP को');

  // Google के बाद जन्म का साल: 13 से कम पर अभिभावक का नाम और सहमति ज़रूरी
  let nb = (await C('POST', '/api/login/google', { idToken: token({ sub: 'sub-9', name: 'Chhota', email: 'c@example.com' }) })).body;
  assert.strictEqual(nb.needBirthYear, true);
  assert.strictEqual((await C('POST', '/api/me/birthyear', { birthYear: 1500 }, nb.token)).status, 400);
  assert.strictEqual((await C('POST', '/api/me/birthyear', { birthYear: new Date().getFullYear() - 8 }, nb.token)).body.error, 'guardian_needed');
  r = await C('POST', '/api/me/birthyear', { birthYear: new Date().getFullYear() - 8, guardian: 'Ramesh' }, nb.token);
  assert.strictEqual(r.body.minor, true); assert.strictEqual(r.body.consent, 'none');
  assert.strictEqual((await C('GET', '/api/race/lobby', null, nb.token)).status, 403);
  nb = (await C('POST', '/api/login/google', { idToken: token({ sub: 'sub-10', name: 'Bada', email: 'b@example.com' }) })).body;
  r = await C('POST', '/api/me/birthyear', { birthYear: 1995 }, nb.token); assert.strictEqual(r.body.minor, false);
  assert.strictEqual((await C('POST', '/api/login/google', { idToken: token({ sub: 'sub-10', name: 'Bada', email: 'b@example.com' }) })).body.needBirthYear, false);
  ok('Google के बाद जन्म का साल: 13 से कम पर अभिभावक और सहमति; वयस्क पर दोबारा नहीं पूछा जाता');

  // एडमिन पेज
  r = await C('GET', '/admin', null, null, true); assert.strictEqual(r.status, 403);
  r = await C('GET', '/admin?token=galat', null, null, true); assert.strictEqual(r.status, 403);
  r = await C('GET', '/admin?token=tok-123456', null, null, true);
  assert.strictEqual(r.status, 200); assert.ok(r.body.includes('गाड़ियों की कीमत') && r.body.includes('Monica Singh') && !r.body.includes('abcd1234'));
  ok('एडमिन पेज: टोकन के बिना बंद; टोकन से कीमतें और खिलाड़ी सूची');

  console.log('\nसारी v6 जाँचें पास'); server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
