'use strict';
// ऑनलाइन रेस (बाइक और कार): 2 या 3 खिलाड़ी. सर्वर ही गति, ईंधन और टक्कर का हिसाब रखता है.
const LENGTHS = [500, 1000, 1500, 3000, 5000, 10000, 20000];
const STEP = 0.1;
const EVAC_MS = 15000;
const SLAP_GAP_MS = 3000;
const PUNCTURE_MS = 15000;
const PUNCTURE_GAP_MS = 1000;   // puncture ka asar khatm hone ke 1 second baad agla puncture
const PART_LOSS_MS = 1500;      // power patch (accident) mein har part ke tootne ka gap   // पंचर के बाद इतनी देर गति कम रहती है

// vmax किमी/घंटा, acc और brake मीटर/सेकंड², skid मीटर/सेकंड, lpk लीटर प्रति किलोमीटर.
const VEHICLES = {
  bike_nimble:  { kind: 'bike', vmax: 115, acc: 5.5, brake: 16, skid: 34, lpk: 0.05, bump: true },
  bike_sprint:  { kind: 'bike', vmax: 130, acc: 10,  brake: 14, skid: 24, lpk: 0.05 },
  bike_cruiser: { kind: 'bike', vmax: 150, acc: 6.5, brake: 13, skid: 26, lpk: 0.05 },
  car_sedan:    { kind: 'car',  vmax: 140, acc: 7,   brake: 15, skid: 27, lpk: 5 },
  car_sport:    { kind: 'car',  vmax: 170, acc: 9,   brake: 14, skid: 20, lpk: 6 },
  car_heavy:    { kind: 'car',  vmax: 125, acc: 5.5, brake: 20, skid: 33, lpk: 7 },
  vip_super_bike: { kind: 'bike', vmax: 200, acc: 11, brake: 18, skid: 30, lpk: 0.05, vip: true },
  car_petrol:   { kind: 'car', vmax: 400, acc: 200, brake: 20, skid: 60, lpk: 0.12, boostMul: 1.125, noPuncture: true, engineBlast: true },
};
const DEFAULT_VEHICLE = 'bike_nimble';
const PARTS = ['tire_set', 'brake_pads', 'standard_suspension'];

function curvesFor(length) {
  const gap = length > 3000 ? 1000 : 300;
  const c = [];
  for (let m = gap; m < length - 100; m += gap) c.push(m);
  return c;
}
const BUMP_EVERY = 700;

function newCode(rooms) {
  for (let i = 0; i < 20; i++) {
    const c = String(Math.floor(100000 + Math.random() * 900000));
    if (!rooms.has(c)) return c;
  }
  return null;
}

class Race {
  constructor(now = Date.now) { this.now = now; this.rooms = new Map(); this.byUser = new Map(); this.streaks = new Map(); }

  // consecutive wins while the server runs; counted once per finished room
  _settle(room) {
    if (room.settled || room.status !== 'done' || room.players.length < 2) return;
    room.settled = true;
    for (const p of room.players) {
      const n = p.id === room.winner ? (this.streaks.get(p.id) || 0) + 1 : 0;
      this.streaks.set(p.id, n); p.streak = n;
    }
    const w = room.players.find((p) => p.id === room.winner);
    room.bonus = w && w.streak >= 2 ? Math.min(50, 10 * (w.streak - 1)) : 0;
  }

  takeBonus(userId) {
    const room = this._room(userId);
    if (!room || !room.settled || room.winner !== userId || room.bonusPaid) return 0;
    room.bonusPaid = true;
    return room.bonus;
  }

  create(user, opts = {}) {
    this.leave(user.id);
    const code = newCode(this.rooms);
    if (!code) return { error: 'try_again' };
    const length = LENGTHS.includes(Number(opts.length)) ? Number(opts.length) : 1500;
    const max = [2, 3, 4].includes(Number(opts.max)) ? Number(opts.max) : 2;
    const room = { code, status: 'waiting', createdAt: this.now(), startAt: 0, last: 0, host: user.id, max, length,
      players: [this._player(user, opts.vehicle, opts.fuel)], winner: null, firstFinishAt: 0, seq: 0, events: [] };
    this.rooms.set(code, room); this.byUser.set(user.id, code);
    return { code, max, length };
  }

