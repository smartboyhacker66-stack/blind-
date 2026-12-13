'use strict';
// कमरे का न्योता: बुलाना, पोल से पता चलना, स्वीकार करना, मैच अपने-आप शुरू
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
  const host = await mk('Ravi'), guest = await mk('Sita');

  const cr = await C('POST', '/api/world/create', { hard: false }, host.token);
  const code = cr.body.code;
  // guest की ऐप खुली नहीं है (कोई पोल नहीं) तो न्योता नहीं जाएगा
  assert.strictEqual((await C('POST', '/api/world/invite', { username: 'Sita' }, host.token)).body.error, 'not_in_app');
  // guest ऐप खोलता है (पोल)
  assert.deepStrictEqual((await C('GET', '/api/world/invites', null, guest.token)).body.invites, []);
  const inv = await C('POST', '/api/world/invite', { username: 'Sita' }, host.token);
  assert.strictEqual(inv.status, 200, 'न्योता जाना चाहिए');
  assert.strictEqual((await C('POST', '/api/world/invite', { username: 'nobody_here' }, host.token)).body.error, 'user_not_found');
  assert.strictEqual((await C('POST', '/api/world/invite', { username: 'Ravi' }, host.token)).body.error, 'self');
  const got = (await C('GET', '/api/world/invites', null, guest.token)).body.invites;
  assert.strictEqual(got.length, 1); assert.strictEqual(got[0].from, 'Ravi'); assert.strictEqual(got[0].code, code);
  // स्वीकार करते ही guest कमरे में और मैच शुरू (मेज़बान + 2 खिलाड़ी)
  const acc = await C('POST', '/api/world/invite/accept', { id: got[0].id }, guest.token);
  assert.strictEqual(acc.status, 200, 'स्वीकार होना चाहिए');
  const st = (await C('GET', '/api/world/state?since=0', null, guest.token)).body;
  assert.strictEqual(st.started, true, 'मैच अपने-आप शुरू');
  assert.strictEqual(st.players.length, 2);
  // दोबारा स्वीकार नहीं
  assert.strictEqual((await C('POST', '/api/world/invite/accept', { id: got[0].id }, guest.token)).status, 404);
  assert.deepStrictEqual((await C('GET', '/api/world/invites', null, guest.token)).body.invites, []);
  srv.close();
  console.log('world_invite: ok');
})().catch((e) => { console.error(e); process.exit(1); });
