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

const DISCLAIMER = 'This is a system-generated operational notification. Please do not reply directly to this address. For support, contact bits.headquarter505@gmail.com';
const SIGN = 'Team Blind Indian Tech Support';
let nodemailer = null;
try { nodemailer = require('nodemailer'); } catch (e) { /* Render पर npm install से मिलेगा; न हो तो अपना SMTP */ }

const esc = (x) => String(x == null ? '' : x).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const fmt = (ms) => new Date(ms).toUTCString();

// हर संदेश: विषय, सादा पाठ और HTML. अंत में अनिवार्य अस्वीकरण और हस्ताक्षर. स्थान की कोई जानकारी नहीं.
function render(kind, d = {}) {
  const dev = d.device && (d.device.model || d.device.android) ? `Device: ${[d.device.model, d.device.android ? 'Android ' + d.device.android : ''].filter(Boolean).join(', ')}` : '';
  let subject = ''; let lines = [];
  const name = d.name || 'Player';
  if (kind === 'welcome') {
    subject = 'Welcome to Blind Hub - Account Activated';
    lines = [`Hello ${name},`, 'Welcome to Blind Hub. Your account has been activated through Google Sign-In.',
      'Username policy: your Google display name is your default in-game username. You can change it once every 10 calendar days. A username can be permanently verified in the Shop for 300 Game Rupees; verified names belong exclusively to their owner inside Blind Hub.',
      'Impersonating Blind Indian Tech Support or its staff is not allowed.', dev];
  } else if (kind === 'nameVerified') {
    subject = 'Username Verification Confirmed';
    lines = [`Hello ${name},`, `Your username "${name}" is now permanently verified and locked to your account. No other player can hold this name inside Blind Hub.`, d.invoice ? `Invoice number: ${d.invoice}` : ''];
  } else if (kind === 'suspended') {
    subject = 'Your Blind Hub Account Has Been Suspended';
    lines = [`Hello ${name},`, 'Your Blind Hub account has been suspended by an administrator.',
      `Suspended on: ${fmt(d.at)}`, `Duration: ${d.days} day(s)`, `Re-activation date and time: ${fmt(d.until)}`, `Reason given by the administrator: ${d.reason || 'Not specified'}`];
  } else if (kind === 'reactivated') {
    subject = 'Your Blind Hub Account Has Been Re-activated';
    lines = [`Hello ${name},`, 'Your Blind Hub account has been restored and you can sign in and play again.', d.at ? `Re-activated on: ${fmt(d.at)}` : ''];
  } else if (kind === 'banned') {
    subject = 'Permanent Ban Notice - Blind Hub';
    lines = [`Hello ${name},`, 'Your Blind Hub account has been permanently banned for a serious violation of the platform policy.',
      `Reason: ${d.reason || 'Policy violation'}`, `Date: ${fmt(d.at)}`, 'This termination is final and cannot be reversed.'];
  } else if (kind === 'firstPurchase') {
    subject = 'Congratulations on Your First Purchase';
    lines = [`Hello ${name},`, 'Congratulations, you made your first purchase in Blind Hub.', `Invoice number: ${d.invoice}`, `Item: ${d.item}`, `Price: ${d.price} Game Rupees`];
  } else {
    subject = 'Blind Hub Notice';
    lines = [`Hello ${name},`, d.text || ''];
  }
  lines = lines.filter(Boolean);
  const text = lines.join('\n\n') + `\n\n${DISCLAIMER}\n\n${SIGN}`;
  const html = `<!doctype html><html lang="en"><body style="font-family:sans-serif;font-size:16px;line-height:1.6">${lines.map((l) => `<p>${esc(l)}</p>`).join('')}<hr><p><small>${esc(DISCLAIMER)}</small></p><p><strong>${esc(SIGN)}</strong></p></body></html>`;
  return { subject, text, html };
}

