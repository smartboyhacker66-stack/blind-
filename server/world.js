'use strict';
// "The World of Glory" का ऑनलाइन रूप: 2-3 खिलाड़ी एक ही नक़्शे पर. सर्वर ही सच है (कोई भी क्लाइंट स्थिति नहीं बदल सकता).
// खेल का नियम वही है जो Android के WorldLogic.kt में है. दोनों जगह बदलाव एक साथ कीजिए.

const GOAL = 3000;
const HARD_GOAL = 8000;      // Kings of Mumbai: 8 km तक
const HARD_WAVE_STEP = 15;   // Kings of Mumbai: हर 20 मीटर पर दुश्मन
const REST_EVERY = 1000;     // हर इतने मीटर पर रेस्ट रूम (सुरक्षित क्षेत्र)
const REST_LEN = 500;        // रेस्ट रूम की लंबाई
const ZONE_LEN = 500;        // नक़्शा इतने-इतने मीटर के ज़ोन में बँटा है
const MAG = 8;
const STEP = 10;
const BIKE_STEP = 15;
const FIRE_RANGE = 40;
const CRASH = 0.03;
const GRANITE_MS = 3200;     // ग्रेनाइट की चेन: आवाज़ जितनी लंबी, उतनी देर में पूरा धमाका
const GRANITE_RANGE = 30;    // धमाके का दायरा (मीटर); विमान भी इसी दायरे में गिरता है
const TARGET_RANGE = 80;     // लॉक किए खिलाड़ी पर ग्रेनेड/चाकू कितनी दूर तक
const TICK_MS = 100;
const LOBBY_MS = 30000;      // मैच से पहले की लॉबी: इतने मिलीसेकंड सामान लीजिए
const LOBBY_TAKE_MAX = 10;   // एक बार में इतनी ही चीज़ें
const PLANE_STEP = 50;       // विमान हर tick (100 ms) में इतने मीटर आगे
const PLANE_POS_EVERY = 250; // हर इतने मीटर पर स्थिति की घोषणा
const PLANE_CRASH_DMG = 40;  // ग्रेनाइट से विमान गिरने पर सेहत की चोट
const TAKER_BASE = 50;       // Item Taker की बुनियादी कीमत (गेम रुपये)
const TAKER_MAX_SPEED = 100; // items per second
const TAKER_MAX_QTY = 999;
const FRIEND_KICK_DMG = 10;  // लड़ाई वाले ज़ोन में दोस्त को लात से चोट
const FRIEND_HUG_HEAL = 5;   // रेस्ट रूम में गले मिलने से सेहत
const MAX_HP = 100;
const MAX_PLAYERS = 3;
const MIN_PLAYERS = 2;
const IDLE_MS = 15 * 60 * 1000;
const LOG_KEEP = 400;
const MAX_CATCHUP = 1000;    // एक अनुरोध में अधिकतम tick (कमरे का समय आगे बढ़ाने के लिए)

function makeRng(seed) {
  let s = (seed >>> 0) || 0x9e3779b9;
  return function next() {
    s ^= s << 13; s >>>= 0;
    s ^= s >>> 17;
    s ^= s << 5; s >>>= 0;
    return s / 4294967296;
  };
}
const rint = (r, a, b) => a + Math.floor(r() * (b - a + 1));

function laneName(l, hi) {
  if (l < 0) return hi ? 'बाएँ' : 'left';
  if (l > 0) return hi ? 'दाएँ' : 'right';
  return hi ? 'बीच' : 'center';
}
// बैग की चीज़ें (AEROPLANE सिर्फ़ बैग में, लॉबी में नहीं)
const ITEMS = ['GRENADE', 'KNIFE', 'MEDKIT', 'MAGAZINE', 'GRANITE', 'AEROPLANE'];
const LOBBY_ITEMS = ['GRENADE', 'KNIFE', 'MEDKIT', 'MAGAZINE', 'GRANITE'];
const LOBBY_STOCK = { GRENADE: 30, KNIFE: 10, MEDKIT: 20, MAGAZINE: 40, GRANITE: 5 };
const ITEM_NAME = {
  GRENADE: ['grenade', 'ग्रेनेड'], KNIFE: ['knife', 'चाकू'], MEDKIT: ['medkit', 'मेडकिट'], MAGAZINE: ['magazine packet', 'मैगज़ीन पैकेट'],
  GRANITE: ['granite bomb of 38 packets', 'ग्रेनाइट बम, 38 पैकेट'], AEROPLANE: ['aeroplane', 'हवाई जहाज़'],
};
const FRIEND_ACTIONS = ['slap', 'kick', 'high_five', 'hug'];
// लॉबी में इतनी ही कार्रवाइयाँ चलती हैं
const LOBBY_OK = ['lobby_take', 'deploy_plane', 'zip', 'ripPacket', 'loadMag', 'repeat', 'where_plane'];

// ----- ज़ोन और रेस्ट रूम -----
function zoneIdx(pos) { return Math.floor(pos / ZONE_LEN); }
function isRestPos(pos) { return pos >= REST_EVERY && (pos % REST_EVERY) < REST_LEN; }
// ज़ोन का नाम: रेस्ट रूम "Rest Room", बाक़ी "Zone N (a-b m)" (N = ज़ोन का क्रम, 1 से)
function zoneNames(pos) {
  if (isRestPos(pos)) return { en: 'Rest Room', hi: 'रेस्ट रूम' };
  const i = zoneIdx(pos);
  const a = i * ZONE_LEN, b = a + ZONE_LEN;
  return { en: `Zone ${i + 1} (${a}-${b} m)`, hi: `ज़ोन ${i + 1} (${a}-${b} m)` };
}
// दुश्मन रेस्ट रूम में पैदा नहीं होता: वहाँ पड़े तो रेस्ट रूम के बाद का पहला मीटर
function nonRestSpawn(at) { return isRestPos(at) ? Math.floor(at / REST_EVERY) * REST_EVERY + REST_LEN : at; }

// एकल नियम: उड़ता विमान ज़मीनी हमलों (गोली, ग्रेनेड, चाकू, दुश्मन, दानव, दोस्त) से सुरक्षित है.
// केवल ग्रेनाइट धमाका विमान गिरा सकता है; उसकी जाँच resolveGranite में अलग से होती है.
function planeImmune(p, source) { return !!p.flying && source !== 'granite'; }

