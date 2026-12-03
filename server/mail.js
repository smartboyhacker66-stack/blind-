'use strict';
// छोटा SMTP भेजने वाला (Node के अपने मॉड्यूल, कोई नई लाइब्रेरी नहीं). भेजने वाला और पासवर्ड सिर्फ़ environment से.
const tls = require('tls');
const net = require('net');

function enc(s) { return '=?UTF-8?B?' + Buffer.from(String(s), 'utf8').toString('base64') + '?='; }

function buildMessage({ from, to, subject, text }) {
  const body = Buffer.from(String(text), 'utf8').toString('base64').replace(/(.{76})/g, '$1\r\n');
  return [
    `From: Blind Indian Tech Support (BITS) <${from}>`,
    `To: <${to}>`,
    `Subject: ${enc(subject)}`,
    'MIME-Version: 1.0',
    'Content-Type: text/plain; charset=UTF-8',
    'Content-Transfer-Encoding: base64',
    '', body, '',
  ].join('\r\n');
}

function smtpSend({ host = 'smtp.gmail.com', port = 465, secure = true, user, pass, to, subject, text, timeoutMs = 20000 }) {
  return new Promise((resolve, reject) => {
    const sock = secure ? tls.connect({ host, port, servername: host }) : net.connect({ host, port });
    let buf = ''; let waiter = null; let done = false;
    const fail = (e) => { if (!done) { done = true; try { sock.destroy(); } catch (x) { /* ignore */ } reject(e); } };
    sock.setTimeout(timeoutMs, () => fail(new Error('timeout')));
    sock.on('error', fail);
    sock.on('data', (d) => {
      buf += d.toString('utf8');
      for (;;) {
        const i = buf.indexOf('\r\n'); if (i < 0) break;
        const line = buf.slice(0, i); buf = buf.slice(i + 2);
        if (/^\d{3} /.test(line) && waiter) { const w = waiter; waiter = null; w(line); }
      }
    });
    const expect = () => new Promise((r) => { waiter = r; });
    const cmd = async (line, ok) => {
      sock.write(line + '\r\n');
      const resp = await expect();
      if (!ok.some((c) => resp.startsWith(c))) throw new Error('smtp ' + resp.slice(0, 3));
    };
    (async () => {
      const first = await expect();
      if (!first.startsWith('220')) throw new Error('smtp greeting');
      await cmd('EHLO blindhub.local', ['250']);
      await cmd('AUTH LOGIN', ['334']);
      await cmd(Buffer.from(user).toString('base64'), ['334']);
      await cmd(Buffer.from(pass).toString('base64'), ['235']);
      await cmd(`MAIL FROM:<${user}>`, ['250']);
      await cmd(`RCPT TO:<${to}>`, ['250', '251']);
      await cmd('DATA', ['354']);
      const msg = buildMessage({ from: user, to, subject, text }).replace(/\r\n\./g, '\r\n..');
      sock.write(msg + '\r\n.\r\n');
      const r = await expect();
      if (!r.startsWith('250')) throw new Error('smtp data');
      try { sock.write('QUIT\r\n'); sock.end(); } catch (e) { /* ignore */ }
      done = true; resolve(true);
    })().catch(fail);
  });
}

// भेजने वाला env से: SUPPORT_EMAIL और SUPPORT_APP_PASSWORD. न हों तो चेतावनी, भेजना छोड़ना, कभी क्रैश नहीं.
function makeMailer(env = process.env, overrides = {}) {
  const user = env.SUPPORT_EMAIL || ''; const pass = env.SUPPORT_APP_PASSWORD || '';
  let warned = false;
  async function send(to, subject, text) {
    if (!user || !pass || !to || !/^[^\s@]+@[^\s@]+$/.test(to)) {
      if ((!user || !pass) && !warned) { warned = true; console.warn('ईमेल बंद: SUPPORT_EMAIL या SUPPORT_APP_PASSWORD नहीं मिला'); }
      return false;
    }
    try { await smtpSend({ ...overrides, user, pass, to, subject, text }); return true; } catch (e) { console.warn('ईमेल नहीं गया:', e.message); return false; }
  }
  const SIGN = '\n\nBlind Indian Tech Support (BITS)\nसावधान: BITS कभी आपका पासवर्ड नहीं माँगेगा. / BITS will never ask for your password.';
  return {
    enabled: !!(user && pass),
    send,
    welcome: (to, name) => send(to, 'Blind Hub में आपका स्वागत है / Welcome to Blind Hub', `नमस्ते ${name},\nBlind Hub में आपका स्वागत है. आपका खाता तैयार है.\n\nHello ${name}, welcome to Blind Hub. Your account is ready.` + SIGN),
    notice: (to, name, text) => send(to, 'Blind Hub सूचना / Notice', `नमस्ते ${name},\n${text}` + SIGN),
    firstPurchase: (to, name, invoice, item, price) => send(to, 'बधाई हो! पहली ख़रीदारी / Congratulations on your first purchase', `नमस्ते ${name},\nबधाई हो! आपने पहली बार ख़रीदारी की है.\nइनवॉइस नंबर: ${invoice}\nवस्तु: ${item}\nकीमत: ${price} गेम रुपये\n\nCongratulations, you made your first purchase. Invoice number: ${invoice}. Item: ${item}. Price: ${price} game rupees.` + SIGN),
  };
}

module.exports = { makeMailer, smtpSend, buildMessage };
