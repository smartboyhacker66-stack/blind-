'use strict';
// टेलीग्राम बॉट वाला एडमिन पैनल. webhook से चलता है, इसलिए सर्वर सोया हो तो संदेश आते ही जाग जाता है.
const crypto = require('crypto');
const auth = require('./auth.js');
const { START_BALANCE } = require('./store.js');
const KEYBOARD = { keyboard: [[{ text: 'Allot Money' }, { text: 'Reset Balance' }], [{ text: '/menu' }, { text: '/stats' }]], resize_keyboard: true };
const MENU_BUTTONS = {
  inline_keyboard: [
    [{ text: 'दुकान खोलें', callback_data: 'm_shop_on' }, { text: 'दुकान बंद करें', callback_data: 'm_shop_off' }],
    [{ text: 'दुकान की स्थिति', callback_data: 'm_shop_status' }, { text: 'आँकड़े', callback_data: 'm_stats' }],
    [{ text: 'सिक्का बदलना चालू', callback_data: 'm_conv_on' }, { text: 'सिक्का बदलना बंद', callback_data: 'm_conv_off' }],
    [{ text: 'सूचनाएँ देखें', callback_data: 'm_notifs' }, { text: 'कमांड की सूची', callback_data: 'm_help' }],
    [{ text: 'New Admin', callback_data: 'm_issue' }, { text: 'Admin List', callback_data: 'm_admins' }],
    [{ text: 'Player search', callback_data: 'm_find' }, { text: 'Allot Money', callback_data: 'm_allot' }],
    [{ text: 'Reset Balance', callback_data: 'm_reset' }, { text: 'Notify all', callback_data: 'm_notify' }],
    [{ text: 'Ledger', callback_data: 'm_ledger' }, { text: 'Clear notifs', callback_data: 'm_clearnotifs' }],
    [{ text: 'Convert status', callback_data: 'm_conv_status' }],
  ],
};
const MENU_CMDS = { m_shop_on: '/shop on', m_shop_off: '/shop off', m_shop_status: '/shop status', m_stats: '/stats', m_conv_on: '/convert on', m_conv_off: '/convert off', m_notifs: '/notifs', m_help: '/help', m_issue: '/issuecredentials', m_admins: '/admins', m_conv_status: '/convert status', m_ledger: '/ledger', m_clearnotifs: '/clearnotifs', m_allot: 'Allot Money', m_reset: 'Reset Balance' };
const MAX_ALLOT = 100000000;
const OWNER_NAME_KEYS = ['demon verified'];
const OWNER_BLOCK_MSG = 'This account is protected. No admin command can change its balance, status or PIN.';
const DOC_LIMIT = 4 * 1024 * 1024;

const HELP = [
  'एडमिन आदेश:',
  '/stats : खिलाड़ी, कमरे, मैच और खातों की गिनती',
  '/notify पाठ : सबको सूचना भेजें',
  '/notifs : आख़िरी 5 सूचनाएँ',
  '/clearnotifs : सारी सूचनाएँ मिटाएँ (पुष्टि पूछेगा)',
  '/ban आईडी : खिलाड़ी को रोकें',
  '/unban आईडी : खिलाड़ी को वापस खोलें',
  '/allot आईडी रकम : खिलाड़ी के बैलेंस में रकम जोड़ें (बटन: Allot Money)',
  '/resetbalance आईडी [रकम] : बैलेंस रीसेट करें, रकम न दें तो 20000 (बटन: Reset Balance)',
  '/balance आईडी : बैलेंस देखें',
  '/notifyuser नाम पाठ : किसी एक खिलाड़ी को निजी सूचना भेजें',
  '/suspend नाम [दिन] [कारण] : तय दिनों के लिए रोकें, ईमेल जाएगा; /unsuspend नाम : खोलें',
  '/permaban नाम [कारण] : स्थायी प्रतिबंध (वापस नहीं होता), ईमेल जाएगा',
  '/shop on|off|status : दुकान खोलें या बंद करें',
  '/price आइटम रकम : दुकान में कीमत तय करें (गेम रुपये)',
  '/promo कोड रकम : प्रोमो कोड बनाएँ (एक खिलाड़ी एक बार)',
  '/convert on|off|status : सिक्का को गेम रुपये में बदलना चालू या बंद',
  '/rate N : 1 सिक्का = N गेम रुपये',
  '/promooff कोड : प्रोमो कोड बंद करें',
  '/routeadd (टेक्स्ट में रूट), /routes, /routeprice ID रकम, /routeon ID, /routeoff ID',
  '/find NAME : find a player by name, pick them, enter amount, confirm; it is logged and they are notified',
  '/ledger : last 10 balance additions made from the bot',  '/release : एडमिन का ताला खोलें',
].join('\n');

function secretFor(token) { return crypto.createHash('sha256').update(String(token)).digest('hex').slice(0, 32); }

async function telegramDelete(token, chatId, messageId) {
  try {
    await fetch(`https://api.telegram.org/bot${token}/deleteMessage`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ chat_id: chatId, message_id: messageId }),
    });
  } catch (e) { /* हटाना न हो पाए तो भी आगे बढ़ो */ }
}

async function telegramSendFile(token, chatId, buf, filename, caption, markup) {
  const fd = new FormData();
  if (markup) fd.append('reply_markup', JSON.stringify(markup));
  fd.append('chat_id', String(chatId));
  fd.append('caption', String(caption || '').slice(0, 900));
  fd.append('document', new Blob([buf]), filename);
  const res = await fetch(`https://api.telegram.org/bot${token}/sendDocument`, { method: 'POST', body: fd });
  return res.ok;
}

async function telegramSend(token, chatId, text, extra) {
  const res = await fetch(`https://api.telegram.org/bot${token}/sendMessage`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ chat_id: chatId, text, ...(extra || {}) }),
  });
  return res.ok;
}