// Item Taker की कार्रवाई की जाँच (सर्वर भी यही इस्तेमाल करता है). सही हो तो सामान्य रूप लौटता है.
function validateTaker(speed, quantities) {
  if (typeof speed !== 'number' || !Number.isInteger(speed) || speed < 1 || speed > TAKER_MAX_SPEED) return { error: 'bad_speed' };
  if (!quantities || typeof quantities !== 'object' || Array.isArray(quantities)) return { error: 'bad_quantities' };
  for (const k of Object.keys(quantities)) if (!LOBBY_ITEMS.includes(k)) return { error: 'bad_quantities' };
  const q = {};
  for (const k of LOBBY_ITEMS) {
    const v = quantities[k] === undefined ? 0 : quantities[k];
    if (typeof v !== 'number' || !Number.isInteger(v) || v < 0 || v > TAKER_MAX_QTY) return { error: 'bad_quantities' };
    q[k] = v;
  }
  return { speed, quantities: q };
}
const takerPrice = (speed) => TAKER_BASE + speed;

function makeTaker(cfg) {
  if (!cfg) return null;
  const v = validateTaker(cfg.speed, cfg.quantities);
  if (v.error) return null;
  const need = {}, got = {};
  for (const k of LOBBY_ITEMS) { need[k] = v.quantities[k]; got[k] = 0; }
  return { speed: v.speed, need, got, credit: 0 };
}

class WorldRoom {
  constructor({ code, hard, seed, hostId, hostName, now, hostExtra, hostTaker }) {
    this.code = code;
    this.hard = !!hard;
    this.seed = (seed >>> 0) || 1;
    this.rnd = makeRng(this.seed);
    this.hostId = hostId;
    this.players = new Map();          // id -> खिलाड़ी की स्थिति
    this.started = false;
    this.over = false;
    this.winnerId = null;
    this.king = false;
    this.timeMs = 0;
    this.ticks = 0;
    this.lastNow = now;
    this.touched = now;
    this.goal = this.hard ? HARD_GOAL : GOAL;
    this.lobby = { active: false, leftMs: 0 };   // मैच से पहले की लॉबी
    this.stock = { ...LOBBY_STOCK };            // लॉबी का सामान (सबके लिए एक)
    this.granitePending = [];          // चल रहे ग्रेनाइट धमाके
    this.enemies = [];                 // सबके लिए साझा दुश्मन
    this.nextWave = 0;                 // पहली लहर मैच शुरू होते ही, पहले मीटर से
    this.waveNo = 0;
    this.monster = this.hard
      ? { at: this.goal + 80, lane: rint(this.rnd, -1, 1), hp: 6, dmg: 15, cd: new Map() }
      : { at: this.goal - 250, lane: rint(this.rnd, -1, 1), hp: 3, dmg: 8, cd: new Map() };
    this.log = [];
    this.seq = 0;
    this.addPlayer(hostId, hostName, hostExtra, hostTaker);
  }

  addPlayer(id, name, extra, taker) {
    const bag = { GRENADE: 0, KNIFE: 0, MEDKIT: 0, MAGAZINE: 4, GRANITE: 0, AEROPLANE: 0 };
    for (const k of ITEMS) bag[k] += Math.max(0, Math.floor(Number((extra || {})[k]) || 0));
    this.players.set(id, {
      id, name, pos: 0, lane: 0, hp: MAX_HP, mag: 0, packet: 0, zipped: true,
      riding: false, bikeOwned: false, inRest: false, alive: true, trappedUntil: 0,
      bag,
      flying: false, planeShotDown: false, lastZone: -1, lastBucket: -1, lastAnn: null,
      friend: null,                    // दोस्त वाला चुनाव (खिलाड़ी का id)
      taker: makeTaker(taker),         // Item Taker की सेटिंग (लॉबी में चलती है)
      target: null, cd: new Map(), enemyWarn: new Set(),
    });
  }

  alivePlayers() { return [...this.players.values()].filter((p) => p.alive); }

  emit(to, en, hi, sound, pan) {
    this.seq += 1;
    this.log.push({ seq: this.seq, to: to || null, en, hi, sound: sound || null, pan: pan || 0 });
    if (this.log.length > LOG_KEEP) this.log.splice(0, this.log.length - LOG_KEEP);
  }

  // ----- समय आगे बढ़ाना (हर अनुरोध पर, बीते समय के हिसाब से) -----
  advance(now) {
    if (!this.started || this.over) { this.lastNow = now; return; }
    let steps = Math.floor((now - this.lastNow) / TICK_MS);
    if (steps <= 0) return;
    if (steps > MAX_CATCHUP) steps = MAX_CATCHUP;
    for (let i = 0; i < steps && !this.over; i++) this.step(TICK_MS);
    this.lastNow += steps * TICK_MS;
    if (this.over) this.lastNow = now;
  }