// भेजने वाला Render के environment से: GMAIL_USER और GMAIL_APP_PASSWORD (पुराने SUPPORT_* भी चलेंगे).
// वैकल्पिक: SMTP_HOST, SMTP_PORT (डिफ़ॉल्ट smtp.gmail.com:465). Gmail का ऐप पासवर्ड अक्सर "abcd efgh ijkl mnop" जैसा दिखता है;
// खाली जगह, उद्धरण चिह्न और अनदेखे अक्षर यहाँ हटा दिए जाते हैं ताकि चिपकाने की गलती से लॉगिन न टूटे.
const clean = (v) => String(v == null ? '' : v).replace(/[\s"'\u200b\ufeff]/g, '');
function makeMailer(env = process.env, overrides = {}) {
  const user = clean(env.GMAIL_USER || env.SUPPORT_EMAIL || ''); const pass = clean(env.GMAIL_APP_PASSWORD || env.SUPPORT_APP_PASSWORD || '');
  const host = String(env.SMTP_HOST || 'smtp.gmail.com').trim(); const port = Number(env.SMTP_PORT) || 465;
  let warned = false; let transporter = null;
  const state = { lastError: '', lastErrorAt: 0, lastOkAt: 0, sent: 0, failed: 0 };
  const fail = (e) => { state.failed += 1; state.lastError = (e && (e.code ? e.code + ': ' : '') + e.message) || 'unknown'; state.lastErrorAt = Date.now(); console.error('ईमेल नहीं गया:', state.lastError, e && e.response ? '| सर्वर का जवाब: ' + String(e.response).slice(0, 200) : ''); };
  const getTransporter = () => (transporter = transporter || nodemailer.createTransport({
    host, port, secure: port === 465, auth: { user, pass },
    connectionTimeout: 15000, greetingTimeout: 15000, socketTimeout: 20000,   // अटके कनेक्शन पर 2 मिनट नहीं, जल्दी असफल हो
  }));
  async function deliver(to, msg) {
    if (!user || !pass) {
      if (!warned) { warned = true; console.error('ईमेल बंद: GMAIL_USER या GMAIL_APP_PASSWORD नहीं मिला (Render > Environment में जोड़िए)'); }
      state.lastError = 'not_configured'; state.lastErrorAt = Date.now();
      return false;
    }
    if (!to || !/^[^\s@]+@[^\s@]+$/.test(to)) return false;
    try {
      if (nodemailer && !overrides.host) {
        await getTransporter().sendMail({ from: `Team Blind Indian Tech Support <${user}>`, to, subject: msg.subject, text: msg.text, html: msg.html });
      } else {
        await smtpSend({ ...overrides, user, pass, to, subject: msg.subject, text: msg.text });
      }
      state.sent += 1; state.lastOkAt = Date.now();
      return true;
    } catch (e) { fail(e); return false; }
  }
  // शुरू होते समय एक बार जाँच: असली कारण (पासवर्ड ग़लत, पोर्ट बंद, आदि) लॉग में साफ़ दिख जाए.
  async function verify() {
    if (!user || !pass) return { ok: false, error: 'not_configured' };
    if (!nodemailer || overrides.host) return { ok: true, note: 'skipped' };
    try { await getTransporter().verify(); return { ok: true }; } catch (e) { fail(e); return { ok: false, error: state.lastError }; }
  }
  const send = (to, subject, text) => deliver(to, { subject, text: text + `\n\n${DISCLAIMER}\n\n${SIGN}`, html: undefined });
  const kinds = {};
  for (const k of ['welcome', 'nameVerified', 'suspended', 'reactivated', 'banned', 'firstPurchase', 'notice']) kinds[k] = (to, d) => deliver(to, render(k === 'notice' ? 'x' : k, d));
  return {
    enabled: !!(user && pass), send, render, verify, status: () => ({ configured: !!(user && pass), host, port, ...state }),
    welcome: (to, name, device) => kinds.welcome(to, { name, device }),
    nameVerified: (to, name, invoice) => kinds.nameVerified(to, { name, invoice }),
    suspended: (to, name, at, days, until, reason) => kinds.suspended(to, { name, at, days, until, reason }),
    reactivated: (to, name, at) => kinds.reactivated(to, { name, at }),
    banned: (to, name, reason, at) => kinds.banned(to, { name, reason, at }),
    notice: (to, name, text) => deliver(to, render('x', { name, text })),
    firstPurchase: (to, name, invoice, item, price) => kinds.firstPurchase(to, { name, invoice, item, price }),
  };
}

module.exports = { makeMailer, smtpSend, buildMessage, render, DISCLAIMER, SIGN };
