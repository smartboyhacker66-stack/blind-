'use strict';
// Firebase 'Sign in with Google': सर्वर पर Firebase ID token की जाँच और लॉगिन.
const assert = require('assert');
const http = require('http');
const crypto = require('crypto');
const { createApp, makeCtl } = require('../server.js');
const { MemoryStore } = require('../store.js');
const { Hub } = require('../hub.js');
const { makeFirebaseVerifier, firebaseProjectId } = require('../google.js');

const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'fk1', alg: 'RS256', use: 'sig' };
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
function token(claims, key = privateKey, kid = 'fk1') {
  const h = b64({ alg: 'RS256', kid, typ: 'JWT' }); const p = b64(claims);
  return `${h}.${p}.${crypto.sign('RSA-SHA256', Buffer.from(h + '.' + p), key).toString('base64url')}`;
}
const PROJECT = 'blind-test-project';
const nowS = () => Math.floor(Date.now() / 1000);
const fb = (googleSub, extra = {}) => ({ iss: 'https://securetoken.google.com/' + PROJECT, aud: PROJECT, iat: nowS() - 5, auth_time: nowS() - 5, exp: nowS() + 3000, sub: 'uid-' + googleSub, name: 'Asha Rao', email: 'asha@gmail.com', email_verified: true, firebase: { identities: { 'google.com': [googleSub], email: ['asha@gmail.com'] }, sign_in_provider: 'google.com' }, ...extra });