  step(dt) {
    this.timeMs += dt;
    this.ticks += 1;
    if (this.lobby.active) { this.lobbyStep(dt); return; }   // लॉबी में कोई नहीं चलता
    this.resolveGranite();

    // विमान: अपने-आप आगे, हर tick PLANE_STEP मीटर
    for (const p of this.alivePlayers()) if (p.flying) this.flyStep(p);

    // रेस्ट रूम की स्थिति और सेहत
    for (const p of this.alivePlayers()) {
      if (p.hp <= 0) continue;
      const nowRest = isRestPos(p.pos);
      if (!p.flying) {
        if (nowRest && !p.inRest) this.emit(p.id, 'Rest room. Calm music. You can heal here.', 'रेस्ट रूम. शांत धुन बज रही है. यहाँ आप आराम से ठीक हो सकते हैं.', 'heal');
        if (!nowRest && p.inRest) this.emit(p.id, 'You left the rest room. Danger zone again.', 'आप रेस्ट रूम से बाहर आ गए. अब ख़तरे का इलाक़ा है.');
      }
      p.inRest = nowRest;
      if (p.inRest && p.hp < MAX_HP && this.ticks % 3 === 0) p.hp = Math.min(MAX_HP, p.hp + 1);
    }

    // दुश्मन: आगे की चेतावनी और हमला (हर खिलाड़ी के लिए अलग). विमान और रेस्ट रूम सुरक्षित.
    for (const e of this.enemies) {
      if (e.hp <= 0) continue;
      for (const p of this.alivePlayers()) {
        const d = e.at - p.pos;
        if (!p.enemyWarn.has(e) && d >= 1 && d <= 120) {
          p.enemyWarn.add(e);
          this.emit(p.id, `Enemy ahead, ${laneName(e.lane, false)} lane.`, `आगे दुश्मन है, ${laneName(e.lane, true)} लेन में.`, 'ping', e.lane * 0.8);
        }
        const cd = p.cd.get(e) || 0;
        if (cd > 0) p.cd.set(e, cd - 1);
        if (p.lane === e.lane && d >= 0 && d <= 8 && cd <= 0 && !planeImmune(p, 'enemy') && !isRestPos(p.pos)) {
          p.hp -= 8;
          p.cd.set(e, 10);
          this.emit(p.id, `Enemy hit you! Health ${p.hp}.`, `दुश्मन ने वार किया! सेहत ${p.hp}.`, 'thud');
        }
      }
    }
    this.enemies = this.enemies.filter((e) => e.hp > 0);

    // मॉन्स्टर: रडार, पीछा, लेन बदलना, हमला
    const m = this.monster;
    if (m) {
      const alive = this.alivePlayers();
      if (alive.length) {
        const near = alive.reduce((a, b) => (Math.abs(m.at - a.pos) <= Math.abs(m.at - b.pos) ? a : b));
        const dist = m.at - near.pos;
        if (dist >= 1 && dist <= 400 && this.ticks % 20 === 0) {
          for (const p of alive) {
            const dp = m.at - p.pos;
            if (dp < 1 || dp > 400) continue;
            if (dp < 150) this.emit(p.id, 'Monster close!', 'दानव पास है!', 'ping', m.lane * 0.8);
            else this.emit(p.id, 'Monster far.', 'दानव दूर है.', 'ping');
          }
        }
        if (dist >= 9 && dist <= 400 && this.ticks % 2 === 0) m.at -= 1;
        if (this.ticks % 40 === 0 && this.rnd() < 1 / 3) m.lane = rint(this.rnd, -1, 1);
        for (const p of alive) {
          const cd = m.cd.get(p.id) || 0;
          if (cd > 0) m.cd.set(p.id, cd - 1);
          const dp = m.at - p.pos;
          if (p.lane === m.lane && dp >= 0 && dp <= 10 && cd <= 0 && !planeImmune(p, 'monster') && !isRestPos(p.pos)) {
            p.hp -= m.dmg;
            m.cd.set(p.id, 12);
            this.emit(p.id, `Monster attacked! Health ${p.hp}.`, `दानव ने हमला किया! सेहत ${p.hp}.`, 'groan');
          }
        }
      }
    }

    // लहरें: मैच की शुरुआत में ही, पहले मीटर से. हार्ड में ज़्यादा और पास-पास
    const maxPos = this.alivePlayers().reduce((a, p) => Math.max(a, p.pos), 0);
    if (maxPos < this.goal && maxPos >= this.nextWave) {
      const count = this.hard ? 2 : 1;
      for (let i = 0; i < count; i++) this.enemies.push({ at: nonRestSpawn(maxPos + 60 + rint(this.rnd, 0, 149)), lane: rint(this.rnd, -1, 1), hp: 2, cd: new Map() });
      this.waveNo += 1;
      if (this.hard && this.waveNo % 10 === 1) this.emit(null, 'Enemies are coming, keep moving!', 'दुश्मन आ रहे हैं, चलते रहिए!', 'horn');
      this.nextWave = maxPos + (this.hard ? HARD_WAVE_STEP : 500);
    }

    for (const p of this.alivePlayers()) if (p.hp <= 0) this.eliminate(p);
    this.checkEnd();
  }

  // ----- लॉबी -----
  lobbyStep(dt) {
    for (const p of this.players.values()) if (p.alive && p.taker) this.takerTick(p, dt);
    this.lobby.leftMs -= dt;
    if (this.lobby.leftMs <= 0) this.endLobby();
  }

  // Item Taker: speed आइटम प्रति सेकंड. credit में 1000 = एक आइटम (dt मिलीसेकंड में speed*dt जुड़ता है).
  takerTick(p, dt) {
    const t = p.taker;
    t.credit += t.speed * dt;
    while (t.credit >= 1000) {
      const item = LOBBY_ITEMS.find((i) => t.got[i] < t.need[i] && this.stock[i] > 0);
      if (!item) { t.credit = 0; break; }
      t.credit -= 1000;
      t.got[item] += 1;
      p.bag[item] += 1;
      this.stock[item] -= 1;
    }
  }

  endLobby() {
    this.lobby.active = false;
    this.lobby.leftMs = 0;
    this.stock = { GRENADE: 0, KNIFE: 0, MEDKIT: 0, MAGAZINE: 0, GRANITE: 0 };   // बचा सामान हटा दिया जाता है
    for (const p of this.players.values()) {
      if (!p.taker) continue;
      const parts = LOBBY_ITEMS.filter((i) => p.taker.got[i] > 0).map((i) => `${p.taker.got[i]} ${ITEM_NAME[i][0]}`);
      if (parts.length) this.emit(p.id, `Item taker collected: ${parts.join(', ')}.`, `आइटम टेकर ने लिया: ${LOBBY_ITEMS.filter((i) => p.taker.got[i] > 0).map((i) => `${p.taker.got[i]} ${ITEM_NAME[i][1]}`).join(', ')}.`, 'pickup');
    }
    this.emit(null, 'The lobby is closed. The match starts now. Good luck.', 'लॉबी बंद. खेल अभी शुरू होता है. शुभकामनाएँ.', 'horn');
    for (const p of this.alivePlayers()) if (p.flying) this.planeZoneAnn(p);
  }

  // ----- विमान -----
  // खिलाड़ी की स्थिति बदलने का एक ही रास्ता: ज़ोन बदले तो उसके दोस्त-निशाने साफ़
  setPos(p, np) {
    const before = zoneIdx(p.pos);
    p.pos = np;
    if (zoneIdx(np) !== before) this.dropFriendTargetsOf(p);
  }

  flyStep(p) {
    const prev = p.pos;
    const np = Math.min(this.goal, p.pos + PLANE_STEP);
    if (np === prev) return;
    this.setPos(p, np);
    if (zoneIdx(np) !== p.lastZone) this.planeZoneAnn(p);
    else if (Math.floor(np / PLANE_POS_EVERY) !== p.lastBucket) this.planePosAnn(p);
    for (const e of this.enemies) {
      if (e.hp > 0 && e.at > prev && e.at <= np) {
        this.planeAnn(p, `Enemy passed below you, ${laneName(e.lane, false)} lane.`, `दुश्मन आपके नीचे से निकला, ${laneName(e.lane, true)} लेन में.`, 'ping', e.lane * 0.8);
      }
    }
  }

