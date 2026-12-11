'use strict';
// "The World of Glory" का ऑनलाइन रूप: 2-3 खिलाड़ी एक ही नक़्शे पर. सर्वर ही सच है (कोई भी क्लाइंट स्थिति नहीं बदल सकता).
// खेल का नियम वही है जो Android के WorldLogic.kt में है. दोनों जगह बदलाव एक साथ कीजिए.

const GOAL = 3000;
const SAFE = 1000;
const HARD_GOAL = 8000;      // Kings of Mumbai: 8 km तक
const HARD_WAVE_STEP = 15;   // Kings of Mumbai: हर 20 मीटर पर दुश्मन
const REST_EVERY = 1000;
const REST_LEN = 500;
const MAG = 8;
const STEP = 5;
const BIKE_STEP = 15;
const FIRE_RANGE = 40;
const HOUSE_RANGE = 25;
const LOOT_RANGE = 15;
const GAP_MS = 1500;
const MAX_HP = 100;
const CRASH = 0.03;
const TARGET_RANGE = 80;     // लॉक किए खिलाड़ी पर ग्रेनेड/चाकू कितनी दूर तक
const TICK_MS = 100;
const MAX_PLAYERS = 3;
const MIN_PLAYERS = 2;
const IDLE_MS = 15 * 60 * 1000;
const LOG_KEEP = 400;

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
const ITEMS = ['GRENADE', 'KNIFE', 'MEDKIT', 'MAGAZINE'];
const ITEM_NAME = {
  GRENADE: ['grenade', 'ग्रेनेड'], KNIFE: ['knife', 'चाकू'], MEDKIT: ['medkit', 'मेडकिट'], MAGAZINE: ['magazine packet', 'मैगज़ीन पैकेट'],
};

class WorldRoom {
  constructor({ code, hard, seed, hostId, hostName, now }) {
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
    this.houses = [];                  // सबके लिए एक ही नक़्शा (लेआउट)
    this.goal = this.hard ? HARD_GOAL : GOAL;
    this.nextHouse = this.hard ? 5 : 90;
    this.enemies = [];                 // सबके लिए साझा दुश्मन
    this.nextWave = this.hard ? SAFE + 60 : 400;
    this.waveNo = 0;
    this.monster = this.hard
      ? { at: this.goal + 80, lane: rint(this.rnd, -1, 1), hp: 6, dmg: 15, cd: new Map() }
      : { at: this.goal - 250, lane: rint(this.rnd, -1, 1), hp: 3, dmg: 8, cd: new Map() };
    this.log = [];
    this.seq = 0;
    this.addPlayer(hostId, hostName);
  }

  addPlayer(id, name) {
    this.players.set(id, {
      id, name, pos: 0, lane: 0, hp: MAX_HP, mag: 0, packet: 0, zipped: true,
      riding: false, bikeOwned: false, inRest: false, alive: true,
      bag: { GRENADE: 0, KNIFE: 0, MEDKIT: 0, MAGAZINE: 4 },
      hs: new Map(),                   // घर की व्यक्तिगत स्थिति: idx -> {daku, awake, followLeft, deadlineMs, looted, bike, announced}
      target: null, cd: new Map(), enemyWarn: new Set(),
    });
  }

  alivePlayers() { return [...this.players.values()].filter((p) => p.alive); }

  emit(to, en, hi, sound, pan) {
    this.seq += 1;
    this.log.push({ seq: this.seq, to: to || null, en, hi, sound: sound || null, pan: pan || 0 });
    if (this.log.length > LOG_KEEP) this.log.splice(0, this.log.length - LOG_KEEP);
  }

  ensureHouses(limit) {
    while (this.nextHouse < limit) {
      const at = this.nextHouse;
      this.nextHouse += this.hard ? 25 + rint(this.rnd, 0, 39) : 150 + rint(this.rnd, 0, 119);
      if (at >= this.goal - 100) continue;
      if (at >= REST_EVERY && (at % REST_EVERY) < REST_LEN) continue;
      const h = { at, side: this.rnd() < 0.5 ? -1 : 1, daku: false, bike: this.rnd() * 100 < 12, loot: [] };
      const r = Math.floor(this.rnd() * 100);
      // कुंबई नक़्शा (हार्ड): ज़्यादा सामान, कम ख़ाली घर. आसान नक़्शा पुराने जैसा.
      const emptyBelow = this.hard ? 10 : 25, dakuBelow = this.hard ? 40 : 55;
      const gP = this.hard ? 70 : 40, kP = this.hard ? 50 : 30, mP = this.hard ? 60 : 40, magP = this.hard ? 80 : 50;
      if (r < emptyBelow) { /* ख़ाली */ } else if (r < dakuBelow) { h.daku = true; } else {
        if (this.rnd() * 100 < gP) h.loot.push(['GRENADE', rint(this.rnd, 1, 2)]);
        if (this.rnd() * 100 < kP) h.loot.push(['KNIFE', 1]);
        if (this.rnd() * 100 < mP) h.loot.push(['MEDKIT', rint(this.rnd, 1, 2)]);
        if (this.rnd() * 100 < magP) h.loot.push(['MAGAZINE', rint(this.rnd, 1, 2)]);
      }
      if (this.hard && at < SAFE) h.daku = false;
      this.houses.push(h);
    }
  }

