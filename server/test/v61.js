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
const { makeGoogleVerifier } = require('../google.js');

const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'k1', alg: 'RS256', use: 'sig' };
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
const CLIENT = 'cid.apps.googleusercontent.com';
function token(extra) {
  const h = b64({ alg: 'RS256', kid: 'k1', typ: 'JWT' });
  const p = b64({ iss: 'https://accounts.google.com', aud: CLIENT, exp: Math.floor(Date.now() / 1000) + 600, sub: 'sub-x', name: 'Monica Singh', email: 'm@example.com', email_verified: true, ...extra });
  return `${h}.${p}.${crypto.sign('RSA-SHA256', Buffer.from(h + '.' + p), privateKey).toString('base64url')}`;
}
const mails = [];
const mailer = {
  enabled: true,
  welcome: async (to, n, dev) => mails.push(['welcome', to, n, dev]),
  nameVerified: async (to, n, inv) => mails.push(['nameVerified', to, n, inv]),
  suspended: async (to, n, at, days, until, reason) => mails.push(['suspended', to, n, days, until, reason]),
  reactivated: async (to, n) => mails.push(['reactivated', to, n]),
  banned: async (to, n, reason) => mails.push(['banned', to, n, reason]),
  notice: async (to, n, t) => mails.push(['notice', to, t]),
  firstPurchase: async () => {},
};
let clock = 0;
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const race = new Race(() => clock);
const server = createApp(store, hub, { ctl, banned, race, mailer, legacyAuth: false, googleVerifier: makeGoogleVerifier({ clientId: CLIENT, fetchJwks: async () => [jwk] }) });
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
  const G = (sub, name, email, extra) => C('POST', '/api/login/google', { idToken: token({ sub, name, email, ...extra }), device: { model: 'Vivo T2x', android: '14' } });
  await store.setSetting('shopOpen', '1');
  const give = async (id, rupees, gems) => { await store.adjustBalance(id, -(await store.getBalance(id))); await store.adjustBalance(id, rupees); if (gems !== undefined) await store.updateUser(id, { gems }); };

  // 1) पुराना खाता एक बार Google से जुड़े; पुराना पासवर्ड हट जाए; रजिस्टर/लॉगिन बंद
  const pw = auth.hashPassword('abcd1234');
  await store.putUser({ id: auth.genId(), name: 'Purana', nameLower: 'purana', salt: pw.salt, hash: pw.hash, balance: 1234, wins: 3, losses: 0, birthYear: 1990, minor: false, consent: 'na', createdAt: Date.now() });
  const legacy = await store.getUserByName('purana');
  let r = await C('POST', '/api/register', { name: 'Koi', password: 'abcd1234', birthYear: 1990 }); assert.strictEqual(r.status, 410);
  assert.strictEqual((await C('POST', '/api/login', { id: legacy.id, password: 'abcd1234' })).status, 410);
  assert.strictEqual((await C('POST', '/api/legacy/claim', { username: 'purana', password: 'galat1234', idToken: token({ sub: 'sub-L', name: 'P', email: 'p@example.com' }) })).status, 401);
  r = await C('POST', '/api/legacy/claim', { username: 'Purana', password: 'abcd1234', idToken: token({ sub: 'sub-L', name: 'P', email: 'p@example.com' }) });
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.id, legacy.id); assert.strictEqual(r.body.name, 'Purana');
  const after = await store.getUser(legacy.id); assert.strictEqual(after.hash, ''); assert.strictEqual(after.balance, 1234); assert.strictEqual(after.email, 'p@example.com');
  assert.strictEqual((await C('POST', '/api/legacy/claim', { username: 'Purana', password: 'abcd1234', idToken: token({ sub: 'sub-L2' }) })).status, 401);
  assert.strictEqual((await G('sub-L', 'P', 'p@example.com')).body.id, legacy.id);
  ok('पुराना खाता एक बार Google से जुड़ा, पासवर्ड हमेशा के लिए हटा, डेटा वही; रजिस्टर और लॉगिन बंद');

  // 2) नाम सत्यापन 300; नाम बंद; नक़ल पर Anonymous
  const mon = (await G('sub-M', 'Monica Singh', 'monica@example.com')).body;
  assert.deepStrictEqual(mails.find((m) => m[0] === 'welcome' && m[2] === 'Monica Singh').slice(3), [{ model: 'Vivo T2x', android: '14' }]);
  await give(mon.id, 200);
  assert.strictEqual((await C('POST', '/api/name/verify', {}, mon.token)).status, 402);
  await give(mon.id, 1000);
  r = await C('POST', '/api/name/verify', {}, mon.token); assert.strictEqual(r.status, 200); assert.strictEqual(r.body.balance, 700);
  assert.ok(mails.some((m) => m[0] === 'nameVerified' && m[2] === 'Monica Singh'));
  assert.strictEqual((await C('POST', '/api/name/verify', {}, mon.token)).status, 409);
  assert.strictEqual((await C('POST', '/api/username/change', { name: 'Kuch Aur' }, mon.token)).status, 403);
  const dup = (await G('sub-D1', 'monica  singh', 'd1@example.com')).body; assert.strictEqual(dup.name, 'Anonymous');
  const dup2 = (await G('sub-D2', 'MONICA SINGH', 'd2@example.com')).body; assert.strictEqual(dup2.name, 'Anonymous2');
  assert.strictEqual((await C('POST', '/api/username/change', { name: 'Monica Singh' }, dup.token)).status, 409);
  ok('नाम सत्यापन 300 गेम रुपये; नाम हमेशा के लिए बंद; वही नाम लेकर आने वाले नए खिलाड़ी Anonymous बने');

  // 3) निलंबन (समय, कारण, पुनः सक्रिय) और स्थायी प्रतिबंध
  const vic = (await G('sub-V', 'Victim', 'v@example.com')).body;
  const sr = await ctl.suspend(vic.id, 2, 'Abusive chat');
  assert.deepStrictEqual(mails.at(-1).slice(0, 4), ['suspended', 'v@example.com', 'Victim', 2]); assert.strictEqual(mails.at(-1)[5], 'Abusive chat');
  assert.ok(Math.abs(mails.at(-1)[4] - sr.until) < 5);
  r = await G('sub-V', 'Victim', 'v@example.com'); assert.strictEqual(r.status, 403); assert.strictEqual(r.body.error, 'suspended'); assert.strictEqual(r.body.reason, 'Abusive chat');
  assert.strictEqual((await C('GET', '/api/me', null, vic.token)).status, 401);
  await store.updateUser(vic.id, { suspendedUntil: Date.now() - 1000 });
  r = await G('sub-V', 'Victim', 'v@example.com'); assert.strictEqual(r.status, 200);
  assert.ok(mails.some((m) => m[0] === 'reactivated' && m[1] === 'v@example.com'));
  await ctl.permaBan(vic.id, 'Cheating');
  assert.deepStrictEqual(mails.at(-1).slice(0, 4), ['banned', 'v@example.com', 'Victim', 'Cheating']);
  r = await G('sub-V', 'Victim', 'v@example.com'); assert.strictEqual(r.status, 403); assert.strictEqual(r.body.permanent, true);
  assert.strictEqual(await ctl.reactivate(vic.id), 'permanent');
  ok('निलंबन: ईमेल में समय, दिन, कारण; अपने-आप पुनः सक्रिय + ईमेल; स्थायी प्रतिबंध वापस नहीं होता');

  // 4) Gems, Golden Pass
  const buyer = (await G('sub-B', 'Kharidar', 'b@example.com')).body;
  await give(buyer.id, 1000, 0);
  r = await C('POST', '/api/gems/buy', { packs: 1 }, buyer.token); assert.strictEqual(r.body.gems, 100); assert.strictEqual(r.body.balance, 500);
  r = await C('POST', '/api/golden/buy', { months: 1 }, buyer.token); assert.strictEqual(r.body.balance, 470); assert.ok(r.body.goldenUntil > Date.now() + 29 * 86400000);
  r = await C('POST', '/api/golden/buy', { months: 5 }, buyer.token); assert.strictEqual(r.body.balance, 320); assert.ok(r.body.goldenUntil > Date.now() + 179 * 86400000);
  assert.strictEqual((await C('GET', '/api/me', null, buyer.token)).body.golden, true);
  ok('Gems पैक (100 के 500) और Golden Pass (1 माह 30, 5 माह 150)');

  // 5) BITS पेमेंट: PIN, 4 अंकों की आईडी, 50 Gems कर
  const a = (await G('sub-PA', 'Sender', 'a@example.com')).body; const b = (await G('sub-PB', 'Receiver', 'b2@example.com')).body;
  for (const u of [a, b]) await C('POST', '/api/me/birthyear', { birthYear: 1990 }, u.token);
  assert.strictEqual((await C('POST', '/api/pay/setpin', { pin: '1234' }, a.token)).status, 400);
  const sa = await C('POST', '/api/pay/setpin', { pin: '12345678' }, a.token); const sb = await C('POST', '/api/pay/setpin', { pin: '87654321' }, b.token);
  assert.ok(/^[0-9]{4}$/.test(sa.body.paymentId) && sa.body.paymentId !== sb.body.paymentId);
  await give(a.id, 1000, 100); await give(b.id, 0);
  r = await C('POST', '/api/pay/send', { toId: sb.body.paymentId, amount: 100, pin: '12345678' }, a.token); assert.strictEqual(r.body.taxGems, 0); assert.strictEqual(r.body.balance, 900);
  r = await C('POST', '/api/pay/send', { toId: sb.body.paymentId, amount: 101, pin: '12345678' }, a.token); assert.strictEqual(r.body.taxGems, 50); assert.strictEqual(r.body.balance, 799);
  assert.strictEqual((await store.getUser(a.id)).gems, 50); assert.strictEqual(await store.getBalance(b.id), 201);
  await store.updateUser(a.id, { gems: 10 });
  r = await C('POST', '/api/pay/send', { toId: sb.body.paymentId, amount: 500, pin: '12345678' }, a.token); assert.strictEqual(r.status, 402); assert.strictEqual(r.body.error, 'need_gems');
  assert.strictEqual(await store.getBalance(a.id), 799); assert.strictEqual(await store.getBalance(b.id), 201);
  assert.strictEqual((await C('POST', '/api/pay/send', { toId: '9999', amount: 5, pin: '12345678' }, a.token)).status, 404);
  for (let i = 0; i < 5; i++) assert.strictEqual((await C('POST', '/api/pay/send', { toId: sb.body.paymentId, amount: 5, pin: '00000000' }, a.token)).status, 401);
  assert.strictEqual((await C('POST', '/api/pay/send', { toId: sb.body.paymentId, amount: 5, pin: '12345678' }, a.token)).status, 429);
  ok('BITS पेमेंट: 8 अंक का PIN, 4 अंकों की आईडी, 100 से ऊपर पर 50 Gems कर, Gems कम हों तो रद्द, 5 ग़लत PIN पर ताला');

  // 6) दुर्घटना पैच: Gems से ख़रीद; Free खिलाड़ी पर चले; Golden पर नहीं
  const p1 = (await G('sub-R1', 'Prankster', 'r1@example.com')).body; const p2 = (await G('sub-R2', 'Victim Free', 'r2@example.com')).body; const p3 = (await G('sub-R3', 'Gold Rider', 'r3@example.com')).body;
  await give(p1.id, 0, 100); await C('POST', '/api/patch/buy', { qty: 2 }, p1.token);
  assert.strictEqual((await C('GET', '/api/me', null, p1.token)).body.patches, 2);
  await store.updateUser(p3.id, { goldenUntil: Date.now() + 86400000 });
  const room = (await C('POST', '/api/race/create', { max: 3, length: 3000 }, p1.token)).body.code;
  await C('POST', '/api/race/join', { code: room }, p2.token); await C('POST', '/api/race/join', { code: room }, p3.token);
  clock = 1000; await C('GET', '/api/race/state', null, p1.token);
  clock = 7000; await C('GET', '/api/race/state', null, p1.token);
  for (const t of [p1, p2, p3]) await C('POST', '/api/race/input', { gas: true }, t.token);
  r = await C('POST', '/api/race/patch', { target: 'Gold Rider' }, p1.token); assert.strictEqual(r.status, 403); assert.strictEqual(r.body.error, 'immune');
  assert.strictEqual((await C('GET', '/api/me', null, p1.token)).body.patches, 2);
  assert.strictEqual((await C('POST', '/api/race/patch', { target: 'Nobody' }, p1.token)).status, 404);
  r = await C('POST', '/api/race/patch', { target: 'Victim Free' }, p1.token); assert.strictEqual(r.status, 200);
  assert.strictEqual((await C('GET', '/api/me', null, p1.token)).body.patches, 1);
  clock = 9000; let st = (await C('GET', '/api/race/state', null, p3.token)).body; assert.ok(!st.events.some((e) => e.type === 'accident'));
  clock = 12000; st = (await C('GET', '/api/race/state', null, p3.token)).body;
  assert.strictEqual(st.events.filter((e) => e.type === 'accident').length, 2);
  assert.strictEqual((await C('GET', '/api/race/state', null, p1.token)).body.you.crashed, true);
  assert.strictEqual((await C('GET', '/api/race/state', null, p2.token)).body.you.crashed, true);
  assert.strictEqual(st.you.crashed, false);
  assert.strictEqual((await C('POST', '/api/race/patch', { target: 'Gold Rider' }, p2.token)).status, 403);
  ok('दुर्घटना पैच: Gems से ख़रीद; Golden खिलाड़ी सुरक्षित; Free पर चलाने पर कुछ देर बाद दोनों बाइकें टकराकर गिरीं');

  console.log('\nसारी v6.1 जाँचें पास'); server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