  planeZoneAnn(p) {
    p.lastZone = zoneIdx(p.pos);
    p.lastBucket = Math.floor(p.pos / PLANE_POS_EVERY);
    const z = zoneNames(p.pos);
    const a = zoneIdx(p.pos) * ZONE_LEN, b = a + ZONE_LEN;
    const below = this.enemies.filter((e) => e.hp > 0 && e.at >= a && e.at < b).length;
    this.planeAnn(p, `Plane over ${z.en}. Direction forward. ${below} enemies below.`, `विमान ${z.hi} के ऊपर. दिशा आगे. नीचे ${below} दुश्मन.`, 'ping');
  }

  planePosAnn(p) {
    p.lastBucket = Math.floor(p.pos / PLANE_POS_EVERY);
    const z = zoneNames(p.pos);
    this.planeAnn(p, `Plane at ${p.pos} metres, ${z.en}. Direction forward.`, `विमान ${p.pos} मीटर पर, ${z.hi}. दिशा आगे.`, 'tick');
  }

  // घोषणा: खिलाड़ी को भेजी जाती है और "दोहराओ" के लिए याद रखी जाती है
  planeAnn(p, en, hi, sound, pan) {
    p.lastAnn = { en, hi, sound: sound || null, pan: pan || 0 };
    this.emit(p.id, en, hi, sound, pan);
  }

  // ग्रेनाइट से गिरा विमान: खिलाड़ी वहीं क्रैश-लैंड, विमान ख़त्म, चोट लगती है
  shootDown(p) {
    p.flying = false;
    p.planeShotDown = true;
    p.hp -= PLANE_CRASH_DMG;
    this.dropFriendTargetsOf(p);
    this.emit(p.id, `Granite shot your plane down! You crash-landed. Health ${Math.max(0, p.hp)}.`, `ग्रेनाइट ने विमान गिरा दिया! आप क्रैश-लैंड हुए. सेहत ${Math.max(0, p.hp)}.`, 'crash');
    this.emit(null, `${p.name}'s plane was shot down.`, `${p.name} का विमान गिरा.`, 'boom');
    if (p.hp <= 0) this.eliminate(p);
  }

  // जब खिलाड़ी (या उसका निशाना दोस्त) उतरे या ज़ोन बदले, उसे निशाना बनाने वालों का चुनाव साफ़
  dropFriendTargetsOf(p) {
    for (const q of this.players.values()) {
      if (q.friend === p.id) {
        q.friend = null;
        this.emit(q.id, `Your friend ${p.name} moved. Friend target cleared.`, `आपके दोस्त ${p.name} हिले. दोस्त का निशाना हटा दिया गया.`, 'empty');
      }
    }
  }

  // ----- मैच का अंत -----
  eliminate(p) {
    if (!p.alive) return;
    p.alive = false;
    p.hp = 0;
    this.emit(p.id, 'You were defeated. You are watching now.', 'आप हार गए. अब आप देख रहे हैं.', 'groan');
    this.emit(null, `${p.name} was defeated.`, `${p.name} हार गया.`, 'groan');
  }

  checkEnd() {
    if (this.over) return;
    const reached = [...this.players.values()].find((p) => p.alive && p.pos >= this.goal && (!this.hard || this.monster === null));
    if (reached) return this.finish(reached, this.hard);
    const alive = this.alivePlayers();
    if (this.players.size >= MIN_PLAYERS && alive.length === 1) return this.finish(alive[0], false);
    if (alive.length === 0) {
      this.over = true;
      this.emit(null, 'Nobody survived. Game over.', 'कोई नहीं बचा. खेल ख़त्म.', 'groan');
    }
  }

  finish(winner, king) {
    this.over = true;
    this.winnerId = winner.id;
    this.king = !!king;
    const en = king ? `${winner.name} is the King of Mumbai! Winner.` : `${winner.name} wins!`;
    const hi = king ? `${winner.name} मुंबई के राजा बने! विजेता.` : `${winner.name} जीत गया!`;
    this.emit(null, en, hi, 'win');
  }

  // ----- खिलाड़ी की कार्रवाइयाँ -----
  act(userId, action, arg, now) {
    this.advance(now);
    this.touched = now;
    const p = this.players.get(userId);
    if (!p) return { error: 'not_in_room' };
    if (!this.started) return { error: 'not_started' };
    if (this.over) return { error: 'over' };
    if (!p.alive) return { error: 'eliminated' };
    if (p.trappedUntil > this.timeMs) return { error: 'trapped' };
    const fn = this[`a_${action}`];
    if (typeof fn !== 'function') return { error: 'bad_action' };
    if (this.lobby.active && !LOBBY_OK.includes(action)) return { error: 'lobby' };
    fn.call(this, p, arg);
    if (this.over === false) this.checkEnd();
    return { ok: true };
  }

  a_forward(p) {
    if (p.flying) return this.emit(p.id, 'The plane moves on its own. Land to walk.', 'विमान अपने-आप चलता है. पैदल चलने के लिए उतरिए.', 'empty');
    if (p.riding && this.rnd() < CRASH) {
      p.hp -= 20;
      p.riding = false;
      this.emit(p.id, `Bike crashed! Glass shattered. Health ${p.hp}.`, `बाइक गिर गई! शीशा टूटा. सेहत ${p.hp}.`, 'crash');
      if (p.hp <= 0) this.eliminate(p);
      return;
    }
    this.setPos(p, Math.min(this.goal, p.pos + (p.riding ? BIKE_STEP : STEP)));
    this.emit(p.id, p.riding ? 'Bike moving' : 'Step', p.riding ? 'बाइक चल रही है' : 'क़दम', p.riding ? 'fuel' : 'step');
  }

  a_backward(p) {
    if (p.flying) return this.emit(p.id, 'The plane moves on its own. Land to walk.', 'विमान अपने-आप चलता है. पैदल चलने के लिए उतरिए.', 'empty');
    p.riding = false;
    this.setPos(p, Math.max(0, p.pos - STEP));
    this.emit(p.id, 'Backward', 'पीछे');
  }

