'use strict';
const assert = require('assert');
const net = require('net');
const { makeMailer } = require('../mail.js');
// एक बनावटी SMTP सर्वर: जो आया उसे पकड़ता है
const seen = [];
const srv = net.createServer((s) => {
  let data = false; let msg = ''; let step = 0;
  s.write('220 fake ready\r\n');
  s.on('data', (d) => {
    const t = d.toString('utf8');
    if (data) { msg += t; if (msg.includes('\r\n.\r\n')) { data = false; seen.push(msg); s.write('250 queued\r\n'); } return; }
    for (const line of t.split('\r\n').filter(Boolean)) {
      seen.push(line);
      if (line.startsWith('EHLO')) s.write('250 hi\r\n');
      else if (line === 'AUTH LOGIN') { step = 1; s.write('334 VXNlcm5hbWU6\r\n'); }
      else if (step === 1) { step = 2; s.write('334 UGFzc3dvcmQ6\r\n'); }
      else if (step === 2) { step = 0; s.write('235 ok\r\n'); }
      else if (line.startsWith('MAIL FROM')) s.write('250 ok\r\n');
      else if (line.startsWith('RCPT TO')) s.write('250 ok\r\n');
      else if (line === 'DATA') { data = true; msg = ''; s.write('354 go\r\n'); }
      else if (line === 'QUIT') s.end();
    }
  });
});
srv.listen(0, '127.0.0.1', async () => {
  const port = srv.address().port;
  const m = makeMailer({ SUPPORT_EMAIL: 'bits@example.com', SUPPORT_APP_PASSWORD: 'abcd efgh ijkl mnop'.replace(/ /g, '') }, { host: '127.0.0.1', port, secure: false });
  assert.strictEqual(m.enabled, true);
  const ok = await m.firstPurchase('player@example.com', 'Monica', 'BITS-INV-1-ABC', 'veh_car_sport', 1000);
  assert.strictEqual(ok, true);
  const raw = seen.find((x) => x.includes('Subject:'));
  assert.ok(raw.includes('To: <player@example.com>'));
  const bodyB64 = raw.split('\r\n\r\n')[1].replace(/\r\n/g, '').replace(/\.$/, '');
  const text = Buffer.from(bodyB64.replace(/\r\n\.$/, ''), 'base64').toString('utf8');
  assert.ok(text.includes('BITS-INV-1-ABC') && text.includes('Monica'));
  // env न हो तो चुपचाप छोड़ दे, क्रैश नहीं
  const off = makeMailer({});
  assert.strictEqual(off.enabled, false);
  assert.strictEqual(await off.welcome('a@b.com', 'X'), false);
  console.log('ईमेल जाँच पास: पासवर्ड सिर्फ़ env से, संदेश सही, env न हो तो भेजना छोड़ता है'); srv.close(); process.exit(0);
});
