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
  const m = makeMailer({ GMAIL_USER: 'bits@example.com', GMAIL_APP_PASSWORD: 'abcdefghijklmnop' }, { host: '127.0.0.1', port, secure: false });
  assert.strictEqual(m.enabled, true);
  const ok = await m.firstPurchase('player@example.com', 'Monica', 'BITS-INV-1-ABC', 'veh_car_sport', 1000);
  assert.strictEqual(ok, true);
  const raw = seen.find((x) => x.includes('Subject:'));
  assert.ok(raw.includes('To: <player@example.com>'));
  const bodyB64 = raw.split('\r\n\r\n')[1].replace(/\r\n/g, '').replace(/\.$/, '');
  const text = Buffer.from(bodyB64.replace(/\r\n\.$/, ''), 'base64').toString('utf8');
  assert.ok(text.includes('BITS-INV-1-ABC') && text.includes('Monica'));
  const { DISCLAIMER, SIGN, render } = require('../mail.js');
  assert.ok(text.includes(DISCLAIMER) && text.includes(SIGN));
  const sus = render('suspended', { name: 'Raj', at: 1000, days: 3, until: 1000 + 3 * 86400000, reason: 'Abuse' }).text;
  assert.ok(sus.includes('Duration: 3 day(s)') && sus.includes('Reason given by the administrator: Abuse') && sus.includes('Re-activation date and time'));
  assert.ok(render('welcome', { name: 'A', device: { model: 'Vivo T2x', android: '14' } }).text.includes('Vivo T2x, Android 14'));
  assert.ok(render('banned', { name: 'A', reason: 'x', at: 1 }).text.includes('cannot be reversed'));
  assert.ok(render('nameVerified', { name: 'Asha' }).text.includes('permanently verified'));
  // Gmail ऐप पासवर्ड "abcd efgh ijkl mnop" की तरह खाली जगह के साथ चिपक जाए तो भी चले
  const sp = makeMailer({ GMAIL_USER: ' bits@example.com ', GMAIL_APP_PASSWORD: '"abcd efgh ijkl mnop"' }, { host: '127.0.0.1', port, secure: false });
  assert.strictEqual(await sp.notice('p@example.com', 'X', 'hi'), true);
  assert.ok(seen.includes(Buffer.from('abcdefghijklmnop').toString('base64')));
  // असफलता छिपती नहीं: status() में कारण रहता है
  const dead = makeMailer({ GMAIL_USER: 'a@b.com', GMAIL_APP_PASSWORD: 'x' }, { host: '127.0.0.1', port: 1, secure: false });
  assert.strictEqual(await dead.notice('p@example.com', 'X', 'hi'), false);
  assert.ok(dead.status().failed === 1 && dead.status().lastError);
  // env न हो तो चुपचाप छोड़ दे, क्रैश नहीं
  const off = makeMailer({});
  assert.strictEqual(off.enabled, false);
  assert.strictEqual(await off.welcome('a@b.com', 'X'), false);
  console.log('ईमेल जाँच पास: पासवर्ड सिर्फ़ env से, संदेश सही, env न हो तो भेजना छोड़ता है'); srv.close(); process.exit(0);
});