  a_turnLeft(p) { this.turn(p, -1); }
  a_turnRight(p) { this.turn(p, 1); }
  turn(p, d) {
    const nl = Math.max(-1, Math.min(1, p.lane + d));
    if (nl === p.lane) { this.emit(p.id, 'Lane edge reached', 'लेन की आख़िरी हद', 'empty'); return; }
    p.lane = nl;
    this.emit(p.id, `Lane ${laneName(nl, false)}`, `${laneName(nl, true)} लेन`, 'swish', nl * 0.8);
  }

  a_ripPacket(p) {
    if (p.packet === 1) return this.emit(p.id, 'Already open. Load it now.', 'पैकेट पहले से खुला है. अब लोड कीजिए.');
    if (p.bag.MAGAZINE <= 0) return this.emit(p.id, 'No magazine packet.', 'कोई मैगज़ीन पैकेट नहीं है.', 'empty');
    p.bag.MAGAZINE -= 1;
    p.packet = 1;
    this.emit(p.id, 'Packet ripped open. Now load the magazine.', 'पैकेट फाड़ा गया. अब मैगज़ीन लोड कीजिए.', 'tick');
  }

  a_loadMag(p) {
    if (p.packet !== 1) return this.emit(p.id, 'Rip a packet first.', 'पहले पैकेट फाड़िए.', 'empty');
    p.mag = MAG;
    p.packet = 0;
    this.emit(p.id, `Magazine loaded, ${MAG} rounds.`, `मैगज़ीन लोड हुई, ${MAG} गोलियाँ.`, 'reload');
  }

  a_zip(p) { p.zipped = true; this.emit(p.id, 'Bag zipped and locked.', 'बैग की चेन बंद और लॉक.', 'click'); }

  a_ride(p) {
    if (p.flying) return this.emit(p.id, 'You are flying. Land first.', 'आप विमान में उड़ रहे हैं. पहले उतरिए.', 'empty');
    if (!p.bikeOwned) return this.emit(p.id, 'No bike yet.', 'अभी बाइक नहीं है.');
    p.riding = !p.riding;
    if (p.riding) this.emit(p.id, 'Bike started', 'बाइक स्टार्ट', 'fuel');
    else this.emit(p.id, 'Bike stopped', 'बाइक रुकी');
  }

  a_medkit(p) {
    if (p.bag.MEDKIT <= 0) return this.emit(p.id, 'No medkit.', 'कोई मेडकिट नहीं है.', 'empty');
    if (p.hp >= MAX_HP) return this.emit(p.id, 'Health is full.', 'सेहत पूरी है.');
    p.bag.MEDKIT -= 1;
    p.hp = Math.min(MAX_HP, p.hp + 35);
    this.emit(p.id, `Medkit used. Health ${p.hp}.`, `मेडकिट लगाई. सेहत ${p.hp}.`, 'heal');
  }

  // ----- लॉबी: सामान लेना -----
  // arg = { item, count } (count 1 से 10, डिफ़ॉल्ट 1). पहले आओ, पहले पाओ.
  a_lobby_take(p, arg) {
    if (!this.lobby.active) return this.emit(p.id, 'The lobby is closed.', 'लॉबी बंद हो चुकी है.', 'empty');
    const a = arg || {};
    const item = String(a.item || '');
    if (!LOBBY_ITEMS.includes(item)) return this.emit(p.id, 'Unknown lobby item.', 'लॉबी में ऐसी चीज़ नहीं है.', 'empty');
    const cnt = a.count === undefined ? 1 : a.count;
    if (typeof cnt !== 'number' || !Number.isInteger(cnt) || cnt < 1 || cnt > LOBBY_TAKE_MAX) {
      return this.emit(p.id, `You can take 1 to ${LOBBY_TAKE_MAX} at a time.`, `एक बार में 1 से ${LOBBY_TAKE_MAX} तक ले सकते हैं.`, 'empty');
    }
    if (this.stock[item] <= 0) return this.emit(p.id, 'Stock finished', 'स्टॉक ख़त्म', 'empty');
    const n = Math.min(cnt, this.stock[item]);
    this.stock[item] -= n;
    p.bag[item] += n;
    this.emit(p.id, `Took ${n} ${ITEM_NAME[item][0]}.`, `${n} ${ITEM_NAME[item][1]} लिए.`, 'pickup');
    if (n < cnt) this.emit(p.id, 'Stock finished', 'स्टॉक ख़त्म', 'empty');
  }

  // ----- विमान की कार्रवाइयाँ -----
  a_deploy_plane(p) {
    if (p.flying) return this.emit(p.id, 'You are already flying.', 'आप पहले से उड़ रहे हैं.', 'empty');
    if (p.bag.AEROPLANE <= 0) return this.emit(p.id, 'No plane in your bag.', 'बैग में कोई विमान नहीं है.', 'empty');
    p.bag.AEROPLANE -= 1;
    p.flying = true;
    p.planeShotDown = false;
    p.lastZone = -1;
    if (this.lobby.active) return this.emit(p.id, 'Plane is ready. It takes off when the match starts.', 'विमान तैयार है. खेल शुरू होते ही उड़ान भरेगा.', 'spinner');
    this.planeZoneAnn(p);
  }

  a_land(p) {
    if (!p.flying) return this.emit(p.id, 'You are not flying.', 'आप विमान में नहीं हैं.', 'empty');
    p.flying = false;
    p.inRest = isRestPos(p.pos);
    if (p.inRest) this.emit(p.id, `You landed in the Rest Room at ${p.pos} metres. You are safe here.`, `आप ${p.pos} मीटर पर रेस्ट रूम में उतरे. यहाँ आप सुरक्षित हैं.`, 'spinner');
    else {
      const z = zoneNames(p.pos);
      this.emit(p.id, `You landed in ${z.en}, at ${p.pos} metres. Danger zone.`, `आप ${z.hi} में, ${p.pos} मीटर पर उतरे. ख़तरे का इलाक़ा है.`, 'spinner');
    }
    p.friend = null;
    this.dropFriendTargetsOf(p);
  }

  a_repeat(p) {
    const la = p.lastAnn;
    if (!la) return this.emit(p.id, 'Nothing to repeat yet.', 'अभी दोहराने के लिए कुछ नहीं है.', 'empty');
    this.emit(p.id, la.en, la.hi, la.sound, la.pan);
  }