  // खिलाड़ी का अपना घर-स्थिति (पहली बार छूने पर बनती है)
  hsOf(p, idx) {
    let s = p.hs.get(idx);
    if (!s) {
      const h = this.houses[idx];
      s = { daku: h.daku, awake: false, followLeft: 0, deadlineMs: 0, looted: false, bike: h.bike, announced: false, farAnnounced: false };
      p.hs.set(idx, s);
    }
    return s;
  }

  // ----- समय आगे बढ़ाना (हर अनुरोध पर, बीते समय के हिसाब से) -----
  advance(now) {
    if (!this.started || this.over) { this.lastNow = now; return; }
    let steps = Math.floor((now - this.lastNow) / TICK_MS);
    if (steps <= 0) return;
    if (steps > 200) steps = 200;
    for (let i = 0; i < steps && !this.over; i++) this.step(TICK_MS);
    this.lastNow += steps * TICK_MS;
    if (this.over) this.lastNow = now;
  }

  step(dt) {
    this.timeMs += dt;
    this.ticks += 1;
    for (const p of this.alivePlayers()) {
      for (const [idx, s] of p.hs) {
        if (s.daku && s.awake && this.timeMs > s.deadlineMs) {
          p.hp = 0;
          this.emit(p.id, 'The daku attacked you. You paused too long.', 'डाकू ने हमला कर दिया. आप देर तक रुके रहे.', 'groan');
          break;
        }
      }
      if (p.hp > 0) {
        const nowRest = p.pos >= REST_EVERY && (p.pos % REST_EVERY) < REST_LEN;
        if (nowRest && !p.inRest) this.emit(p.id, 'Rest room. Calm music. You can heal here.', 'रेस्ट रूम. शांत धुन बज रही है. यहाँ आप आराम से ठीक हो सकते हैं.', 'heal');
        if (!nowRest && p.inRest) this.emit(p.id, 'You left the rest room. Danger zone again.', 'आप रेस्ट रूम से बाहर आ गए. अब ख़तरे का इलाक़ा है.');
        p.inRest = nowRest;
        if (p.inRest && p.hp < MAX_HP && this.ticks % 3 === 0) p.hp = Math.min(MAX_HP, p.hp + 1);
      }
    }

    // दुश्मन: आगे की चेतावनी और हमला (हर खिलाड़ी के लिए अलग)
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
        if (p.lane === e.lane && d >= 0 && d <= 8 && cd <= 0) {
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
          if (p.lane === m.lane && dp >= 0 && dp <= 10 && cd <= 0) {
            p.hp -= m.dmg;
            m.cd.set(p.id, 12);
            this.emit(p.id, `Monster attacked! Health ${p.hp}.`, `दानव ने हमला किया! सेहत ${p.hp}.`, 'groan');
          }
        }
      }
    }

    // लहरें: हार्ड में 1 km के बाद, आसान में कम और धीरे
    const maxPos = this.alivePlayers().reduce((a, p) => Math.max(a, p.pos), 0);
    if (maxPos < this.goal && maxPos >= this.nextWave) {
      const count = this.hard ? 2 : 1;
      for (let i = 0; i < count; i++) this.enemies.push({ at: maxPos + 60 + rint(this.rnd, 0, 149), lane: rint(this.rnd, -1, 1), hp: 2, cd: new Map() });
      this.waveNo += 1;
      if (this.hard && this.waveNo % 10 === 1) this.emit(null, 'Enemies are coming, keep moving!', 'दुश्मन आ रहे हैं, चलते रहिए!', 'horn');
      this.nextWave = maxPos + (this.hard ? HARD_WAVE_STEP : 500);
    }
    this.ensureHouses(maxPos + 600);

    for (const p of this.alivePlayers()) if (p.hp <= 0) this.eliminate(p);
    this.checkEnd();
  }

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
    const fn = this[`a_${action}`];
    if (typeof fn !== 'function') return { error: 'bad_action' };
    fn.call(this, p, arg);
    if (this.over === false) this.checkEnd();
    return { ok: true };
  }

  a_forward(p) {
    if (p.riding && this.rnd() < CRASH) {
      p.hp -= 20;
      p.riding = false;
      this.emit(p.id, `Bike crashed! Glass shattered. Health ${p.hp}.`, `बाइक गिर गई! शीशा टूटा. सेहत ${p.hp}.`, 'crash');
      if (p.hp <= 0) this.eliminate(p);
      return;
    }
    p.pos = Math.min(this.goal, p.pos + (p.riding ? BIKE_STEP : STEP));
    this.emit(p.id, p.riding ? 'Bike moving' : 'Step', p.riding ? 'बाइक चल रही है' : 'क़दम', p.riding ? 'fuel' : 'step');
    this.ensureHouses(p.pos + 600);
    this.houses.forEach((h, idx) => {
      const d = h.at - p.pos;
      const s = this.hsOf(p, idx);
      if (!s.farAnnounced && d >= 41 && d <= 120) {
        s.farAnnounced = true;
        const m = Math.floor(d / 10) * 10;
        if (h.side < 0) this.emit(p.id, `House on your left, about ${m} meters ahead`, `बाएँ में घर है, लगभग ${m} मीटर आगे`, 'ping', -0.9);
        else this.emit(p.id, `House on your right, about ${m} meters ahead`, `दाएँ में घर है, लगभग ${m} मीटर आगे`, 'ping', 0.9);
      }
      if (!s.announced && d >= 0 && d <= 40) {
        s.announced = true;
        if (h.side < 0) this.emit(p.id, 'House on your left, close', 'बाएँ में घर, बिल्कुल पास', 'ping', -0.9);
        else this.emit(p.id, 'House on your right, close', 'दाएँ में घर, बिल्कुल पास', 'ping', 0.9);
      }
    });
  }

  a_backward(p) { p.riding = false; p.pos = Math.max(0, p.pos - STEP); this.emit(p.id, 'Backward', 'पीछे'); }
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
    if (!p.bikeOwned) return this.emit(p.id, 'No bike yet.', 'अभी बाइक नहीं है.');
    p.riding = !p.riding;
    if (p.riding) this.emit(p.id, 'Bike started', 'बाइक स्टार्ट', 'fuel');
    else this.emit(p.id, 'Bike stopped', 'बाइक रुकी');
  }

  a_loot(p) {
    const idx = this.houses.findIndex((h, i) => Math.abs(h.at - p.pos) <= LOOT_RANGE && !this.hsOf(p, i).looted);
    if (idx < 0) return this.emit(p.id, 'No house here.', 'यहाँ कोई घर नहीं है.');
    const s = this.hsOf(p, idx);
    const h = this.houses[idx];
    if (s.daku) return this.emit(p.id, 'A daku is sleeping here. Wake and clear him first.', 'यहाँ एक डाकू सो रहा है. पहले उसे हटाइए.', 'groan');
    s.looted = true;
    p.zipped = false;
    const names = [];
    for (const [item, n] of h.loot) {
      p.bag[item] += n;
      names.push(`${n} ${ITEM_NAME[item][0]} / ${ITEM_NAME[item][1]}`);
    }
    if (s.bike) { p.bikeOwned = true; names.push('bike / बाइक'); }
    if (!names.length) return this.emit(p.id, 'House is empty.', 'घर ख़ाली है.', 'click');
    this.emit(p.id, `Found: ${names.join(', ')}`, `मिला: ${names.join(', ')}`, 'pickup');
  }

  a_medkit(p) {
    if (p.bag.MEDKIT <= 0) return this.emit(p.id, 'No medkit.', 'कोई मेडकिट नहीं है.', 'empty');
    if (p.hp >= MAX_HP) return this.emit(p.id, 'Health is full.', 'सेहत पूरी है.');
    p.bag.MEDKIT -= 1;
    p.hp = Math.min(MAX_HP, p.hp + 35);
    this.emit(p.id, `Medkit used. Health ${p.hp}.`, `मेडकिट लगाई. सेहत ${p.hp}.`, 'heal');
  }

  // निशाना लगाना: दूसरे खिलाड़ी को चुनना. सबको सूचना जाती है.
  a_target(p, arg) {
    const t = this.players.get(String(arg || ''));
    if (!t || t.id === p.id || !t.alive) return this.emit(p.id, 'That player cannot be targeted.', 'उस खिलाड़ी को निशाना नहीं बना सकते.', 'empty');
    p.target = t.id;
    this.emit(null, `${p.name} has targeted ${t.name}!`, `${p.name} ne ${t.name} ko target kiya hai!`, 'ping');
    this.emit(t.id, 'Someone has targeted you! Open your bag and act fast.', 'कोई आपको target कर रहा है! बैग खोलिए और जल्दी कीजिए.', 'horn');
  }

  // गोली: पहले डाकू, फिर लॉक किया खिलाड़ी, फिर दुश्मन, फिर मॉन्स्टर
  a_fire(p) {
    if (p.mag <= 0) return this.emit(p.id, 'Click. No bullets. Load a magazine.', 'क्लिक. गोली नहीं है. मैगज़ीन लोड कीजिए.', 'empty');
    p.mag -= 1;
    this.emit(p.id, 'Shot fired', 'गोली चली', 'gun');

    for (let idx = 0; idx < this.houses.length; idx++) {
      const h = this.houses[idx];
      const s = this.hsOf(p, idx);
      if (!s.daku || h.side !== p.lane || Math.abs(h.at - p.pos) > HOUSE_RANGE) continue;
      if (!s.awake) {
        s.awake = true; s.followLeft = 2; s.deadlineMs = this.timeMs + GAP_MS;
        this.emit(p.id, 'Daku woke up! Fire fast, two more shots!', 'डाकू जाग गया! जल्दी-जल्दी दो और गोलियाँ चलाइए!', 'groan');
      } else {
        s.followLeft -= 1;
        if (s.followLeft <= 0) { s.daku = false; s.awake = false; this.emit(p.id, 'Daku down!', 'डाकू गिर गया!', 'boom'); }
        else { s.deadlineMs = this.timeMs + GAP_MS; this.emit(p.id, 'Keep firing!', 'और चलाइए!', 'gun'); }
      }
      return;
    }

    const t = p.target ? this.players.get(p.target) : null;
    if (t && t.alive && t.lane === p.lane && Math.abs(t.pos - p.pos) <= FIRE_RANGE) {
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
    if (t && t.alive && Math.abs(t.pos - p.pos) <= TARGET_RANGE) {
      this.emit(null, `${p.name} threw a grenade at ${t.name}. ${t.name} is out!`, `${p.name} ने ${t.name} पर ग्रेनेड फेंका. ${t.name} बाहर!`, 'boom');
      t.hp = 0;
      this.eliminate(t);
    }
    this.emit(p.id, `Grenade exploded. ${killed} enemies down.`, `ग्रेनेड फटा. ${killed} दुश्मन गिरे.`, 'boom');
  }

  a_knife(p) {
    const t = p.target ? this.players.get(p.target) : null;
    if (t && t.alive && t.lane === p.lane && t.pos - p.pos >= 0 && t.pos - p.pos <= 8) {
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
    return {
      code: this.code, hard: this.hard, started: this.started, over: this.over, winnerId: this.winnerId, king: this.king,
      seq: this.seq, hostId: this.hostId, goal: this.goal,
      monsterAlive: !!this.monster,
      players: [...this.players.values()].map((p) => ({ id: p.id, name: p.name, alive: p.alive, pos: p.pos, hp: p.hp, lane: p.lane, target: p.target })),
      you: me ? {
        id: me.id, pos: me.pos, lane: me.lane, hp: me.hp, mag: me.mag, packet: me.packet, zipped: me.zipped,
        riding: me.riding, bikeOwned: me.bikeOwned, inRest: me.inRest, alive: me.alive, bag: { ...me.bag }, target: me.target,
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
    if (room.started && !room.over) {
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

  create(user, opts = {}) {
    this.leave(user.id);
    const code = this.newCode();
    if (!code) return { error: 'try_again' };
    const seed = Math.floor(Math.random() * 0xffffffff) || 1;
    const room = new WorldRoom({ code, hard: !!opts.hard, seed, hostId: user.id, hostName: user.name, now: this.now() });
    this.rooms.set(code, room);
    this.byUser.set(user.id, code);
    return { code };
  }

  join(user, code) {
    const room = this.rooms.get(String(code || ''));
    if (!room) return { error: 'not_found' };
    if (room.players.has(user.id)) { this.byUser.set(user.id, room.code); return { code: room.code }; }
    if (room.started) return { error: 'already_started' };
    if (room.players.size >= MAX_PLAYERS) return { error: 'room_full' };
    this.leave(user.id);
    room.addPlayer(user.id, user.name);
    this.byUser.set(user.id, room.code);
    room.touched = this.now();
    return { code: room.code };
  }

  start(userId) {
    const room = this.roomOf(userId);
    if (!room) return { error: 'not_in_room' };
    if (room.hostId !== userId) return { error: 'not_host' };
    if (room.started) return { error: 'already_started' };
    if (room.players.size < MIN_PLAYERS) return { error: 'need_players' };
    room.started = true;
    room.lastNow = this.now();
    room.ensureHouses(600);
    for (const p of room.players.values()) room.emit(p.id, 'The plane has landed. Good luck.', 'विमान उतर गया. शुभकामनाएँ.', 'spinner');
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

module.exports = { WorldHub, WorldRoom, GOAL, MAX_PLAYERS, MIN_PLAYERS, makeRng };