function createAdmin({ store, hub, token, ctl, send, del, passHash, sendFile }) {
  const out = send || ((chatId, text, extra) => telegramSend(token, chatId, text, extra));
  const remove = del || ((chatId, messageId) => telegramDelete(token, chatId, messageId));
  const outFile = sendFile || ((chatId, buf, filename, caption, markup) => telegramSendFile(token, chatId, buf, filename, caption, markup));
  const pendingOp = new Map(); const pendingPick = new Map();     // चैट -> 'allot' | 'reset' (बटन दबने के बाद अगला संदेश आईडी (और रकम) है)
  const awaiting = new Map();      // वे चैट जो पासवर्ड भेजने वाली हैं
  const fails = { n: 0, until: 0 };
  const pendingText = new Map();   // chat -> what the next plain text message is for (search, notify, notify_all)
  let adminId;           // undefined = अभी पढ़ा नहीं, null = कोई एडमिन नहीं
  // एडमिन बनने का एक बार वाला कोड: हर बार सर्वर चालू होने पर नया बनता है और सिर्फ़ Render के लॉग में दिखता है
  const claimCode = crypto.randomBytes(9).toString('base64url');

  async function getAdmin() {
    if (adminId === undefined) adminId = (await store.getSetting('adminChatId')) || process.env.ADMIN_CHAT_ID || null;
    return adminId;
  }

  // Bottom menu: sent again after every button action so the admin can keep tapping
  async function sendMenu(chat) {
    try { await out(chat, 'नीचे बटन दबाइए:', { reply_markup: MENU_BUTTONS }); } catch (e) { /* menu failure is ignored */ }
  }

  async function notifyAdmin(text, markup) {
    try { const a = await getAdmin(); if (a) await out(a, text, markup ? { reply_markup: { inline_keyboard: markup } } : undefined); } catch (e) { /* सूचना न जाए तो खेल न रुके */ }
  }

  async function toId(raw) {
    const id = auth.normaliseId(raw);
    if (auth.isOurId(id)) return id;
    const u = await store.getUserByName(auth.nameKey(String(raw)));
    return u ? u.id : id;
  }

  async function forwardFile(buf, filename, caption, markup) {
    try { const a = await getAdmin(); if (!a) return false; return !!(await outFile(a, buf, filename, caption, markup)); } catch (e) { return false; }
  }

  async function sendTo(chatId, text) { try { return !!(await out(chatId, text)); } catch (e) { return false; } }

  async function ownerGuard(chat, idOrName) {
    const id = await toId(String(idOrName || ''));
    const rec = await store.getUser(id);
    if (!rec || !OWNER_NAME_KEYS.includes(auth.nameKey(rec.name))) return false;
    await out(chat, OWNER_BLOCK_MSG);
    return true;
}
async function doAllot(chat, idRaw, amtRaw) {
    if (await ownerGuard(chat, idRaw)) return;
    const id = await toId(idRaw);
    const amt = Number(amtRaw);
    if (!auth.isOurId(id)) return void (await out(chat, 'यह आईडी या यूज़रनेम नहीं मिला.'));
    if (!Number.isInteger(amt) || amt <= 0 || amt > MAX_ALLOT) return void (await out(chat, 'रकम 1 से 100000000 के बीच पूरी संख्या होनी चाहिए.'));
    const rec = await store.getUser(id);
    if (!rec) return void (await out(chat, 'ऐसा कोई खाता नहीं मिला.'));
    const nb = await store.adjustBalance(id, amt);
    await out(chat, `${rec.name} के खाते में ${amt} रुपये जुड़ गए. नया बैलेंस: ${nb}.`, KEYBOARD);
  }

  async function doReset(chat, idRaw, amtRaw) {
    if (await ownerGuard(chat, idRaw)) return;
    const id = await toId(idRaw);
    const amt = amtRaw === undefined || amtRaw === '' ? START_BALANCE : Number(amtRaw);
    if (!auth.isOurId(id)) return void (await out(chat, 'यह आईडी या यूज़रनेम नहीं मिला.'));
    if (!Number.isInteger(amt) || amt < 0 || amt > MAX_ALLOT) return void (await out(chat, 'रकम 0 से 100000000 के बीच पूरी संख्या होनी चाहिए.'));
    const rec = await store.getUser(id);
    if (!rec) return void (await out(chat, 'ऐसा कोई खाता नहीं मिला.'));
    const nb = await store.setBalance(id, amt);
    await out(chat, `${rec.name} का बैलेंस रीसेट हुआ. नया बैलेंस: ${nb}.`, KEYBOARD);
  }

    // ---- Find a player by name, pick them, enter amount, confirm, log, notify ----
  // ---- Player search by letters, then a per-player panel (Add money / Send notification) ----
  async function searchPlayers(chat, q) {
    const term = String(q || '').trim().toLowerCase();
    if (!term) return void (await out(chat, 'Send a letter or a few letters of the player name.'));
    const hits = (await store.listUsers(5000)).filter((u) => String(u.nameLower || u.name || '').toLowerCase().startsWith(term)).slice(0, 20);
    if (!hits.length) return void (await out(chat, 'No player name starts with that.'));
    const rows = hits.map((u) => [{ text: String(u.name), callback_data: 'p_view:' + u.id }]);
    return void (await out(chat, 'Players found: ' + hits.length, { reply_markup: { inline_keyboard: rows } }));
  }

  async function showPlayerPanel(chat, id) {
    const rec = await store.getUser(id);
    if (!rec) return void (await out(chat, 'This account no longer exists.'));
    const kb = { inline_keyboard: [[{ text: 'Add money', callback_data: 'p_add:' + id }, { text: 'Send notification', callback_data: 'p_notify:' + id }]] };
    return void (await out(chat, rec.name + ' | balance ' + (Number(rec.balance) || 0), { reply_markup: kb }));
  }

  async function notifyOnePlayer(chat, id, text) {
    const body = String(text || '').trim();
    if (body.length < 2 || body.length > 300) return void (await out(chat, 'Notification must be 2 to 300 characters.'));
    const rec = await store.getUser(id);
    if (!rec) return void (await out(chat, 'This account no longer exists.'));
    const ok = await store.pushInbox(id, body);
    return void (await out(chat, ok ? 'Notification sent to ' + rec.name + '.' : 'Could not send the notification.'));
  }

  async function findPlayers(chat, q) {
    const term = String(q || '').trim().toLowerCase();
    if (term.length < 2) return void (await out(chat, 'Use: /find NAME (at least 2 characters)'));
    const hits = (await store.listUsers(5000)).filter((u) => String(u.nameLower || '').includes(term)).slice(0, 6);
    if (!hits.length) return void (await out(chat, 'No player found with that name.'));
    const rows = hits.map((u) => [{ text: `${u.name} (balance ${Number(u.balance) || 0})`, callback_data: `f_pick:${u.id}` }]);
    return void (await out(chat, 'Choose the player:', { reply_markup: { inline_keyboard: rows } }));
  }

  async function askConfirm(chat, id, amtRaw) {
    const amt = Number(String(amtRaw).trim());
    if (!Number.isInteger(amt) || amt <= 0 || amt > MAX_ALLOT) return void (await out(chat, `Amount must be a whole number from 1 to ${MAX_ALLOT}.`));
    const rec = await store.getUser(id);
    if (!rec) return void (await out(chat, 'This account no longer exists.'));
    return void (await out(chat, `Confirm: add ${amt} game money to ${rec.name}? (current balance ${Number(rec.balance) || 0})`, { reply_markup: { inline_keyboard: [[{ text: 'Yes, add', callback_data: `f_ok:${id}:${amt}` }, { text: 'No', callback_data: 'f_no' }]] } }));
  }

  async function confirmAllot(chat, id, amt) {
    if (await ownerGuard(chat, id)) return;
    if (!Number.isInteger(amt) || amt <= 0 || amt > MAX_ALLOT) return void (await out(chat, 'Invalid amount.'));
    const rec = await store.getUser(id);
    if (!rec || !auth.isOurId(id)) return void (await out(chat, 'This account no longer exists.'));
    const nb = await store.adjustBalance(id, amt);
    const ledger = JSON.parse((await store.getSetting('adminLedger')) || '[]');
    ledger.unshift({ at: new Date().toISOString(), by: 'admin', to: id, name: rec.name, amount: amt, newBalance: nb });
    await store.setSetting('adminLedger', JSON.stringify(ledger.slice(0, 300)));
    await store.pushInbox(id, `${amt} game money has been added to your balance. New balance: ${nb}.`);
    return void (await out(chat, `Added ${amt} to ${rec.name}. New balance: ${nb}. Logged, and the player has been notified.`, KEYBOARD));
  }

  async function showLedger(chat) {
    const ledger = JSON.parse((await store.getSetting('adminLedger')) || '[]').slice(0, 10);
    if (!ledger.length) return void (await out(chat, 'No transactions logged yet.'));
    const lines = ledger.map((e) => `${String(e.at).slice(0, 16).replace('T', ' ')} | ${e.name} | +${e.amount} | balance ${e.newBalance}`);
    return void (await out(chat, 'Last transactions:\n' + lines.join('\n'), KEYBOARD));
  }
  // ---- additional admins: the owner issues random credentials, an admin logs in with them ----
  const staffFails = new Map();
  async function staffList() { try { return JSON.parse((await store.getSetting('subAdmins')) || '[]'); } catch (e) { return []; } }
  const saveStaff = (list) => store.setSetting('subAdmins', JSON.stringify(list));
  async function isStaff(chat) { return (await staffList()).some((a) => a.chat === String(chat)); }

  async function adminLogin(chat, id, pw) {
    const now = Date.now(); const f = staffFails.get(String(chat)) || { n: 0, until: 0 };
    if (f.until > now) return out(chat, 'बहुत गलत कोशिशें. 10 मिनट बाद आज़माएँ.');
    if (!id || !pw) return out(chat, 'ऐसे लिखें: /adminlogin ID पासवर्ड');
    const list = await staffList(); const a = list.find((x) => x.id === id);
    let good = false;
    try { good = !!a && auth.verifyPassword(pw, a.salt, a.hash); } catch (e) { good = false; }
    if (!good) {
      f.n += 1; if (f.n >= 5) { f.n = 0; f.until = now + 600000; }
      staffFails.set(String(chat), f);
      return out(chat, 'ID या पासवर्ड गलत है.');
    }
    staffFails.delete(String(chat)); a.chat = String(chat); await saveStaff(list);
    await notifyAdmin(`एक एडमिन लॉगिन हुआ: ${a.id.slice(0, 6)}`);
    return out(chat, 'लॉगिन हो गया. आप अब एडमिन हैं. आदेशों के लिए /help भेजें.');
  }

  const GIFT_FLAG = 'newYearGift2027';
  const GIFT_MSG = 'New Year gift from Blind Indian Tech Support and Blind Hub. Game rupees have been added to your account. Join us on WhatsApp: https://chat.whatsapp.com/DrTsFOlnM5HCIznCQAthdD?s=cl&p=a&iam=2 | Telegram: https://t.me/blindhub_audio_trainsim';
  async function ownerGiftCommand(chat, text) {
    const pv = /^\/giftpreview(@\w+)?\s*$/.test(text);
    const cf = text.match(/^\/giftconfirm(@\w+)?\s+(\d+)\s*$/);
    if (!pv && !cf) return false;
    const amt = cf ? Math.floor(Number(cf[2])) : 1100000;
    const all = await store.listUsers(100000);
    const already = !!(await store.getSetting(GIFT_FLAG));
    if (pv) {
      await out(chat, 'Gift preview\nUsers: ' + all.length + '\nAmount each: ' + amt + '\nTotal: ' + (all.length * amt) + '\nAlready sent: ' + (already ? 'yes' : 'no') + '\n\nTo send all: /giftconfirm ' + amt);
      return true;
    }
    if (!(amt > 0)) { await out(chat, 'Amount galat hai.'); return true; }
    if (already) { await out(chat, 'Gift pehle hi bhej diya gaya hai. Dobara nahin bhejenge.'); return true; }
    await store.setSetting(GIFT_FLAG, '1');
    let done = 0;
    for (const u of all) {
      try {
        await store.adjustBalance(u.id, amt);
        await store.pushInbox(u.id, 'New Year gift: ' + amt + ' game rupees added. ' + GIFT_MSG);
        done++;
      } catch (e) { console.error('gift fail', u.id, e && e.message); }
    }
    await store.addNotification(GIFT_MSG);
    await out(chat, 'Gift sent. Credited: ' + done + ' of ' + all.length + '. Amount each: ' + amt + '.');
    return true;
  }  async function ownerStaffCommand(chat, text) {
    if (/^\/issuecredentials(@\w+)?\s*$/.test(text)) {
      const id = crypto.randomBytes(33).toString('base64url'); const pw = crypto.randomBytes(12).toString('base64url');
      const h = auth.hashPassword(pw);
      const list = await staffList(); list.push({ id, salt: h.salt, hash: h.hash, chat: null, at: Date.now() }); await saveStaff(list);
      await out(chat, `नया एडमिन बना. ID: ${id}\n\nपासवर्ड: ${pw}\n\nयह पूरी पंक्ति एडमिन को दें, वह इसे बॉट को भेजेगा:\n/adminlogin ${id} ${pw}`);
      return true;
    }
    if (/^\/admins(@\w+)?\s*$/.test(text)) {
      const list = await staffList();
      await out(chat, list.length ? list.map((a, i) => `${i + 1}. ${a.id.slice(0, 6)} ${a.chat ? 'लॉगिन है' : 'अभी लॉगिन नहीं'}`).join('\n') + '\nहटाने के लिए: /revokeadmin नंबर' : 'कोई और एडमिन नहीं है.');
      return true;
    }
    const rv = /^\/revokeadmin(@\w+)?\s+(\d+)\s*$/.exec(text);
    if (rv) {
      const list = await staffList(); const i = Number(rv[2]) - 1;
      if (!list[i]) { await out(chat, 'इस नंबर का एडमिन नहीं है. /admins देखें.'); return true; }
      list.splice(i, 1); await saveStaff(list); await out(chat, 'एडमिन हटा दिया गया.');
      return true;
    }
    return false;
  }

async function handleUpdate(u) {
    if (u && u.callback_query) return handleCallback(u.callback_query);
    const m = u && u.message;
    if (!m || typeof m.text !== 'string' || !m.chat) return;
    const chat = m.chat.id;
    const text = m.text.trim();
    const admin = await getAdmin();
    const al = /^\/adminlogin(?:@\w+)?(?:\s+(\S+)(?:\s+(\S+))?)?\s*$/.exec(text);
    if (al) { await remove(chat, m.message_id); return void (await adminLogin(chat, al[1], al[2])); }

    // खिलाड़ी का Telegram जोड़ना: /link कोड, या ऐप के लिंक से /start link_कोड
    const lk = /^\/(?:link|start)\s+(?:link_)?([A-Za-z0-9]{6})\s*$/.exec(text);
    if (lk && ctl && typeof ctl.linkTelegram === 'function') {
      const nm = await ctl.linkTelegram(lk[1], chat, m.from && m.from.username);
      if (nm) return void (await out(chat, `${nm} का खाता इस Telegram से जुड़ गया. अब पासवर्ड भूलने पर कोड यहीं आएगा.`));
      return void (await out(chat, 'यह कोड सही नहीं है या समय निकल चुका है. ऐप में दोबारा कोड बनाइए.'));
    }

    // पासवर्ड वाला तरीक़ा: /start के बाद अगला संदेश पासवर्ड माना जाता है
    if (!admin && passHash && awaiting.has(String(chat)) && !text.startsWith('/')) {
      const now = Date.now();
      if (fails.until > now) {
        await remove(chat, m.message_id);
        return void (await out(chat, 'बहुत ग़लत कोशिशें हुईं. कुछ देर बाद फिर कोशिश कीजिए.'));
      }
      let good = false;
      try {
        const [salt, hash] = String(passHash).split(':');
        good = auth.verifyPassword(text, salt, hash);
      } catch (e) { good = false; }
      await remove(chat, m.message_id);          // पासवर्ड वाला संदेश चैट से हटा दो
      if (good) {
        awaiting.delete(String(chat));
        fails.n = 0;
        adminId = String(chat);
        await store.setSetting('adminChatId', adminId);
        return void (await out(chat, 'सही पासवर्ड. आप इस बॉट के एडमिन बन गए. यह चैट अब ताले में है, और किसी और के संदेश अनदेखे रहेंगे.\n\n' + HELP, KEYBOARD));
      }
      fails.n += 1;
      if (fails.n >= 5) { fails.n = 0; fails.until = now + 10 * 60 * 1000; }
      return void (await out(chat, 'पासवर्ड ग़लत है.'));
    }

    if (/^\/track(\s|$)/.test(text)) {
      const code = text.slice(6).trim().toUpperCase();
      const h = code ? await store.getSetting('help_' + code) : '';
      await out(chat, h ? 'Request ' + code + ': जाँच चल रही है.' : 'इस नंबर की कोई खुली request नहीं मिली.');
      return;
    }
    if (/^\/start(\s|$)/.test(text)) {
      const arg = text.slice(6).trim();
      if (admin) {
        if (String(admin) === String(chat)) await out(chat, 'आप एडमिन हैं. आदेशों के लिए /help भेजिए.');
        return;
      }
      if (arg === claimCode) {
        adminId = String(chat);
        await store.setSetting('adminChatId', adminId);
        await out(chat, 'आप इस बॉट के एडमिन बन गए. यह चैट अब ताले में है, और किसी और के संदेश अनदेखे रहेंगे.\n\n' + HELP, KEYBOARD);
      } else if (passHash) {
        awaiting.set(String(chat), Date.now());
        await out(chat, 'यह निजी बॉट है. एडमिन बनने के लिए अगले संदेश में एडमिन का पासवर्ड भेजिए.');
      } else {
        await out(chat, 'यह निजी बॉट है.');
      }
      return;
    }

    if (!admin) return;
    const isOwner = String(admin) === String(chat);
    if (!isOwner && !(await isStaff(chat))) return;
    if (isOwner && await ownerGiftCommand(chat, text)) return;
    if (isOwner && await ownerStaffCommand(chat, text)) return;
    if (!isOwner && /^\/(release|issuecredentials|revokeadmin|admins)\b/.test(text)) return void (await out(chat, 'यह आदेश सिर्फ़ मालिक के लिए है.'));

    // बटन वाला तरीक़ा: पहले बटन, फिर अगले संदेश में आईडी (और रकम)
    if (text === 'Allot Money') { pendingOp.set(String(chat), 'allot'); return void (await out(chat, 'ऐसे भेजिए: आईडी रकम\nउदाहरण: abcdefghijklmnop 5000', KEYBOARD)); }
    if (text === 'Reset Balance') { pendingOp.set(String(chat), 'reset'); return void (await out(chat, 'ऐसे भेजिए: आईडी [रकम]. रकम न दें तो 20000.', KEYBOARD)); }
  const pick = pendingPick.get(String(chat));
  if (pick && !text.startsWith('/')) {
    pendingPick.delete(String(chat));
    return void (await askConfirm(chat, pick, text));
  }
    const pt = pendingText.get(String(chat));
    if (pt) {
      pendingText.delete(String(chat));
      if (!text.startsWith('/')) {
        if (pt.kind === 'search') await searchPlayers(chat, text);
        else if (pt.kind === 'notify') await notifyOnePlayer(chat, pt.id, text);
        else if (pt.kind === 'notify_all') await handleUpdate({ message: { chat: { id: chat }, text: '/notify ' + text, message_id: 0 } });
        return void (await sendMenu(chat));
      }
    }
    const op = pendingOp.get(String(chat));
    if (op && !text.startsWith('/')) {
      pendingOp.delete(String(chat));
      const [pid, pamt] = text.split(/\s+/);
      await (op === 'allot' ? doAllot(chat, pid, pamt) : doReset(chat, pid, pamt));
      return void (await sendMenu(chat));
    }
    if (/^\/find(\s|$)/.test(text)) return void (await findPlayers(chat, text.replace(/^\/find\s*/, '')));
    if (/^\/ledger(\s|$)/.test(text)) return void (await showLedger(chat));    let cm;
    if ((cm = /^\/allot(?:@\w+)?\s+(\S+)\s+(\S+)/.exec(text))) return void (await doAllot(chat, cm[1], cm[2]));
    if (/^\/allot(\s|$)/.test(text)) return void (await out(chat, 'ऐसे लिखिए: /allot आईडी रकम', KEYBOARD));
    if ((cm = /^\/resetbalance(?:@\w+)?\s+(\S+)(?:\s+(\S+))?/.exec(text))) return void (await doReset(chat, cm[1], cm[2]));
    if (/^\/resetbalance(\s|$)/.test(text)) return void (await out(chat, 'ऐसे लिखिए: /resetbalance आईडी [रकम]', KEYBOARD));
    if ((cm = /^\/balance(?:@\w+)?\s+(\S+)/.exec(text))) {
      const id = await toId(cm[1]);
      const b = auth.isOurId(id) ? await store.getBalance(id) : null;
      return void (await out(chat, b === null ? 'ऐसा कोई खाता नहीं मिला.' : `बैलेंस: ${b}`));
    }

    if (/^\/help(\s|$)/.test(text)) return void (await out(chat, HELP, KEYBOARD));
    if (/^\/menu(\s|$)/.test(text)) return void (await out(chat, 'नीचे बटन दबाइए:', { reply_markup: MENU_BUTTONS }));

    if (/^\/stats(\s|$)/.test(text)) {
      const s = hub.summary();
      const users = await store.countUsers();
      const notifs = (await store.listNotifications()).length;
      return void (await out(chat,
        `अभी ऑनलाइन खिलाड़ी: ${s.online}\nखुले कमरे: ${s.openPublic}, कोड वाले कमरे: ${s.openPrivate}\n` +
        `चल रहे मैच: ${s.playing}\nइंतज़ार में खिलाड़ी: ${s.waiting}\nकुल खाते: ${users}\nसूचनाएँ: ${notifs}`));
    }

    if (/^\/notify(\s|$)/.test(text)) {
      const body = text.slice(7).trim();
      if (body.length < 2) return void (await out(chat, 'ऐसे लिखिए: /notify आपका संदेश'));
      if (body.length > 500) return void (await out(chat, 'सूचना 500 अक्षर से छोटी रखिए.'));
      await store.addNotification(body);
      return void (await out(chat, 'सूचना भेज दी गई. ऐप खुलते ही खिलाड़ियों को दिखेगी.'));
    }

    if (/^\/notifs(\s|$)/.test(text)) {
      const list = (await store.listNotifications(5));
      if (!list.length) return void (await out(chat, 'कोई सूचना नहीं है.'));
      return void (await out(chat, list.map((n, i) => `${i + 1}. ${n.text}`).join('\n')));
    }

    if (/^\/clearnotifs(\s|$)/.test(text)) {
      return void (await out(chat, 'क्या सारी सूचनाएँ मिटानी हैं? यह वापस नहीं आएँगी.', {
        reply_markup: { inline_keyboard: [[{ text: 'हाँ, सब मिटाओ', callback_data: 'clear_yes' }, { text: 'नहीं, रहने दो', callback_data: 'clear_no' }]] },
      }));
    }

    const nu = /^\/notifyuser\s+(\S+)\s+([\s\S]{2,300})$/.exec(text);
    if (nu) {
      const uid = await toId(nu[1]);
      const ok = auth.isOurId(uid) && (await store.pushInbox(uid, nu[2].trim()));
      if (ok && ctl && typeof ctl.notifyEmail === 'function') ctl.notifyEmail(uid, nu[2].trim());
      return void (await out(chat, ok ? 'खिलाड़ी को निजी सूचना भेज दी गई. ऐप खुलते ही दिखेगी.' : 'ऐसा कोई खाता नहीं मिला.'));
    }

    // निलंबन: /suspend नाम [दिन] [कारण]  (दिन न लिखें तो 1 दिन). सही समय बाद अपने-आप पुनः सक्रिय.
    const sus = /^\/suspend\s+(\S+)(?:\s+(\d{1,3}))?(?:\s+([\s\S]+))?$/.exec(text);
    if (sus && await ownerGuard(chat, sus[1])) return;
    if (sus && ctl && typeof ctl.suspend === 'function') {
      const id = await toId(sus[1]);
      if (!auth.isOurId(id)) return void (await out(chat, 'यह आईडी या यूज़रनेम नहीं मिला.'));
      const days = Math.max(1, Math.min(365, Number(sus[2] || 1)));
      const r = await ctl.suspend(id, days, (sus[3] || '').trim());
      if (!r) return void (await out(chat, 'यह खाता नहीं मिला या स्थायी रूप से प्रतिबंधित है.'));
      const rec = await store.getUser(id);
      return void (await out(chat, `${rec.name} को ${days} दिन के लिए रोका गया. पुनः सक्रिय होगा: ${new Date(r.until).toUTCString()}.`));
    }
    const pban = /^\/permaban\s+(\S+)(?:\s+([\s\S]+))?$/.exec(text);
    if (pban && await ownerGuard(chat, pban[1])) return;
    if (pban && ctl && typeof ctl.permaBan === 'function') {
      const id = await toId(pban[1]);
      if (!auth.isOurId(id)) return void (await out(chat, 'यह आईडी या यूज़रनेम नहीं मिला.'));
      const ok = await ctl.permaBan(id, (pban[2] || '').trim());
      const rec = await store.getUser(id);
      return void (await out(chat, ok ? `${rec.name} पर स्थायी प्रतिबंध लगा. यह वापस नहीं होगा.` : 'यह खाता नहीं मिला.'));
    }
    const ban = /^\/(ban|unban|unsuspend)\s+(\S+)/.exec(text);
    if (ban && await ownerGuard(chat, ban[2])) return;
    if (ban) {
      const id = await toId(ban[2]);
      if (!auth.isOurId(id)) return void (await out(chat, 'यह आईडी या यूज़रनेम नहीं मिला.'));
      const rec = await store.getUser(id);
      if (!rec) return void (await out(chat, 'ऐसा कोई खाता नहीं मिला.'));
      if (rec.permaBanned) return void (await out(chat, `${rec.name} पर स्थायी प्रतिबंध है. वह वापस नहीं हो सकता.`));
      const on = ban[1] === 'ban';
      if (!on && ctl && typeof ctl.reactivate === 'function') await ctl.reactivate(id); else await ctl.setBanned(id, on);
      return void (await out(chat, on ? `${rec.name} को रोक दिया गया.` : `${rec.name} को वापस खोल दिया गया.`));
    }

      const apv = /^\/approve\s+(\S+)\s*$/.exec(text);
      if (apv && ctl && typeof ctl.onApproval === 'function') {
        const id = await toId(apv[1]);
        if (!auth.isOurId(id)) return void (await out(chat, 'यह आईडी नहीं मिला.'));
        await store.updateUser(id, { approvalPending: false });
        ctl.onApproval(id);
        await store.pushInbox(id, 'आपका खाता मंज़ूर हो गया. अब आप खेल सकते हैं.');
        return void (await out(chat, 'खाता मंज़ूर कर दिया गया.'));
      }
      const vcmd = /^\/vehicle\s+(\S+)\s+(\d{1,6})\s*$/.exec(text);
    if (vcmd) {
      const cfg = JSON.parse((await store.getSetting('vehicleConfig')) || '{}');
      cfg[vcmd[1]] = { ...(cfg[vcmd[1]] || {}), price: Number(vcmd[2]) };
      await store.setSetting('vehicleConfig', JSON.stringify(cfg));
      return void (await out(chat, `${vcmd[1]} की कीमत ${vcmd[2]} गेम रुपये तय हुई.`));
    }
    // कस्टम रूट (कितना भी बड़ा): सादा टेक्स्ट में
    if (/^\/routeadd\s/i.test(text) || /^ROUTE:/m.test(text) && /^\/routeadd/i.test(text)) {
      const lines = text.split('\n').map((l) => l.trim()).filter(Boolean).slice(1);
      const get = (k) => { const l = lines.find((x) => x.toUpperCase().startsWith(k + ':')); return l ? l.slice(k.length + 1).trim() : ''; };
      const name = get('ROUTE'), from = get('FROM'), to = get('TO'), price = Number(get('PRICE'));
      const cnt = Number(get('STATIONS'));
      const stLines = lines.filter((x) => /,\s*-?\d+(\.\d+)?\s*$/.test(x) && !/^(ROUTE|FROM|TO|STATIONS|TRAINS|PRICE):/i.test(x));
      const stations = stLines.map((x) => { const i = x.lastIndexOf(','); return { name: x.slice(0, i).trim(), km: Number(x.slice(i + 1).trim()) }; });
      if (!name || !from || !to) return void (await out(chat, 'रूट में ROUTE, FROM और TO लिखना ज़रूरी है.'));
      if (stations.length < 2) return void (await out(chat, 'कम से कम 2 स्टेशन चाहिए.'));
      if (cnt !== stations.length) return void (await out(chat, `STATIONS ${cnt} लिखा है, पर ${stations.length} स्टेशन मिले.`));
      for (let i = 1; i < stations.length; i++) if (!(stations[i].km >= stations[i - 1].km)) return void (await out(chat, `दूरी घट रही है: ${stations[i].name}. सही क्रम में लिखिए.`));
      if (!(price >= 1 && price <= 100000)) return void (await out(chat, 'PRICE 1 से 100000 के बीच होना चाहिए.'));
      const routes = JSON.parse((await store.getSetting('routes')) || '{}');
      let n = 1; while (routes[`route_${n}`]) n++;
      const id = `route_${n}`;
      const trains = (lines.find((x) => x.toUpperCase().startsWith('TRAINS:')) || '').slice(7).trim();
      routes[id] = { name, from, to, price, active: true, trains, stations };
      await store.setSetting('routes', JSON.stringify(routes));
      const total = stations[stations.length - 1].km;
      return void (await out(chat, `रूट ${id} जुड़ गया: ${name}, ${stations.length} स्टेशन, ${total} किमी, कीमत ${price} गेम रुपये. चालू है.`));
    }
    if (/^\/routes\s*$/i.test(text)) {
      const routes = JSON.parse((await store.getSetting('routes')) || '{}');
      const rows = Object.entries(routes).map(([id, r]) => `${id}: ${r.name}, ${r.price} गेम रुपये, ${r.active ? 'चालू' : 'बंद'}, ${r.stations.length} स्टेशन`);
      return void (await out(chat, rows.length ? rows.join('\n') : 'अभी कोई रूट नहीं है.'));
    }
    const rpc = /^\/routeprice\s+(route_\d+)\s+(\d{1,6})\s*$/i.exec(text);
    if (rpc) {
      const routes = JSON.parse((await store.getSetting('routes')) || '{}');
      if (!routes[rpc[1]]) return void (await out(chat, 'ऐसा रूट नहीं मिला.'));
      routes[rpc[1]].price = Number(rpc[2]); await store.setSetting('routes', JSON.stringify(routes));
      return void (await out(chat, `${rpc[1]} की कीमत ${rpc[2]} गेम रुपये.`));
    }
    const ron = /^\/route(on|off)\s+(route_\d+)\s*$/i.exec(text);
    if (ron) {
      const routes = JSON.parse((await store.getSetting('routes')) || '{}');
      if (!routes[ron[2]]) return void (await out(chat, 'ऐसा रूट नहीं मिला.'));
      routes[ron[2]].active = ron[1].toLowerCase() === 'on'; await store.setSetting('routes', JSON.stringify(routes));
      return void (await out(chat, `${ron[2]} ${routes[ron[2]].active ? 'चालू' : 'बंद'} हुआ.`));
    }

    // दुकान चालू/बंद, कीमत, प्रोमो कोड (सिर्फ़ एडमिन)
    const shopCmd = /^\/shop\s+(on|off|status)\s*$/i.exec(text);
    if (shopCmd) {
      if (shopCmd[1].toLowerCase() !== 'status') await store.setSetting('shopOpen', shopCmd[1].toLowerCase() === 'on' ? '1' : '0');
      const open = (await store.getSetting('shopOpen')) === '1';
      return void (await out(chat, `दुकान अभी ${open ? 'खुली है' : 'बंद है'}.`));
    }
    const convCmd = /^\/convert\s+(on|off|status)\s*$/i.exec(text);
    if (convCmd) {
      if (convCmd[1].toLowerCase() !== 'status') await store.setSetting('convertOn', convCmd[1].toLowerCase() === 'on' ? '1' : '0');
      const on = (await store.getSetting('convertOn')) === '1';
      const rate = Number(await store.getSetting('coinRate')) || 5;
      return void (await out(chat, `सिक्का बदलना ${on ? 'चालू है' : 'बंद है'}. दर: 1 सिक्का = ${rate} गेम रुपये.`));
    }
    const rateCmd = /^\/rate\s+(\d{1,3})\s*$/.exec(text);
    if (rateCmd) {
      const r = Number(rateCmd[1]);
      if (r < 1 || r > 100) return void (await out(chat, 'दर 1 से 100 के बीच रखिए.'));
      await store.setSetting('coinRate', String(r));
      return void (await out(chat, `दर तय: 1 सिक्का = ${r} गेम रुपये.`));
    }
    const priceCmd = /^\/price\s+(\S+)\s+(\d{1,6})\s*$/.exec(text);
    if (priceCmd) {
      const prices = JSON.parse((await store.getSetting('prices')) || '{}');
      prices[priceCmd[1]] = Number(priceCmd[2]);
      await store.setSetting('prices', JSON.stringify(prices));
      return void (await out(chat, `${priceCmd[1]} की कीमत ${priceCmd[2]} गेम रुपये तय हुई.`));
    }
    const promoCmd = /^\/promo\s+([A-Za-z0-9_-]{3,20})\s+(\d{1,6})\s*$/.exec(text);
    if (promoCmd) {
      const amount = Number(promoCmd[2]);
      if (amount < 1 || amount > 100000) return void (await out(chat, 'रकम 1 से 100000 के बीच होनी चाहिए.'));
      const promos = JSON.parse((await store.getSetting('promos')) || '{}');
      promos[promoCmd[1].toUpperCase()] = amount;
      await store.setSetting('promos', JSON.stringify(promos));
      return void (await out(chat, `प्रोमो कोड ${promoCmd[1].toUpperCase()} बना: ${amount} गेम रुपये. एक खिलाड़ी एक बार ही इस्तेमाल कर सकता है.`));
    }
    const promoOff = /^\/promooff\s+(\S+)\s*$/.exec(text);
    if (promoOff) {
      const promos = JSON.parse((await store.getSetting('promos')) || '{}');
      delete promos[promoOff[1].toUpperCase()];
      await store.setSetting('promos', JSON.stringify(promos));
      return void (await out(chat, `प्रोमो कोड ${promoOff[1].toUpperCase()} बंद.`));
    }

    if (/^\/release(\s|$)/.test(text)) {
      adminId = null;
      await store.setSetting('adminChatId', null);
      return void (await out(chat, 'ताला खुल गया. नया एडमिन बनने के लिए /start भेजकर पासवर्ड भेजना होगा.'));
    }

    await out(chat, 'यह आदेश समझ नहीं आया. /help भेजिए.');
  }

  async function handleCallback(cb) {
    const admin = await getAdmin();
    const chat = cb.message && cb.message.chat && cb.message.chat.id;
    if (!admin || (String(admin) !== String(chat) && !(await isStaff(chat)))) return;
    const cc = /^c_(ok|no):(\w+)$/.exec(cb.data || '');
    if (cc) {
      const id = cc[2];
      const rec = await store.getUser(id);
      if (!rec) { await out(chat, 'यह खाता अब मौजूद नहीं है.'); return; }
      const ok = cc[1] === 'ok';
      await store.updateUser(id, { consent: ok ? 'approved' : 'none' });
      if (ctl && typeof ctl.onConsent === 'function') ctl.onConsent(id, ok ? 'approved' : 'none');
      await store.pushInbox(id, ok ? 'अभिभावक की सहमति मंज़ूर हो गई. आप खेल सकते हैं.' : 'अभिभावक की सहमति नामंज़ूर हुई. कृपया साफ़ आवाज़ में दोबारा रिकॉर्ड करके भेजिए.');
      await out(chat, ok ? `${rec.name} की सहमति मंज़ूर की गई.` : `${rec.name} की सहमति नामंज़ूर की गई, उन्हें सूचना भेज दी.`);
      return;
    }
    const ap = /^ap_(ok|no):(\w+)$/.exec(cb.data || '');
    if (ap) {
      const id = ap[2];
      const rec = await store.getUser(id);
      if (!rec) { await out(chat, 'Account not found.'); return; }
      if (ap[1] === 'ok') {
        await store.updateUser(id, { approvalPending: false });
        if (ctl && typeof ctl.onApproval === 'function') ctl.onApproval(id);
        await store.pushInbox(id, 'Your account is approved. You can play now.');
        await out(chat, rec.name + ' approved.');
      } else {
        await out(chat, rec.name + ' kept pending (not approved).');
      }
      return;
    }
    const pr = /^pr_(ok|no):(\w+)$/.exec(cb.data || '');
    if (pr) {
      const id = pr[2];
      const rec = await store.getUser(id);
      if (!rec) { await out(chat, 'Account not found.'); return; }
      if (pr[1] === 'ok') {
        if (ctl && ctl.resetApproved) ctl.resetApproved.set(id, { exp: Date.now() + 30 * 60000 });
        await store.pushInbox(id, 'Admin approved your password reset. Set a new password within 30 minutes.');
        await out(chat, rec.name + ': password reset approved (30 min window).');
      } else {
        await out(chat, rec.name + ': password reset rejected.');
      }
      return;
    }
    const hl = /^hlp_(ok|no):(HLP-[A-F0-9]{6})$/.exec(cb.data || '');
    if (hl) {
      const raw = await store.getSetting('help_' + hl[2]);
      if (!raw) { await out(chat, 'यह request मौजूद नहीं है या बंद हो चुकी है.'); return; }
      const h = JSON.parse(raw);
      await store.setSetting('help_' + hl[2], '');
      if (hl[1] === 'ok') {
        ctl.resetApproved.set(h.userId, { exp: Date.now() + 600000 });
        await store.pushInbox(h.userId, 'आपकी मदद request मंज़ूर हो गई है. अब नया पासवर्ड बनाएँ.');
        await out(chat, hl[2] + ' मंज़ूर. Request बंद और डेटा मिटा दिया गया.');
      } else await out(chat, hl[2] + ' नामंज़ूर. Request बंद और डेटा मिटा दिया गया.');
      return;
    }
    const pn = /^pin_(ok|no):(\w+)$/.exec(cb.data || '');
    if (pn && pn[1] === 'ok' && await ownerGuard(chat, pn[2])) return;
    if (pn) {
      const id = pn[2]; const rec = await store.getUser(id);
      if (!rec) { await out(chat, 'यह खाता मौजूद नहीं है.'); return; }
      if (pn[1] === 'ok') {
        await store.updateUser(id, { payHash: '', paySalt: '' });
        await store.pushInbox(id, 'आपका पेमेंट PIN रीसेट हो गया है. अब नया PIN बनाएँ.');
        await out(chat, rec.name + ' का PIN रीसेट कर दिया गया.');
      } else await out(chat, rec.name + ' की PIN रिक्वेस्ट नामंज़ूर की गई.');
      return;
    }
    const fp = /^f_pick:(\w+)$/.exec(cb.data || '');
    if (fp) {
      pendingPick.set(String(chat), fp[1]);
      const rec = await store.getUser(fp[1]);
      return void (await out(chat, `How much to add to ${rec ? rec.name : 'this player'}? Send a whole number (1 to ${MAX_ALLOT}).`));
    }
    const fo = /^f_ok:(\w+):(\d+)$/.exec(cb.data || '');
    if (fo) { await confirmAllot(chat, fo[1], Number(fo[2])); return void (await sendMenu(chat)); }
    if (cb.data === 'f_no') { pendingPick.delete(String(chat)); await out(chat, 'Cancelled. Nothing was added.'); return void (await sendMenu(chat)); }    if (cb.data === 'm_find') { pendingText.set(String(chat), { kind: 'search' }); return void (await out(chat, 'Send a letter (or the first few letters) of the player name.')); }
    if (cb.data === 'm_notify') { pendingText.set(String(chat), { kind: 'notify_all' }); return void (await out(chat, 'Send the notification text for all players (2 to 500 characters).')); }
    const vw = /^p_view:([^:]+)$/.exec(cb.data || '');
    if (vw) return void (await showPlayerPanel(chat, vw[1]));
    const pad = /^p_add:([^:]+)$/.exec(cb.data || '');
    if (pad) {
      if (await ownerGuard(chat, pad[1])) return void (await sendMenu(chat));
      const rec = await store.getUser(pad[1]);
      if (!rec) return void (await out(chat, 'This account no longer exists.'));
      pendingPick.set(String(chat), pad[1]);
      return void (await out(chat, 'How much to add to ' + rec.name + '? Send a whole number (1 to ' + MAX_ALLOT + ').'));
    }
    const pnt = /^p_notify:([^:]+)$/.exec(cb.data || '');
    if (pnt) {
      const rec = await store.getUser(pnt[1]);
      if (!rec) return void (await out(chat, 'This account no longer exists.'));
      pendingText.set(String(chat), { kind: 'notify', id: pnt[1] });
      return void (await out(chat, 'Send the notification text for ' + rec.name + ' (2 to 300 characters).'));
    }
    if (MENU_CMDS[cb.data]) {
      await handleUpdate({ message: { chat: { id: chat }, text: MENU_CMDS[cb.data], message_id: 0 } });
      await sendMenu(chat);
      return;
    }
    if (cb.data === 'clear_yes') {
      const n = await store.clearNotifications();
      await out(chat, `${n} सूचनाएँ मिटा दी गईं.`);
    } else if (cb.data === 'clear_no') {
      await out(chat, 'ठीक है, कुछ नहीं मिटाया.');
    }
  }

  return { handleUpdate, notifyAdmin, secret: secretFor(token), claimCode, sendTo, forwardFile, toId };
}

async function botUsername(token) {
  const res = await fetch(`https://api.telegram.org/bot${token}/getMe`);
  if (!res.ok) return null;
  const j = await res.json();
  return j && j.result && j.result.username ? j.result.username : null;
}

async function setupWebhook(token, publicUrl) {
  const secret = secretFor(token);
  const res = await fetch(`https://api.telegram.org/bot${token}/setWebhook`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ url: `${publicUrl.replace(/\/$/, '')}/tg/${secret}`, secret_token: secret, allowed_updates: ['message', 'callback_query'] }),
  });
  return res.ok;
}

module.exports = { createAdmin, setupWebhook, secretFor, botUsername };