  a_where_plane(p) {
    if (!p.flying) return this.emit(p.id, 'You are not in the plane.', 'आप विमान में नहीं हैं.', 'empty');
    const z = zoneNames(p.pos);
    this.emit(p.id, `Plane at ${p.pos} metres, ${z.en}. Direction forward.`, `विमान ${p.pos} मीटर पर, ${z.hi}. दिशा आगे.`, 'tick');
  }

  // ----- दोस्त -----
  // दोस्त वही जो इस कमरे में हो, ज़मीन पर हो और उसी ज़ोन में
  friendOk(p, t) {
    return !!t && t.alive && t.id !== p.id && !p.flying && !t.flying && zoneIdx(t.pos) === zoneIdx(p.pos);
  }

  // arg = { target } (खिलाड़ी का id) या सीधे id
  a_target_friend(p, arg) {
    const tid = typeof arg === 'object' && arg ? String(arg.target || '') : String(arg || '');
    const t = this.players.get(tid);
    if (!this.friendOk(p, t)) return this.emit(p.id, 'No friend here.', 'यहाँ कोई दोस्त नहीं है.', 'empty');
    p.friend = t.id;
    this.emit(p.id, `Friend chosen: ${t.name}.`, `दोस्त चुना गया: ${t.name}.`, 'ping');
    this.emit(t.id, `${p.name} chose you as a friend.`, `${p.name} ने आपको दोस्त चुना.`, 'ping');
  }

  // arg = { target, action }; action: slap, kick, high_five, hug
  a_friend_action(p, arg) {
    const a = arg || {};
    const kind = String(a.action || '');
    if (!FRIEND_ACTIONS.includes(kind)) return this.emit(p.id, 'Unknown friend action.', 'यह दोस्ती वाली कार्रवाई नहीं है.', 'empty');
    const t = this.players.get(String(a.target || ''));
    if (!this.friendOk(p, t)) return this.emit(p.id, 'No friend here.', 'यहाँ कोई दोस्त नहीं है.', 'empty');
    const rest = isRestPos(p.pos);
    if (kind === 'slap') {
      this.emit(p.id, `You slapped ${t.name} playfully.`, `आपने ${t.name} को प्यार से थप्पड़ मारा.`, 'swish');
      this.emit(t.id, `${p.name} slapped you playfully.`, `${p.name} ने आपको प्यार से थप्पड़ मारा.`, 'thud');
    } else if (kind === 'kick') {
      if (rest) {
        this.emit(p.id, `You kicked ${t.name} playfully. No harm in the rest room.`, `आपने ${t.name} को हल्की लात मारी. रेस्ट रूम में कोई चोट नहीं.`, 'thud');
        this.emit(t.id, `${p.name} kicked you playfully. No harm in the rest room.`, `${p.name} ने आपको हल्की लात मारी. रेस्ट रूम में कोई चोट नहीं.`, 'thud');
      } else {
        t.hp -= FRIEND_KICK_DMG;
        this.emit(p.id, `You kicked ${t.name}. Their health ${Math.max(0, t.hp)}.`, `आपने ${t.name} को लात मारी. उनकी सेहत ${Math.max(0, t.hp)}.`, 'thud');
        this.emit(t.id, `${p.name} kicked you! Health ${Math.max(0, t.hp)}.`, `${p.name} ने आपको लात मारी! सेहत ${Math.max(0, t.hp)}.`, 'thud');
        if (t.hp <= 0) this.eliminate(t);
      }
    } else if (kind === 'high_five') {
      this.emit(p.id, `High five with ${t.name}!`, `${t.name} के साथ हाई-फ़ाइव!`, 'ding');
      this.emit(t.id, `${p.name} gave you a high five!`, `${p.name} ने आपको हाई-फ़ाइव दिया!`, 'ding');
    } else {
      if (rest && t.hp < MAX_HP) {
        t.hp = Math.min(MAX_HP, t.hp + FRIEND_HUG_HEAL);
        this.emit(p.id, `You hugged ${t.name}. Their health ${t.hp}.`, `आपने ${t.name} को गले लगाया. उनकी सेहत ${t.hp}.`, 'ding');
        this.emit(t.id, `${p.name} hugged you. Health ${t.hp}.`, `${p.name} ने आपको गले लगाया. सेहत ${t.hp}.`, 'ding');
      } else {
        this.emit(p.id, `You hugged ${t.name}.`, `आपने ${t.name} को गले लगाया.`, 'ding');
        this.emit(t.id, `${p.name} hugged you.`, `${p.name} ने आपको गले लगाया.`, 'ding');
      }
    }
  }

  // निशाना लगाना: दूसरे खिलाड़ी को चुनना. सबको सूचना जाती है.
  a_target(p, arg) {
    const t = this.players.get(String(arg || ''));
    if (!t || t.id === p.id || !t.alive || t.flying) return this.emit(p.id, 'That player cannot be targeted.', 'उस खिलाड़ी को निशाना नहीं बना सकते.', 'empty');
    p.target = t.id;
    this.emit(null, `${p.name} has targeted ${t.name}!`, `${p.name} ne ${t.name} ko target kiya hai!`, 'ping');
    this.emit(t.id, 'Someone has targeted you! Open your bag and act fast.', 'कोई आपको target कर रहा है! बैग खोलिए और जल्दी कीजिए.', 'horn');
  }

  // गोली: पहले लॉक किया खिलाड़ी (उड़ता विमान नहीं), फिर दुश्मन, फिर मॉन्स्टर
  a_fire(p) {
    if (p.mag <= 0) return this.emit(p.id, 'Click. No bullets. Load a magazine.', 'क्लिक. गोली नहीं है. मैगज़ीन लोड कीजिए.', 'empty');
    p.mag -= 1;
    this.emit(p.id, 'Shot fired', 'गोली चली', 'gun');

    const t = p.target ? this.players.get(p.target) : null;
    if (t && t.alive && !t.flying && t.lane === p.lane && Math.abs(t.pos - p.pos) <= FIRE_RANGE) {
      t.hp -= 25;
      this.emit(p.id, `Hit ${t.name}!`, `${t.name} को गोली लगी!`, 'groan');
      this.emit(t.id, `${p.name} shot you!`, `${p.name} ने आपको गोली मारी!`, 'groan');
      if (t.hp <= 0) this.eliminate(t);
      return;
    }

    const e = this.enemies.filter((x) => x.hp > 0 && x.lane === p.lane && x.at - p.pos >= 1 && x.at - p.pos <= FIRE_RANGE)
      .sort((a, b) => a.at - b.at)[0];
    if (e) {
      e.hp -= 1;
      this.emit(p.id, e.hp <= 0 ? 'Enemy down' : 'Enemy hit', e.hp <= 0 ? 'दुश्मन गिरा' : 'दुश्मन को लगी', e.hp <= 0 ? 'boom' : 'groan');
      return;
    }

    const m = this.monster;
    if (m && m.lane === p.lane && m.at - p.pos >= 1 && m.at - p.pos <= FIRE_RANGE) {
      m.hp -= 1;
      if (m.hp <= 0) { this.monster = null; this.emit(null, 'Monster down!', 'दानव गिर गया!', 'boom'); }
      else this.emit(p.id, 'Monster hit', 'दानव को लगी', 'groan');
    }
  }

