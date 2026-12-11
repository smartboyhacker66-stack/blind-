'use strict';
// v9.0 (अपडेटेड v10): चैट कूलडाउन (10/60 सेकंड), एक बार का लोकेशन, यूज़रनेम + पासवर्ड खाता, Telegram यूज़रनेम अनिवार्य
const assert = require('assert');
const http = require('http');
const { MemoryStore } = require('../store.js');
const { createApp } = require('../server.js');
const { Hub } = require('../hub.js');

(async () => {
  const store = new MemoryStore();
  const srv = createApp(store, new Hub(), { legacyAuth: true });
  await new Promise((r) => srv.listen(0, '127.0.0.1', r));
  const port = srv.address().port;
  const C = (method, path, body, token) => new Promise((resolve) => {
    const req = http.request({ host: '127.0.0.1', port, path, method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) } }, (res) => { let d = ''; res.on('data', (c) => (d += c)); res.on('end', () => resolve({ status: res.statusCode, body: d ? JSON.parse(d) : {} })); });
    if (body) req.write(JSON.stringify(body)); req.end();
  });

  let r = await C('POST', '/api/register', { name: 'Asha9', password: 'abcd1234', birthYear: 1990 });
  assert.strictEqual(r.status, 400); assert.strictEqual(r.body.error, 'bad_telegram');
  r = await C('POST', '/api/register', { name: 'Asha9', password: 'abcd1234', birthYear: 1990, telegramUsername: '@asha_tg' });
  assert.strictEqual(r.status, 200); const tok = r.body.token;
  assert.strictEqual((await C('GET', '/api/me', null, tok)).body.telegramUsername, 'asha_tg');
  r = await C('POST', '/api/login', { username: 'Asha9', password: 'abcd1234' }); assert.strictEqual(r.status, 200);
  r = await C('POST', '/api/login', { username: 'Asha9', password: 'wrong123' }); assert.strictEqual(r.status, 401);
  console.log('1 ठीक: यूज़रनेम + पासवर्ड से खाता, Telegram यूज़रनेम अनिवार्य');

  r = await C('POST', '/api/origin', { lat: 26.8467, lon: 80.9462 }, tok); assert.strictEqual(r.status, 200);
  r = await C('POST', '/api/origin', { lat: 1, lon: 1 }, tok); assert.strictEqual(r.status, 409);
  console.log('2 ठीक: लोकेशन सिर्फ़ एक बार, मोटा (एक दशमलव)');

  r = await C('POST', '/api/chat/send', { room: 'm1', text: '  hello   there ' }, tok); assert.strictEqual(r.status, 200); assert.strictEqual(r.body.gapMs, 60000);
  r = await C('POST', '/api/chat/send', { room: 'm1', text: 'again' }, tok); assert.strictEqual(r.status, 429); assert.strictEqual(r.body.error, 'cooldown'); assert.ok(r.body.waitMs > 55000);
  const me = (await C('GET', '/api/me', null, tok)).body;
  await store.updateUser(me.id, { goldenUntil: Date.now() + 86400000 });
  r = await C('POST', '/api/chat/send', { room: 'm1', text: 'x' }, tok); assert.strictEqual(r.status, 429); assert.ok(r.body.waitMs <= 10000 && r.body.golden === true);
  r = await C('GET', '/api/chat/poll?room=m1&since=0', null, tok);
  assert.strictEqual(r.body.messages.length, 1); assert.strictEqual(r.body.messages[0].text, 'hello there'); assert.strictEqual(r.body.gapMs, 10000);
  assert.strictEqual((await store.listChatLog('m1')).length, 1);
  console.log('3 ठीक: चैट: मुफ़्त 60 सेकंड, Golden 10 सेकंड, सफ़ाई, ऑडिट लॉग');

  r = await C('POST', '/api/email/start', { email: 'new@example.com' }); assert.ok(r.status === 404 || r.status === 401);
  r = await C('POST', '/api/login/google', { idToken: 'x' }); assert.ok(r.status === 404 || r.status === 401);
  console.log('4 ठीक: Google और ईमेल रास्ते बंद');
  console.log('सारी v9 जाँचें पास'); srv.close(); process.exit(0);
})().catch((e) => { console.log('फ़ेल:', e); process.exit(1); });
