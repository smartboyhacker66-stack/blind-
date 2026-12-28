// Blind Hub transactional email, sent through Brevo's transactional API.
// Needs env BREVO_API_KEY. Optional: MAIL_FROM, SUPPORT_EMAIL.
const BREVO_URL = 'https://api.brevo.com/v3/smtp/email';
const FROM_EMAIL = process.env.MAIL_FROM || 'blindhub.notificationcenter@gmail.com';
const FROM_NAME = 'Blind Hub';
const SUPPORT_EMAIL = process.env.SUPPORT_EMAIL || 'Bits.headquarter505@gmail.com';

const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => (
  { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]
));

function layout(title, bodyHtml) {
  return '<!doctype html><html><body style="font-family:Arial,Helvetica,sans-serif;color:#202124;line-height:1.5;max-width:560px;margin:0 auto;padding:16px">'
    + '<h2 style="font-weight:normal">' + esc(title) + '</h2>'
    + bodyHtml
    + '<hr style="border:none;border-top:1px solid #dadce0;margin:24px 0">'
    + '<p style="font-size:12px;color:#5f6368">This message was sent by Blind Hub.</p>'
    + '</body></html>';
}

const APPEAL_TEXT = 'If you believe this decision was made in error, you may submit an appeal within 7 days by writing to '
  + esc(SUPPORT_EMAIL) + '. Please include your username and a brief explanation.';

const TEMPLATES = {
  verification: (d) => ({
    subject: 'Your Blind Hub verification code',
    title: 'Verification code',
    body: '<p>Hello ' + esc(d.name || 'there') + ',</p>'
      + '<p>Your verification code is <strong style="font-size:20px;letter-spacing:2px">' + esc(d.code) + '</strong>. It expires in ' + esc(d.minutes || 10) + ' minutes.</p>'
      + '<p>If you did not request this code, you may ignore this email. Never share this code with anyone, including Blind Hub staff.</p>'
  }),
  suspensionTemp: (d) => ({
    subject: 'Notice of temporary suspension of your Blind Hub account',
    title: 'Temporary suspension notice',
    body: '<p>Dear ' + esc(d.name || 'user') + ',</p>'
      + '<p>We are writing to inform you that your Blind Hub account (<strong>' + esc(d.username) + '</strong>) has been temporarily suspended.</p>'
      + '<ul><li><strong>Reason:</strong> ' + esc(d.reason) + '</li>'
      + '<li><strong>Suspended from:</strong> ' + esc(d.startDate) + '</li>'
      + '<li><strong>Suspension ends:</strong> ' + esc(d.endDate) + '</li></ul>'
      + '<p>During this period you will not be able to play, purchase or transfer items. Your account will be restored automatically on the end date.</p>'
      + '<p>' + APPEAL_TEXT + '</p>'
  }),
  suspensionPerm: (d) => ({
    subject: 'Notice of permanent suspension of your Blind Hub account',
    title: 'Permanent suspension notice',
    body: '<p>Dear ' + esc(d.name || 'user') + ',</p>'
      + '<p>We are writing to inform you that your Blind Hub account (<strong>' + esc(d.username) + '</strong>) has been permanently suspended.</p>'
      + '<ul><li><strong>Reason:</strong> ' + esc(d.reason) + '</li>'
      + '<li><strong>Effective from:</strong> ' + esc(d.startDate) + '</li></ul>'
      + '<p>You will no longer be able to access this account or the services of Blind Hub.</p>'
      + '<p>' + APPEAL_TEXT + ' Appeals are reviewed and answered in writing.</p>'
  }),
  suspensionLifted: (d) => ({
    subject: 'Your Blind Hub account has been restored',
    title: 'Account restored',
    body: '<p>Dear ' + esc(d.name || 'user') + ',</p>'
      + '<p>Your Blind Hub account (<strong>' + esc(d.username) + '</strong>) has been restored, and you may now sign in again.</p>'
      + '<p>If you have any questions, please write to ' + esc(SUPPORT_EMAIL) + '.</p>'
  })
};

/** ईमेल का subject और HTML बनाता है (भेजता नहीं). */
function render(template, data) {
  const t = TEMPLATES[template];
  if (!t) throw new Error('unknown mail template: ' + template);
  const r = t(data || {});
  return { subject: r.subject, html: layout(r.title, r.body) };
}

/** ईमेल भेजता है. कभी throw नहीं करता, नतीजा { ok, ... } लौटाता है. */
async function send(to, template, data) {
  const key = (process.env.BREVO_API_KEY || '').trim();
  if (!key) { console.error('[mailer]', template, 'BREVO_API_KEY is not set'); return { ok: false, error: 'no_key' }; }
  if (!to || !String(to).includes('@')) return { ok: false, error: 'bad_recipient' };
  let mail;
  try { mail = render(template, data); } catch (e) { return { ok: false, error: 'bad_template' }; }
  try {
    const res = await fetch(BREVO_URL, {
      method: 'POST',
      headers: { 'api-key': key, 'content-type': 'application/json', accept: 'application/json' },
      body: JSON.stringify({
        sender: { email: FROM_EMAIL, name: FROM_NAME },
        to: [{ email: String(to) }],
        subject: mail.subject,
        htmlContent: mail.html
      })
    });
    if (!res.ok) {
      const txt = await res.text().catch(() => '');
      console.error('[mailer]', template, 'status', res.status, txt.slice(0, 200));
      return { ok: false, status: res.status };
    }
    const out = await res.json().catch(() => ({}));
    console.log('[mailer]', template, 'accepted by Brevo', out.messageId || '');
    return { ok: true };
  } catch (e) {
    console.error('[mailer]', template, 'network error', e.message);
    return { ok: false, error: 'network' };
  }
}

const crypto = require('crypto');
const fs = require('fs');

// Email को Firestore में encrypt करके रखा जाता है (AES-256-GCM). Key Render के env variable EMAIL_KEY से आती है.
function emailKey() {
  // Key Firebase वाली server secret से बनती है (Render env FIREBASE_KEY या secret file). अलग से कुछ सेट नहीं करना पड़ता.
  let src = process.env.FIREBASE_KEY || '';
  if (!src) {
    for (const p of ['/etc/secrets/firebase-key.json', './firebase-key.json']) {
      try { src = fs.readFileSync(p, 'utf8'); break; } catch (e) { /* अगला रास्ता */ }
    }
  }
  if (!src) return null;
  return crypto.createHash('sha256').update('blindhub-email-v1|' + src).digest();
}

/** Email को encrypt करता है. EMAIL_KEY न हो तो null लौटाता है. */
function encryptEmail(addr) {
  const key = emailKey();
  if (!key) return null;
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', key, iv);
  const ct = Buffer.concat([c.update(String(addr), 'utf8'), c.final()]);
  return ['v1', iv.toString('base64'), c.getAuthTag().toString('base64'), ct.toString('base64')].join(':');
}

/** Encrypted email वापस पढ़ता है. गलत blob या key न होने पर null. */
function decryptEmail(blob) {
  const key = emailKey();
  if (!key || !blob) return null;
  try {
    const parts = String(blob).split(':');
    if (parts[0] !== 'v1' || parts.length !== 4) return null;
    const d = crypto.createDecipheriv('aes-256-gcm', key, Buffer.from(parts[1], 'base64'));
    d.setAuthTag(Buffer.from(parts[2], 'base64'));
    return Buffer.concat([d.update(Buffer.from(parts[3], 'base64')), d.final()]).toString('utf8');
  } catch (e) {
    return null;
  }
}

module.exports = { send, render, encryptEmail, decryptEmail, SUPPORT_EMAIL, FROM_EMAIL };