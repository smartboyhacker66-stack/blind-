'use strict';
process.env.ALLOW_LEGACY_REGISTER = '1';
const assert = require('assert');
const http = require('http');
const { createApp } = require('../server.js');
const { MemoryStore, MAX_NOTIFS } = require('../store.js');
const { Hub } = require('../hub.js');
const { createAdmin } = require('../admin.js');
const auth = require('../auth.js');

const TOKEN = '123456789:AAFakeTokenForTestingXYZ123';
const store = new MemoryStore();
const hub = new Hub();
const banned = new Set();
const sent = [];
const deleted = [];
const PW = 'api77u7y';
const passHash = (() => { const h = auth.hashPassword(PW); return `${h.salt}:${h.hash}`; })();
const ctl = { async setBanned(id, on) { await store.updateUser(id, { banned: on }); if (on) { banned.add(id); hub.leave({ id }); } else banned.delete(id); } };
const admin = createAdmin({ store, hub, token: TOKEN, ctl, passHash, del: async (chat, id) => { deleted.push(`${chat}:${id}`); }, send: async (chat, text, extra) => { sent.push({ chat: String(chat), text, extra }); return true; } });
const server = createApp(store, hub, { legacyAuth: true, admin, banned });

function call(port, method, path, body, token, headers = {}) {
  return new Promise((resolve, reject) => {
    const data = body ? JSON.stringify(body) : null;
    const req = http.request({ host: '127.0.0.1', port, method, path, headers: {
      'Content-Type': 'application/json', ...headers,
      ...(token ? { Authorization: 'Bearer ' + token } : {}),
      ...(data ? { 'Content-Length': Buffer.byteLength(data) } : {}),
    } }, (res) => {
      let b = ''; res.on('data', (c) => b += c);
      res.on('end', () => resolve({ status: res.statusCode, body: b ? JSON.parse(b) : {} }));
    });
    req.on('error', reject);
    if (data) req.write(data);
    req.end();
  });
}
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  const hook = `/tg/${admin.secret}`;
  const hdr = { 'x-telegram-bot-api-secret-token': admin.secret };
  const tg = async (chat, text) => { sent.length = 0; const r = await call(port, 'POST', hook, { message: { chat: { id: chat }, text, message_id: 42 } }, null, hdr); assert.strictEqual(r.status, 200); await wait(30); return sent.slice(); };
  const cb = async (chat, data) => { sent.length = 0; await call(port, 'POST', hook, { callback_query: { data, message: { chat: { id: chat } } } }, null, hdr); await wait(30); return sent.slice(); };
  let n = 0; const ok = (m) => console.log(`${++n} ठीक: ${m}`);

  // webhook सुरक्षा
  assert.strictEqual((await call(port, 'POST', hook, { message: { chat: { id: 1 }, text: '/start' } })).status, 403);
  assert.strictEqual((await call(port, 'POST', '/tg/wrongsecret', { message: {} }, null, hdr)).status, 401);
  ok('webhook बिना सही गुप्त शब्द के नहीं चलता');

  // एडमिन का ताला: पासवर्ड वाला तरीक़ा
  let r = await tg(555, '/start');
  assert.ok(r[0].text.includes('पासवर्ड'));
  r = await tg(555, 'wrongpw1');
  assert.ok(r[0].text.includes('ग़लत'));
  assert.ok(deleted.includes('555:42'), 'पासवर्ड वाला संदेश चैट से हटना चाहिए');
  assert.strictEqual(await store.getSetting('adminChatId'), null);
  // बिना /start के सही पासवर्ड भेजने वाला एडमिन नहीं बनता
  r = await tg(888, PW); assert.strictEqual(r.length, 0);
  assert.strictEqual(await store.getSetting('adminChatId'), null);
  r = await tg(555, PW);
  assert.ok(r[0].text.includes('एडमिन बन गए'));
  assert.strictEqual(await store.getSetting('adminChatId'), '555');
  // पासवर्ड कहीं सादे रूप में सेव नहीं हुआ
  assert.ok(!JSON.stringify([...store.settings.entries()]).includes(PW));
  // दूसरा व्यक्ति सही पासवर्ड जानकर भी नहीं खोल सकता
  r = await tg(999, '/start'); assert.strictEqual(r.length, 0);
  r = await tg(999, PW); assert.strictEqual(r.length, 0);
  r = await tg(999, '/stats'); assert.strictEqual(r.length, 0);
  r = await tg(999, '/notify हैकर का संदेश'); assert.strictEqual(r.length, 0);
  assert.strictEqual((await store.listNotifications()).length, 0);
  assert.strictEqual(await store.getSetting('adminChatId'), '555');
  ok('पासवर्ड हैश से जाँचा गया; जो पहले सही भेजे वही एडमिन बना और ताले में गया; बाक़ी सबके संदेश अनदेखे; पासवर्ड वाला संदेश चैट से हटा');

  // ग़लत कोशिशों पर रोक
  r = await tg(555, '/release');
  assert.strictEqual(await store.getSetting('adminChatId'), null);
  await tg(600, '/start');
  for (let i = 0; i < 5; i++) { r = await tg(600, 'bad' + i); assert.ok(r[0].text.includes('ग़लत')); }
  r = await tg(600, PW);
  assert.ok(r[0].text.includes('बहुत ग़लत'));
  assert.strictEqual(await store.getSetting('adminChatId'), null);
  ok('5 ग़लत कोशिशों के बाद सही पासवर्ड भी कुछ देर नहीं चलता');
  // लॉग वाला लिंक भी चलता है
  r = await tg(555, '/start ' + admin.claimCode);
  assert.ok(r[0].text.includes('एडमिन बन गए'));
  assert.strictEqual(await store.getSetting('adminChatId'), '555');
  ok('लॉग वाले लिंक का कोड भी काम करता है');

  // सूचनाएँ
  r = await tg(555, '/notify');
  assert.ok(r[0].text.includes('ऐसे लिखिए'));
  r = await tg(555, '/notify नया संस्करण आ गया है');
  assert.ok(r[0].text.includes('सूचना भेज दी'));
  let pub = await call(port, 'GET', '/api/notifications');
  assert.strictEqual(pub.status, 200); assert.strictEqual(pub.body.notifications[0].text, 'नया संस्करण आ गया है');
  ok('एडमिन की सूचना बिना लॉगिन के (मेहमान को भी) ऐप के रास्ते से दिखी');
  for (let i = 0; i < MAX_NOTIFS + 20; i++) await store.addNotification('भरती ' + i);
  assert.strictEqual((await store.listNotifications()).length, MAX_NOTIFS);
  assert.strictEqual((await store.listNotifications())[0].text, 'भरती ' + (MAX_NOTIFS + 19));
  ok('सूचनाएँ 100 पर रुकती हैं, सबसे नई रहती हैं, पुरानी अपने आप हटती हैं');

  // मिटाने की पुष्टि
  r = await tg(555, '/clearnotifs');
  assert.ok(r[0].extra && r[0].extra.reply_markup.inline_keyboard[0].length === 2);
  r = await cb(999, 'clear_yes'); assert.strictEqual(r.length, 0);
  assert.strictEqual((await store.listNotifications()).length, MAX_NOTIFS);
  r = await cb(555, 'clear_no'); assert.ok(r[0].text.includes('कुछ नहीं मिटाया'));
  assert.strictEqual((await store.listNotifications()).length, MAX_NOTIFS);
  r = await cb(555, 'clear_yes'); assert.ok(r[0].text.includes(`${MAX_NOTIFS} सूचनाएँ मिटा`));
  assert.strictEqual((await store.listNotifications()).length, 0);
  ok('मिटाना पुष्टि पर ही होता है और दूसरे के बटन दबाने से नहीं');

  // खाते, लेवल, रोक
  const A = (await call(port, 'POST', '/api/register', { name: 'Aditya', password: 'abcd1234', telegramUsername: 'tg_test_user' })).body;
  await wait(30);
  assert.ok(sent.some((m) => m.chat === '555' && m.text.includes('Aditya')));
  ok('नया खाता बनते ही एडमिन को टेलीग्राम पर सूचना गई');
  assert.strictEqual((await call(port, 'GET', '/api/me', null, A.token)).body.level, 1);
  await store.updateUser(A.id, { wins: 8 });
  assert.strictEqual((await call(port, 'GET', '/api/me', null, A.token)).body.level, 1);
  await store.updateUser(A.id, { wins: 9 });
  assert.strictEqual((await call(port, 'GET', '/api/me', null, A.token)).body.level, 2);
  await store.updateUser(A.id, { wins: 26 });
  assert.strictEqual((await call(port, 'GET', '/api/me', null, A.token)).body.level, 3);
  await store.updateUser(A.id, { wins: 27 });
  assert.strictEqual((await call(port, 'GET', '/api/me', null, A.token)).body.level, 4);
  const lg = await call(port, 'POST', '/api/login', { id: A.id, password: 'abcd1234' });
  assert.strictEqual(lg.body.level, 4);
  ok('लेवल: 0-8 जीत = 1, 9-17 = 2, 18-26 = 3, 27 = 4; लॉगिन और /me दोनों में आता है');

  r = await tg(555, '/stats');
  assert.ok(r[0].text.includes('कुल खाते: 1'));
  await call(port, 'POST', '/api/rooms', { type: 'public' }, A.token);
  r = await tg(555, '/stats'); assert.ok(r[0].text.includes('खुले कमरे: 1'));
  ok('/stats में खाते और खुले कमरे सही गिने गए');

  r = await tg(555, '/ban ' + A.id);
  assert.ok(r[0].text.includes('रोक दिया'));
  assert.strictEqual((await call(port, 'GET', '/api/me', null, A.token)).status, 401);
  assert.strictEqual((await call(port, 'POST', '/api/login', { id: A.id, password: 'abcd1234' })).status, 403);
  assert.strictEqual(hub.rooms.size, 0);
  r = await tg(555, '/unban ' + A.id); assert.ok(r[0].text.includes('वापस खोल'));
  assert.strictEqual((await call(port, 'POST', '/api/login', { id: A.id, password: 'abcd1234' })).status, 200);
  r = await tg(555, '/ban abc'); assert.ok(r[0].text.includes('नहीं मिला'));
  ok('रोकने पर टोकन और लॉगिन बंद, कमरा हट गया; वापस खोलने पर सब चालू');

  // ताला खोलना
  // बैलेंस: खाते में शुरू का 20000, एडमिन के आदेश और बटन
  assert.strictEqual((await call(port, 'GET', '/api/balance', null, A.token)).body.balance, 20000);
  r = await tg(555, 'Allot Money'); assert.ok(r[0].text.includes('आईडी रकम'));
  r = await tg(555, `${A.id} 500`); assert.ok(r[0].text.includes('520' ) === false && r[0].text.includes('20500'));
  assert.strictEqual((await call(port, 'GET', '/api/balance', null, A.token)).body.balance, 20500);
  r = await tg(555, `/allot ${A.id} 1500`); assert.ok(r[0].text.includes('22000'));
  r = await tg(555, `/allot ${A.id} -5`); assert.ok(r[0].text.includes('रकम'));
  r = await tg(555, '/allot zzzz 5'); assert.ok(r[0].text.includes('आईडी'));
  assert.strictEqual((await call(port, 'POST', '/api/balance/apply', { kind: 'fine', amount: 8000 }, A.token)).body.balance, 14000);
  assert.strictEqual((await call(port, 'POST', '/api/balance/apply', { kind: 'fine', amount: 999999 }, A.token)).status, 400);
  assert.strictEqual((await call(port, 'POST', '/api/balance/apply', { kind: 'reward', amount: 1000 }, A.token)).body.balance, 15000);
  assert.strictEqual((await call(port, 'POST', '/api/balance/apply', { kind: 'reward', amount: 1000 }, A.token)).status, 429);
  r = await tg(555, 'Reset Balance'); r = await tg(555, A.id); assert.ok(r[0].text.includes('20000'));
  r = await tg(555, `/resetbalance ${A.id} 0`); assert.ok(r[0].text.includes('बैलेंस: 0') || r[0].text.includes('नया बैलेंस: 0'));
  assert.strictEqual((await call(port, 'GET', '/api/me', null, A.token)).body.balance, 0);
  ok('बैलेंस: allot, reset, बटन, खेल का जुर्माना/इनाम और सीमाएँ ठीक');

  r = await tg(555, '/release'); assert.ok(r[0].text.includes('ताला खुल'));
  r = await tg(555, '/stats'); assert.strictEqual(r.length, 0);
  r = await tg(777, '/start ' + admin.claimCode); assert.ok(r[0].text.includes('एडमिन बन गए'));
  ok('/release से ताला खुला और नया एडमिन बना');

  console.log('\nसारी एडमिन जाँचें पास');
  server.close(); process.exit(0);
})().catch((e) => { console.error('फ़ेल:', e); process.exit(1); });