  a_grenade(p) {
    if (p.bag.GRENADE <= 0) return this.emit(p.id, 'No grenade.', 'कोई ग्रेनेड नहीं है.', 'empty');
    p.bag.GRENADE -= 1;
    let killed = 0;
    for (const e of this.enemies) if (e.hp > 0 && e.at - p.pos >= 0 && e.at - p.pos <= 30) { e.hp = 0; killed += 1; }
    if (this.monster && this.monster.at - p.pos >= 0 && this.monster.at - p.pos <= 30) {
      this.monster.hp -= 3;
      if (this.monster.hp <= 0) this.monster = null;
    }
    this.enemies = this.enemies.filter((e) => e.hp > 0);
    const t = p.target ? this.players.get(p.target) : null;
    if (t && t.alive && !planeImmune(t, 'grenade') && Math.abs(t.pos - p.pos) <= TARGET_RANGE) {
      this.emit(null, `${p.name} threw a grenade at ${t.name}. ${t.name} is out!`, `${p.name} ने ${t.name} पर ग्रेनेड फेंका. ${t.name} बाहर!`, 'boom');
      t.hp = 0;
      this.eliminate(t);
    }
    this.emit(p.id, `Grenade exploded. ${killed} enemies down.`, `ग्रेनेड फटा. ${killed} दुश्मन गिरे.`, 'boom');
  }

  a_granite(p) {
    if (p.bag.GRANITE <= 0) return this.emit(p.id, 'No granite bomb.', 'कोई ग्रेनाइट बम नहीं है.', 'empty');
    p.bag.GRANITE -= 1;
    const endsAt = this.timeMs + GRANITE_MS;
    const t = p.target ? this.players.get(p.target) : null;
    if (t && t.alive && !t.flying && Math.abs(t.pos - p.pos) <= TARGET_RANGE) {
      t.trappedUntil = endsAt;
      this.granitePending.push({ endsAt, center: t.pos, victim: t.id });
      this.emit(null, `${p.name} threw a granite bomb at ${t.name}. ${t.name} is trapped in the chain!`, `${p.name} ने ${t.name} पर ग्रेनाइट बम फेंका. ${t.name} चेन में फँस गया!`, 'granite_blast');
      this.emit(t.id, `${p.name} threw a granite bomb at you! You are trapped until it blows up.`, `${p.name} ने आप पर ग्रेनाइट बम फेंका! धमाके तक आप फँसे हैं.`, 'granite_blast');
    } else {
      this.granitePending.push({ endsAt, center: p.pos, victim: null });
      this.emit(p.id, 'Granite chain is lit. Stay clear!', 'ग्रेनाइट चेन जल गई. दूर हटिए!', 'granite_blast');
    }
  }

  resolveGranite() {
    if (!this.granitePending.length) return;
    const due = this.granitePending.filter((g) => g.endsAt <= this.timeMs);
    if (!due.length) return;
    this.granitePending = this.granitePending.filter((g) => g.endsAt > this.timeMs);
    for (const g of due) {
      let killed = 0;
      for (const e of this.enemies) if (e.hp > 0 && Math.abs(e.at - g.center) <= GRANITE_RANGE) { e.hp = 0; killed += 1; }
      this.enemies = this.enemies.filter((e) => e.hp > 0);
      if (this.monster && Math.abs(this.monster.at - g.center) <= GRANITE_RANGE) { this.monster = null; killed += 1; }
      // उड़ते विमान: धमाके के दायरे में हो तो गिरता है (अकेली चीज़ जो विमान को छू सकती है)
      for (const p of this.alivePlayers()) {
        if (p.flying && Math.abs(p.pos - g.center) <= GRANITE_RANGE) this.shootDown(p);
      }
      const v = g.victim ? this.players.get(g.victim) : null;
      if (v && v.alive && !v.flying) { v.hp = 0; this.eliminate(v); this.emit(null, `${v.name} was blown up by granite. Out!`, `${v.name} ग्रेनाइट से उड़ गया. बाहर!`, 'boom'); }
      this.emit(null, `Granite blast. ${killed} down.`, `ग्रेनाइट धमाका. ${killed} गिरे.`, 'boom');
    }
  }

  a_knife(p) {
    const t = p.target ? this.players.get(p.target) : null;
    if (t && t.alive && !t.flying && t.lane === p.lane && t.pos - p.pos >= 0 && t.pos - p.pos <= 8) {
      if (this.consumeKnife(p)) {
        t.hp -= 100;
        if (t.hp <= 0 && t.bag.MEDKIT > 0) {
          t.bag.MEDKIT -= 1; t.hp = 30;
          this.emit(t.id, 'A knife hit you badly. Your medkit saved you!', 'चाकू से गहरा घाव! मेडकिट ने बचा लिया!', 'heal');
          this.emit(p.id, `Knife hit ${t.name}, but a medkit saved them.`, `${t.name} को चाकू लगा, पर मेडकिट ने बचा लिया.`, 'slice');
        } else if (t.hp <= 0) {
          this.emit(null, `${p.name} knifed ${t.name}. ${t.name} is out!`, `${p.name} ने ${t.name} पर चाकू चलाया. ${t.name} बाहर!`, 'slice');
          this.eliminate(t);
        } else {
          this.emit(t.id, `Knife injury! Health ${t.hp}.`, `चाकू से गहरी चोट! सेहत ${t.hp}.`, 'slice');
          this.emit(p.id, `Knife hit ${t.name}.`, `${t.name} को चाकू लगा.`, 'slice');
        }
      }
      return;
    }
    const e = this.enemies.find((x) => x.hp > 0 && x.lane === p.lane && x.at - p.pos >= 0 && x.at - p.pos <= 5);
    if (!e) return this.emit(p.id, 'Nothing close enough for the knife.', 'चाकू के लिए कोई पास नहीं है.');
    if (!this.consumeKnife(p)) return;
    e.hp = 0;
    this.emit(p.id, 'Knife used. Enemy down.', 'चाकू चला. दुश्मन गिरा.', 'slice');
  }

