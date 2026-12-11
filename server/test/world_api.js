'use strict';
// The World of Glory के HTTP रास्ते: 3 खिलाड़ी लॉगिन, कमरा, शुरू, कार्रवाई, स्थिति और सिर्फ़ अपनी घटनाएँ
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
  const C = (method, path, body, token) => new Promise((resolve, reject) => {
    const data = body ? JSON.stringify(body) : null;
    const req = http.request({ host: '127.0.0.1', port, path, method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(data ? { 'Content-Length': Buffer.byteLength(data) } : {}) } }, (res) => {
      let d = ''; res.on('data', (c) => (d += c)); res.on('end', () => resolve({ status: res.statusCode, body: d ? JSON.parse(d) : {} }));
    });
    req.on('error', reject); if (data) req.write(data); req.end();
  });
  const mk = async (name) => {
    const r = await C('POST', '/api/register', { name, password: 'abcd1234', birthYear: 1990, telegramUsername: 'tg_' + name.toLowerCase() + '1' });
    assert.strictEqual(r.status, 200, 'खाता बने');
    return { id: r.body.id, name, token: r.body.token };
  };
  const a = await mk('Ravi'), b = await mk('Sita'), c = await mk('Mohan');

  assert.strictEqual((await C('GET', '/api/world/state', null, a.token)).body.error, 'not_in_room');
  const cr = await C('POST', '/api/world/create', { hard: false }, a.token);
  assert.strictEqual(cr.status, 200); const code = cr.body.code;
  assert.strictEqual((await C('POST', '/api/world/join', { code }, b.token)).status, 200);
  assert.strictEqual((await C('POST', '/api/world/join', { code }, c.token)).status, 200);
  assert.strictEqual((await C('POST', '/api/world/start', null, b.token)).body.error, 'not_host');
  assert.strictEqual((await C('POST', '/api/world/start', null, a.token)).status, 200);
  let st = (await C('GET', '/api/world/state?since=0', null, b.token)).body;
  assert.strictEqual(st.started, true); assert.strictEqual(st.players.length, 3);
  assert.ok(st.events.some((e) => e.en.includes('plane has landed')));
  const act = await C('POST', '/api/world/act', { action: 'ripPacket' }, b.token);
  assert.strictEqual(act.status, 200);
  await C('POST', '/api/world/act', { action: 'loadMag' }, b.token);
  st = (await C('GET', '/api/world/state?since=0', null, b.token)).body;
  assert.strictEqual(st.you.mag, 8);
  const st2 = (await C('GET', '/api/world/state?since=' + st.seq, null, a.token)).body;
  assert.ok(!st2.events.some((e) => e.en.includes('Magazine loaded')), 'दूसरे खिलाड़ी को Sita की घटना नहीं');
  assert.strictEqual((await C('POST', '/api/world/act', { action: 'fly' }, a.token)).body.error, 'bad_action');
  assert.strictEqual((await C('POST', '/api/world/join', { code: '000000' }, a.token)).body.error, 'not_found');
  console.log('1 ठीक: कमरा बना, 3 खिलाड़ी जुड़े, मेज़बान ने शुरू किया, कार्रवाई और अपनी घटनाएँ');

  // मेहमान के लिए लॉगिन ज़रूरी
  assert.ok((await C('GET', '/api/world/state')).status === 401);
  console.log('2 ठीक: बिना लॉगिन के कोई रास्ता नहीं');
  console.log('सारी world_api जाँचें पास'); srv.close(); process.exit(0);
})().catch((e) => { console.log('फ़ेल:', e); process.exit(1); });