let fetches = 0;
const verify = makeFirebaseVerifier({ projectId: PROJECT, fetchJwks: async () => { fetches++; return [jwk]; } });
const store = new MemoryStore(); const hub = new Hub(); const banned = new Set(); const ctl = makeCtl(store, banned, hub);
const server = createApp(store, hub, { ctl, banned, googleVerifier: verify });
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
  const g = await verify(token(fb('G-1')));
  assert.ok(g); assert.strictEqual(g.sub, 'G-1'); assert.strictEqual(g.email, 'asha@gmail.com'); assert.strictEqual(g.emailVerified, true);
  assert.strictEqual(await verify(token(fb('G-1', { aud: 'dusra-project' }))), null);
  assert.strictEqual(await verify(token(fb('G-1', { iss: 'https://securetoken.google.com/dusra' }))), null);
  assert.strictEqual(await verify(token(fb('G-1', { exp: 1 }))), null);
  assert.strictEqual(await verify(token(fb('G-1', { iat: nowS() + 99999 }))), null);
  assert.strictEqual(await verify(token(fb('G-1', { firebase: { identities: { email: ['a@b.c'] }, sign_in_provider: 'password' } }))), null);
  assert.strictEqual(await verify(token(fb('G-1'), crypto.generateKeyPairSync('rsa', { modulusLength: 2048 }).privateKey)), null);
  assert.strictEqual(await verify(token(fb('G-1'), privateKey, 'anjaan')), null);
  assert.strictEqual(await verify('abc.def'), null);
  assert.strictEqual(await makeFirebaseVerifier({ projectId: '', fetchJwks: async () => [jwk] })(token(fb('G-1'))), null);
  assert.ok(fetches <= 3, 'चाबियाँ बार-बार नहीं लानी चाहिए');
  assert.strictEqual(firebaseProjectId({ FIREBASE_PROJECT_ID: ' abc ' }), 'abc');
  assert.strictEqual(firebaseProjectId({ FIREBASE_KEY: JSON.stringify({ project_id: 'from-key' }) }), 'from-key');
  ok('Firebase token की जाँच: सही चला; ग़लत project, issuer, पुराना या भविष्य का समय, गैर-Google provider, ग़लत या अनजान चाबी नामंज़ूर; project आईडी FIREBASE_KEY से मिलती है');

  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port; const C = (m, p, b, t) => call(port, m, p, b, t);
  let r = await C('POST', '/api/login/google', { idToken: token(fb('G-1')), device: { model: 'Vivo', android: '14' } });
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.name, 'Asha Rao'); assert.ok(r.body.token); assert.strictEqual(r.body.needBirthYear, true);
  const rec = await store.getUser(r.body.id);
  assert.strictEqual(rec.email, 'asha@gmail.com'); assert.ok(!JSON.stringify(rec).includes('G-1')); assert.strictEqual(rec.googleKey.length, 64);
  assert.strictEqual((await C('POST', '/api/login/google', { idToken: token(fb('G-1')) })).body.id, r.body.id);
  assert.strictEqual((await C('POST', '/api/login/google', { idToken: 'nakli' })).status, 401);
  assert.strictEqual((await C('GET', '/api/me', null, r.body.token)).status, 200);
  ok('Firebase से नया खाता और दोबारा लॉगिन: वही खाता, सत्र का टोकन काम करता है, नक़ली token 401');

  // ईमेल-कोड वाला पुराना खाता: उसी सत्यापित ईमेल से Google लॉगिन पर वही खाता, नाम और गेम रुपये
  const emailKey = crypto.createHash('sha256').update('bh-google:email:old@gmail.com').digest('hex');
  await store.putUser({ id: 'OLDMAILUSER00001', name: 'oldmail', nameLower: 'oldmail', googleKey: emailKey, createdAt: 1, wins: 3, losses: 1, balance: 4321, birthYear: 1990, minor: false, guardian: '', consent: 'na', official: false, nameChangedAt: 0, email: 'old@gmail.com', loginType: 'email', nameVerified: false, nameSquash: '' });
  r = await C('POST', '/api/login/google', { idToken: token(fb('G-2', { email: 'old@gmail.com', name: 'Koi Aur' })) });
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.id, 'OLDMAILUSER00001'); assert.strictEqual(r.body.name, 'oldmail'); assert.strictEqual(await store.getBalance('OLDMAILUSER00001'), 4321);
  assert.strictEqual((await C('POST', '/api/login/google', { idToken: token(fb('G-2', { email: 'old@gmail.com' })) })).body.id, 'OLDMAILUSER00001');
  // असत्यापित ईमेल से यह खाता नहीं मिलता
  await store.putUser({ id: 'OLDMAILUSER00002', name: 'oldmail2', nameLower: 'oldmail2', googleKey: crypto.createHash('sha256').update('bh-google:email:two@gmail.com').digest('hex'), createdAt: 1, wins: 0, losses: 0, balance: 99, birthYear: 1990, minor: false, guardian: '', consent: 'na', official: false, nameChangedAt: 0, email: 'two@gmail.com', loginType: 'email', nameVerified: false, nameSquash: '' });
  r = await C('POST', '/api/login/google', { idToken: token(fb('G-3', { email: 'two@gmail.com', email_verified: false })) });
  assert.notStrictEqual(r.body.id, 'OLDMAILUSER00002');
  ok('ईमेल-कोड वाले पुराने खाते Google से उसी सत्यापित ईमेल पर जुड़ते हैं; असत्यापित ईमेल से नहीं');

  r = await C('POST', '/api/login/google', { idToken: token(fb('G-OFF', { email: 'bits.headquarter505@gmail.com', name: 'Koi' })) });
  assert.strictEqual(r.body.name, 'Blind Indian Tech Support'); assert.strictEqual(r.body.verified, true);
  ok('आधिकारिक ईमेल पर verified निशान Firebase लॉगिन में भी');

  // ईमेल-कोड रास्ते हटा दिए गए
  assert.ok([401, 404].includes((await C('POST', '/api/email/start', { email: 'a@b.com' })).status));
  assert.ok([401, 404].includes((await C('POST', '/api/email/verify', { email: 'a@b.com', code: '123456' })).status));
  ok('पुराने ईमेल-कोड रास्ते (/api/email/start, /verify) हट गए');
  console.log('Firebase Google लॉगिन की सारी जाँचें पास'); server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