  consumeKnife(p) {
    if (p.bag.KNIFE <= 0) { this.emit(p.id, 'No knife.', 'कोई चाकू नहीं है.', 'empty'); return false; }
    p.bag.KNIFE -= 1;
    return true;
  }

  // ----- खिलाड़ी को भेजने वाला हिस्सा -----
  eventsFor(userId, since) {
    return this.log.filter((e) => e.seq > since && (e.to === null || e.to === userId));
  }

  snapshot(userId) {
    const me = this.players.get(userId);
    const lobby = { active: this.lobby.active, endsInMs: Math.max(0, Math.round(this.lobby.leftMs)), stock: { ...this.stock } };
    return {
      code: this.code, hard: this.hard, started: this.started, over: this.over, winnerId: this.winnerId, king: this.king,
      seq: this.seq, hostId: this.hostId, goal: this.goal,
      monsterAlive: !!this.monster,
      lobby,
      players: [...this.players.values()].map((p) => ({ id: p.id, name: p.name, alive: p.alive, pos: p.pos, hp: p.hp, lane: p.lane, target: p.target, flying: p.flying })),
      you: me ? {
        id: me.id, pos: me.pos, lane: me.lane, hp: me.hp, mag: me.mag, packet: me.packet, zipped: me.zipped,
        riding: me.riding, bikeOwned: me.bikeOwned, inRest: me.inRest, alive: me.alive, trapped: me.trappedUntil > this.timeMs, bag: { ...me.bag }, target: me.target,
        flying: me.flying,
        plane: {
          flying: me.flying, position: me.pos, zone: zoneIdx(me.pos), zone_en: zoneNames(me.pos).en, zone_hi: zoneNames(me.pos).hi,
          plane_shot_down: me.planeShotDown,
        },
        friend: me.friend,
        taker: me.taker ? { speed: me.taker.speed, need: { ...me.taker.need }, got: { ...me.taker.got } } : null,
      } : null,
    };
  }
}

class WorldHub {
  constructor(now = Date.now) {
    this.now = now;
    this.rooms = new Map();          // code -> WorldRoom
    this.byUser = new Map();         // userId -> code
  }

  newCode() {
    for (let i = 0; i < 30; i++) {
      const c = String(Math.floor(100000 + Math.random() * 900000));
      if (!this.rooms.has(c)) return c;
    }
    return null;
  }

  roomOf(userId) {
    const code = this.byUser.get(userId);
    return code ? this.rooms.get(code) || null : null;
  }

  leave(userId) {
    const room = this.roomOf(userId);
    if (!room) return;
    this.byUser.delete(userId);
    if (room.started && !room.over && !room.lobby.active) {
      // खेल चल रहा हो तो खिलाड़ी बाहर माना जाता है, उसका नाम स्कोर-सूची में रहता है
      const p = room.players.get(userId);
      if (p) { p.alive = false; p.hp = 0; }
      room.emit(null, `${room.players.get(userId) ? room.players.get(userId).name : 'A player'} left the game.`, 'एक खिलाड़ी खेल छोड़ गया.', 'groan');
      room.checkEnd();
    } else {
      room.players.delete(userId);
    }
    if (![...room.players.values()].some((p) => this.byUser.get(p.id) === room.code)) {
      this.rooms.delete(room.code);
    } else if (room.hostId === userId) {
      room.hostId = [...room.players.keys()].find((id) => this.byUser.get(id) === room.code) || room.hostId;
    }
  }

  // opts.extra: बैग की ख़रीदी चीज़ें; opts.taker: Item Taker की सेटिंग { speed, quantities }
  create(user, opts = {}) {
    this.leave(user.id);
    const code = this.newCode();
    if (!code) return { error: 'try_again' };
    const seed = Math.floor(Math.random() * 0xffffffff) || 1;
    const room = new WorldRoom({ code, hard: !!opts.hard, seed, hostId: user.id, hostName: user.name, now: this.now(), hostExtra: opts.extra, hostTaker: opts.taker });
    this.rooms.set(code, room);
    this.byUser.set(user.id, code);
    return { code };
  }

  join(user, code, extra, taker) {
    const room = this.rooms.get(String(code || ''));
    if (!room) return { error: 'not_found' };
    if (room.players.has(user.id)) { this.byUser.set(user.id, room.code); return { code: room.code }; }
    if (room.started) return { error: 'already_started' };
    if (room.players.size >= MAX_PLAYERS) return { error: 'room_full' };
    this.leave(user.id);
    room.addPlayer(user.id, user.name, extra, taker);
    this.byUser.set(user.id, room.code);
    room.touched = this.now();
    return { code: room.code };
  }

  // मैच शुरू = लॉबी शुरू. लॉबी के बाद मैच अपने-आप पहले मीटर से शुरू होता है.
  start(userId) {
    const room = this.roomOf(userId);
    if (!room) return { error: 'not_in_room' };
    if (room.hostId !== userId) return { error: 'not_host' };
    if (room.started) return { error: 'already_started' };
    if (room.players.size < MIN_PLAYERS) return { error: 'need_players' };
    room.started = true;
    room.lobby = { active: true, leftMs: LOBBY_MS };
    room.lastNow = this.now();
    for (const p of room.players.values()) room.emit(p.id, 'The plane has landed. Take items from the lobby. The match starts soon.', 'विमान उतर गया. लॉबी से सामान लीजिए. खेल जल्द शुरू होगा.', 'spinner');
    return { ok: true };
  }

  cleanup(now = this.now()) {
    for (const [code, room] of this.rooms) {
      if (now - room.touched > IDLE_MS) {
        for (const id of room.players.keys()) this.byUser.delete(id);
        this.rooms.delete(code);
      }
    }
  }
}

module.exports = {
  WorldHub, WorldRoom, GOAL, MAX_PLAYERS, MIN_PLAYERS, makeRng,
  LOBBY_MS, LOBBY_STOCK, LOBBY_ITEMS, PLANE_STEP, ZONE_LEN, TAKER_BASE, TAKER_MAX_SPEED, TAKER_MAX_QTY,
  planeImmune, zoneNames, isRestPos, validateTaker, takerPrice,
};