  join(user, code, vehicle, fuel, combo = false) {
    const room = this.rooms.get(String(code));
    if (!room || room.status !== 'waiting') return { error: 'not_found' };
    if (room.players.some((p) => p.id === user.id)) return { error: 'own_room' };
    if (room.players.length >= room.max) return { error: 'full' };
    this.leave(user.id);
    const joined = this._player(user, vehicle, fuel); joined.combo = !!combo; room.players.push(joined);
    this.byUser.set(user.id, room.code);
    if (room.players.length >= room.max) this._begin(room);
    return { code: room.code };
  }

  start(userId) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    if (room.host !== userId) return { error: 'not_host' };
    if (room.status !== 'waiting' || room.players.length < 2) return { error: 'not_ready' };
    this._begin(room);
    return { ok: true };
  }

  // थप्पड़: इंतज़ार वाले या चलते कमरे में, एक ही कमरे के किसी खिलाड़ी को
  slap(userId, targetName, now = this.now()) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    const me = room.players.find((p) => p.id === userId);
    const t = room.players.find((p) => p.id !== userId && String(p.name).toLowerCase() === String(targetName || '').toLowerCase());
    if (!t) return { error: 'no_target' };
    if (now - (me.lastSlapAt || 0) < SLAP_GAP_MS) return { error: 'too_fast' };
    me.lastSlapAt = now;
    this._ev(room, 'slap', userId, { to: t.id });
    return { ok: true };
  }

  // दुर्घटना पैच के लिए: कमरे में चल रहे दूसरे खिलाड़ी का आईडी
  targetId(userId, targetName) {
    const room = this._room(userId); if (!room || room.status !== 'racing') return null;
    const t = room.players.find((p) => p.id !== userId && !p.left && !p.finished && String(p.name).toLowerCase() === String(targetName || '').toLowerCase());
    return t ? t.id : null;
  }

  // दोनों बाइकें थोड़ी देर चलकर आपस में टकराकर गिर जाएँगी
  accident(userId, targetName, now = this.now()) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    this._advance(room, now);
    const tid = this.targetId(userId, targetName);
    const me = room.players.find((p) => p.id === userId);
    if (!tid || me.left || me.finished || me.crashed) return { error: 'no_target' };
    room.accidents = room.accidents || [];
    const tgt = room.players.find((p) => p.id === tid); const tgtVip = !!(tgt && VEHICLES[tgt.vehicle] && VEHICLES[tgt.vehicle].vip); room.accidents.push({ a: userId, b: tid, at: now + 4000 });   // सिर्फ़ टारगेट की बाइक टूटेगी, VIP पर उल्टा असर नहीं
    this._ev(room, 'patch_used', userId, { to: tid });
    return { ok: true, afterMs: 4000 };
  }

  // पंचर पैच: Golden Pass से भी नहीं रुकता. सामने वाले की गति कुछ देर के लिए बहुत घट जाती है.
  locationPatch(userId, targetName, at, now = this.now()) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    this._advance(room, now);
    const tid = this.targetId(userId, targetName);
    const me = room.players.find((p) => p.id === userId);
    if (!tid || tid === userId || me.left || me.finished || me.crashed) return { error: 'no_target' };
    const t = room.players.find((p) => p.id === tid);
    if (!t || t.left || t.finished) return { error: 'no_target' };
    const pos = Math.max(1, Math.min(room.length - 1, Math.round(Number(at) || 0)));
    room.mines = room.mines || [];
    room.mines.push({ owner: userId, target: tid, pos, done: false });
    this._ev(room, 'location_patch', userId, { to: tid });
    return { ok: true, pos };
  }

  powerPatch(userId, targetName, mode, now = this.now()) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    this._advance(room, now);
    if (mode !== 'puncture' && mode !== 'accident') return { error: 'bad_mode' };
    const tid = this.targetId(userId, targetName);
    const me = room.players.find((p) => p.id === userId);
    if (!tid || tid === userId || me.left || me.finished || me.crashed) return { error: 'no_target' };
    const t = room.players.find((p) => p.id === tid);
    if (!t || t.left || t.finished || (VEHICLES[t.vehicle] && VEHICLES[t.vehicle].noPuncture)) return { error: 'no_target' };
    t.powerPatch = { owner: userId, mode, nextAt: now };   // नया patch पुराने को हटा देता है
    this._ev(room, 'power_patch', userId, { to: tid, mode });
    return { ok: true, mode };
  }
  puncture(userId, targetName, now = this.now()) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    this._advance(room, now);
    const tid = this.targetId(userId, targetName);
    const me = room.players.find((p) => p.id === userId);
    if (!tid || me.left || me.finished || me.crashed) return { error: 'no_target' };
    const t = room.players.find((p) => p.id === tid);
    if (VEHICLES[t.vehicle] && VEHICLES[t.vehicle].noPuncture) return { error: 'no_target' };
    if (t.punctureUntil && t.punctureUntil > now) return { error: 'already_punctured' };
    t.punctureUntil = now + PUNCTURE_MS;
    this._ev(room, 'puncture', userId, { to: tid });
    return { ok: true, forMs: PUNCTURE_MS };
  }

  lobby() {
    const out = [];
    for (const room of this.rooms.values()) {
      if (room.status !== 'waiting') continue;
      const h = room.players.find((p) => p.id === room.host);
      out.push({ code: room.code, host: h ? h.name : '', vehicle: h ? h.vehicle : DEFAULT_VEHICLE, players: room.players.length, max: room.max, length: room.length });
    }
    return out.slice(0, 30);
  }

  leave(userId) {
    const code = this.byUser.get(userId);
    if (!code) return;
    this.byUser.delete(userId);
    const room = this.rooms.get(code);
    if (!room) return;
    if (room.status === 'waiting') {
      if (room.host === userId) { room.players.forEach((p) => this.byUser.delete(p.id)); this.rooms.delete(code); }
      else room.players = room.players.filter((p) => p.id !== userId);
      return;
    }
    const me = room.players.find((p) => p.id === userId);
    if (me) { me.left = true; this._ev(room, 'left', userId); }
    const active = room.players.filter((p) => !p.left);
    if (room.status !== 'done' && active.length <= 1) {
      if (active.length === 1 && !room.winner) room.winner = active[0].id;
      room.status = 'done';
    }
    if (active.length === 0) this.rooms.delete(code);
  }

  input(userId, inp, now = this.now()) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    this._advance(room, now);
    const p = room.players.find((x) => x.id === userId);
    if (room.status !== 'racing' || p.finished || p.left || p.stalled) return { ok: true };
    p.gas = !!inp.gas; p.brake = !!inp.brake;
    if (inp.boost && now >= p.boostReadyAt) {
      p.boostUntil = now + 3000; p.boostReadyAt = now + 12000; this._ev(room, 'boost', userId);
    }
    return { ok: true };
  }

  state(userId, now = this.now()) {
    const room = this._room(userId); if (!room) return { error: 'not_found' };
    this._advance(room, now);
    const me = room.players.find((x) => x.id === userId);
    const others = room.players.filter((x) => x.id !== userId && !x.left);
    const view = (p) => ({ name: p.name, vehicle: p.vehicle, pos: Math.round(p.pos * 10) / 10, kmh: Math.round(p.v * 3.6), finished: p.finished, time: p.time });
    this._settle(room);
    const order = room.players.slice().sort((a, b) => (b.finished - a.finished) || (a.finished ? a.time - b.time : b.pos - a.pos));
    const rank = order.findIndex((p) => p.id === userId) + 1;
    const winnerP = room.players.find((p) => p.id === room.winner);
    const nameOf = (id) => (room.players.find((p) => p.id === id) || {}).name || '';
    return {
      code: room.code, status: room.status, length: room.length, curves: curvesFor(room.length),
      players: room.players.length, max: room.max, host: room.host === userId,
      names: room.players.map((p) => p.name),
      countdown: room.status === 'countdown' ? Math.max(0, room.startAt - now) : 0,
      you: { ...view(me), boostReady: now >= me.boostReadyAt, fuel: Math.round(me.fuel * 10) / 10, stalled: me.stalled, evacLeft: me.stalled && !me.crashed ? Math.max(0, Math.ceil((me.evacUntil - now) / 1000)) : 0, crashed: me.crashed, destroyed: me.destroyed },
      rank, others: others.map(view), opp: others[0] ? view(others[0]) : null,
      winner: room.winner ? (room.winner === userId ? 'you' : 'opp') : null,
      winnerName: winnerP ? winnerP.name : '',
      bonus: room.winner === userId ? (room.bonus || 0) : 0,
      results: room.status === 'done' ? order.map((p) => ({ name: p.name, streak: p.streak || 0, finished: p.finished, time: p.time, you: p.id === userId })) : [],
      seq: room.seq,
      events: room.events.slice(-12).map((e) => ({ n: e.n, type: e.type, who: e.who === userId ? 'you' : 'opp', name: nameOf(e.who), toYou: e.to === userId, toName: e.to ? nameOf(e.to) : '', parts: e.parts || [] })),
    };
  }

  // रेस ख़त्म होने के बाद इस खिलाड़ी का ईंधन-ख़र्च (एक बार): {used, start, vehicle}
  bill(userId) {
    const room = this._room(userId); if (!room || room.status !== 'done') return null;
    const p = room.players.find((x) => x.id === userId);
    if (!p || p.billed) return null;
    p.billed = true;
    return { used: Math.max(0, p.startFuel - p.fuel), start: p.startFuel, vehicle: p.vehicle };
  }

  // टक्कर में बिगड़े पुर्ज़े (एक बार)
  damage(userId) {
    const room = this._room(userId); if (!room) return null;
    const p = room.players.find((x) => x.id === userId);
    if (!p || !p.crashed || p.damageTaken) return null;
    p.damageTaken = true;
    return { vehicle: p.vehicle, parts: p.destroyed, blast: !!p.blasted };
  }

  cleanup(now = this.now()) {
    for (const [code, room] of this.rooms.entries()) {
      if (now - room.createdAt > 30 * 60000) { room.players.forEach((p) => this.byUser.delete(p.id)); this.rooms.delete(code); }
    }
  }

  _begin(room) { room.status = 'countdown'; room.startAt = this.now() + 5000; room.last = room.startAt; }
  _player(user, vehicle, fuel) {
    const v = VEHICLES[vehicle] ? vehicle : DEFAULT_VEHICLE;
    const tank = Number.isFinite(Number(fuel)) && fuel !== undefined ? Math.max(0, Number(fuel)) : 50;
    return { id: user.id, name: user.name, vehicle: v, pos: 0, v: 0, gas: false, brake: false, boostUntil: 0, boostReadyAt: 0, finished: false, time: 0, curve: 0, bump: 0, left: false,
      fuel: tank, startFuel: tank, lowTold: false, stalled: false, evacUntil: 0, crashed: false, destroyed: [], lastSlapAt: -Infinity };
  }
  // Combo patch: armed holders hit every other player when the race starts. The holder is never hit by their own combo. Effect is silent until then.
  _applyCombos(room) {
    for (const holder of room.players.filter((p) => p.combo)) {
      for (const q of room.players) {
        if (q.id === holder.id || q.left || q.finished) continue;
        q.punctureUntil = room.startAt + PUNCTURE_MS;
        q.crashed = true; q.left = true; q.v = 0; q.destroyed = PARTS.slice();
        this._ev(room, 'engine_blast', holder.id, { to: q.id, parts: PARTS.slice() });
      }
    }
  }
  _room(userId) { const c = this.byUser.get(userId); return c ? this.rooms.get(c) : null; }
  _ev(room, type, who, extra = {}) { room.seq += 1; room.events.push({ n: room.seq, type, who, ...extra }); if (room.events.length > 40) room.events.shift(); }

  _advance(room, now) {
    if (room.status === 'countdown' && now >= room.startAt) { room.status = 'racing'; room.last = room.startAt; this._applyCombos(room); }
    if (room.status !== 'racing') return;
    const curves = curvesFor(room.length);
    let t = room.last; let guard = 0;
    while (t + STEP * 1000 <= now && guard++ < 400) {
      t += STEP * 1000;
      for (const p of room.players) {
        if (p.finished || p.left) continue;
        const spec = VEHICLES[p.vehicle];
        if (p.powerPatch) {
          const pp = p.powerPatch; const owner = room.players.find((x) => x.id === pp.owner);
          if (!owner || owner.finished || owner.left || owner.crashed) p.powerPatch = null;   // मालिक finish/crash हुआ तो असर खत्म
          else if (t >= pp.nextAt) {
            if (pp.mode === 'puncture') { p.punctureUntil = t + PUNCTURE_MS; pp.nextAt = t + PUNCTURE_MS + PUNCTURE_GAP_MS; this._ev(room, 'puncture', pp.owner, { to: p.id }); }
            else if (VEHICLES[p.vehicle] && VEHICLES[p.vehicle].engineBlast) {
              if (!p.crashed) { p.crashed = true; p.left = true; p.v = 0; p.blasted = true; p.destroyed = PARTS.slice(); this._ev(room, 'engine_blast', pp.owner, { to: p.id, parts: PARTS.slice() }); }
              pp.nextAt = Infinity;
            }
            else {
              const lost = PARTS.filter((x) => !p.destroyed.includes(x));
              if (lost.length) { p.destroyed = p.destroyed.concat([lost[0]]); pp.nextAt = t + PART_LOSS_MS; this._ev(room, 'part_destroyed', pp.owner, { to: p.id, parts: [lost[0]] }); }
              else pp.nextAt = Infinity;
            }
          }
        }        const boost = t < p.boostUntil; const vmax = (spec.vmax / 3.6) * (boost ? (spec.boostMul || 1.2) : 1) * (p.punctureUntil && t < p.punctureUntil ? 0.35 : 1);
        let a = -1.5 - 0.02 * p.v;
        if (p.stalled) a = -4;
        else {
          if (p.gas) a = spec.acc * Math.max(0, 1 - p.v / vmax) + 0.5;
          if (boost) a += 6;
          if (p.brake) a = -spec.brake;
        }
        p.v = Math.max(0, Math.min(vmax, p.v + a * STEP));
        const dist = p.v * STEP;
        p.pos += dist;
        if (!p.stalled) {
          p.fuel = Math.max(0, p.fuel - (spec.lpk * dist) / 1000);
          if (!p.lowTold && p.fuel <= 1 && p.fuel > 0) { p.lowTold = true; this._ev(room, 'fuel_low', p.id); }
          if (p.fuel <= 0) { p.stalled = true; p.gas = false; p.evacUntil = t + EVAC_MS; this._ev(room, 'fuel_empty', p.id); }
        } else if (!p.crashed && t >= p.evacUntil) {
          p.crashed = true; p.left = true;
          const pool = PARTS.slice().sort(() => Math.random() - 0.5);
          p.destroyed = pool.slice(0, 2);
          this._ev(room, 'crash', p.id, { parts: p.destroyed });
          continue;
        }
        while (p.curve < curves.length && p.pos >= curves[p.curve]) {
          if (!spec.vip && p.v > spec.skid) { p.v *= 0.5; this._ev(room, 'skid', p.id); }
          p.curve += 1;
        }
        if (spec.bump) {
          while (p.pos >= (p.bump + 1) * BUMP_EVERY && (p.bump + 1) * BUMP_EVERY < room.length) {
            p.bump += 1; p.v *= 0.55; this._ev(room, 'bump', p.id);
          }
        }
        if (p.pos >= room.length && !p.finished) {
          p.finished = true; p.time = Math.round((t - room.startAt) / 100) / 10; p.pos = room.length;
          if (!room.winner) { room.winner = p.id; room.firstFinishAt = t; this._ev(room, 'finish', p.id); }
        }
      }
      if (room.mines && room.mines.length) {
        for (const mn of room.mines) {
          if (mn.done) continue;
          const tp = room.players.find((x) => x.id === mn.target);
          if (!tp || tp.finished || tp.left) { mn.done = true; continue; }
          if (tp.pos >= mn.pos) { mn.done = true; const behind = room.players.filter((x) => x.id !== tp.id && !x.left && !x.finished && x.pos < tp.pos).sort((a, b) => b.pos - a.pos)[0]; if (behind && !(VEHICLES[behind.vehicle] && VEHICLES[behind.vehicle].noPuncture)) behind.punctureUntil = now + PUNCTURE_MS; tp.crashed = true; tp.left = true; tp.v = 0; tp.blasted = true; tp.destroyed = PARTS.slice(); this._ev(room, 'engine_blast', mn.owner, { to: tp.id, parts: PARTS.slice() }); }
        }
      }
      if (room.accidents && room.accidents.length) {
        for (const ac of room.accidents.slice()) {
          if (t < ac.at) continue;
          room.accidents.splice(room.accidents.indexOf(ac), 1);
          for (const id of [ac.b]) {   // सिर्फ़ टारगेट (b) crash होगा
            const p = room.players.find((x) => x.id === id);
            if (!p || p.left || p.finished || p.crashed) continue;
            p.crashed = true; p.left = true; p.v = 0;
            p.destroyed = PARTS.slice().sort(() => Math.random() - 0.5).slice(0, 2);
            this._ev(room, 'accident', id, { parts: p.destroyed });
          }
        }
      }
      const active = room.players.filter((p) => !p.left);
      if (active.length === 0 || active.every((p) => p.finished) || (room.firstFinishAt && t - room.firstFinishAt > 20000)) { room.status = 'done'; break; }
    }
    room.last = t;
  }
}

module.exports = { Race, VEHICLES, LENGTHS, curvesFor, PARTS };
