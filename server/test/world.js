'use strict';
// The World of Glory (ऑनलाइन): कमरा, 3 खिलाड़ी, निशाना, चाकू/ग्रेनेड, सबको सूचना, आख़िरी जीवित विजेता
const assert = require('assert');
const { WorldHub, WorldRoom, GOAL, LOBBY_MS } = require('../world.js');

let clock = 1000000;
const now = () => clock;
const hub = new WorldHub(now);
const A = { id: 'a1', name: 'Ali' }, B = { id: 'b2', name: 'Bina' }, C = { id: 'c3', name: 'Chandan' };

// कमरा और जुड़ना
let r = hub.create(A, { hard: false });
assert.ok(r.code && /^\d{6}$/.test(r.code));
const room = hub.rooms.get(r.code);
assert.strictEqual(hub.join(B, r.code).code, r.code);
assert.strictEqual(hub.join(C, r.code).code, r.code);
assert.strictEqual(hub.join({ id: 'd4', name: 'Dev' }, r.code).error, 'room_full');
assert.strictEqual(hub.start(B.id).error, 'not_host');
assert.strictEqual(hub.start(A.id).ok, true);
assert.strictEqual(hub.start(A.id).error, 'already_started');
assert.strictEqual(hub.join({ id: 'e5', name: 'Eva' }, r.code).error, 'already_started');
console.log('1 ठीक: 3 खिलाड़ी तक कमरा, केवल मेज़बान शुरू करे');

// शुरू होते ही 30 सेकंड की लॉबी: उसमें कोई नहीं चलता (पहले यहाँ चलना तुरंत होता था)
assert.strictEqual(room.lobby.active, true, 'शुरू होते ही लॉबी चलती है');
assert.strictEqual(room.act(A.id, 'forward', null, clock).error, 'lobby', 'लॉबी में चलना मना है');
clock += LOBBY_MS + 100; room.advance(clock);
assert.strictEqual(room.lobby.active, false, 'लॉबी 30 सेकंड में ख़त्म');
console.log('1b ठीक: लॉबी के दौरान कोई चाल नहीं, 30 सेकंड बाद मैच');

// कार्रवाई और सिर्फ़ अपने खिलाड़ी को घटनाएँ
let res = room.act(A.id, 'forward', null, clock);
assert.strictEqual(res.ok, true);
clock += 1000; room.advance(clock);
const aEv = room.eventsFor(A.id, 0), bEv = room.eventsFor(B.id, 0);
assert.ok(aEv.some((e) => e.en === 'Step'), 'अपना क़दम दिखता है');
assert.ok(!bEv.some((e) => e.en === 'Step'), 'दूसरे को क़दम की घोषणा नहीं जाती');
assert.strictEqual(room.players.get(A.id).pos, 10);
assert.strictEqual(room.eventsFor(A.id, room.seq).length, 0, 'since से पुरानी घटनाएँ नहीं');
console.log('2 ठीक: घटनाएँ सिर्फ़ संबंधित खिलाड़ी को, since से नई');

// पैकेट, लोड, फ़ायर
room.act(B.id, 'ripPacket', null, clock); room.act(B.id, 'loadMag', null, clock);
assert.strictEqual(room.players.get(B.id).mag, 8);
room.act(B.id, 'fire', null, clock);
assert.strictEqual(room.players.get(B.id).mag, 7);
console.log('3 ठीक: पैकेट फाड़ो, लोड करो, गोली चलाओ');

// निशाना: सबको सूचना, फिर ग्रेनेड से तुरंत बाहर
const CR = 'c3';
room.players.get(A.id).bag.GRENADE = 1;
room.players.get(A.id).pos = 500; room.players.get(C.id).pos = 520;
room.act(A.id, 'target', C.id, clock);
for (const id of [A.id, B.id, C.id]) {
  assert.ok(room.eventsFor(id, 0).some((e) => e.en === 'Ali has targeted Chandan!'), `सबको सूचना: ${id}`);
}
room.act(A.id, 'grenade', null, clock);
assert.strictEqual(room.players.get(C.id).alive, false, 'ग्रेनेड से लक्ष्य तुरंत बाहर');
assert.ok(room.eventsFor(C.id, 0).some((e) => e.en.includes('defeated') || e.en.includes('watching')));
console.log('4 ठीक: निशाने की सूचना सबको, ग्रेनेड से लक्ष्य तुरंत बाहर');

// चाकू: मेडकिट के बिना मौत, मेडकिट हो तो बचना
const room2 = new WorldRoom({ code: '111111', hard: false, seed: 42, hostId: 'x', hostName: 'X', now: 0 });
room2.addPlayer('y', 'Y'); room2.started = true;
const x = room2.players.get('x'), y = room2.players.get('y');
x.target = 'y'; x.bag.KNIFE = 2; y.pos = 3; x.pos = 0;
room2.act('x', 'knife', null, 0);
assert.strictEqual(y.alive, false, 'चाकू बिना मेडकिट के घातक');
const room3 = new WorldRoom({ code: '222222', hard: false, seed: 43, hostId: 'x', hostName: 'X', now: 0 });
room3.addPlayer('y', 'Y'); room3.started = true;
const x3 = room3.players.get('x'), y3 = room3.players.get('y');
x3.target = 'y'; x3.bag.KNIFE = 1; y3.bag.MEDKIT = 1; y3.pos = 3;
room3.act('x', 'knife', null, 0);
assert.strictEqual(y3.alive, true, 'मेडकिट के साथ बच जाता है');
assert.strictEqual(y3.bag.MEDKIT, 0);
assert.strictEqual(y3.hp, 30);
console.log('5 ठीक: चाकू घातक; मेडकिट के साथ बचाव');

// आख़िरी जीवित खिलाड़ी विजेता
const room4 = new WorldRoom({ code: '333333', hard: false, seed: 44, hostId: 'p', hostName: 'P', now: 0 });
room4.addPlayer('q', 'Q'); room4.addPlayer('s', 'S'); room4.started = true;
room4.eliminate(room4.players.get('q')); room4.checkEnd();
room4.eliminate(room4.players.get('s')); room4.checkEnd();
assert.strictEqual(room4.over, true);
const room5 = new WorldRoom({ code: '444444', hard: false, seed: 45, hostId: 'p', hostName: 'P', now: 0 });
room5.addPlayer('q', 'Q'); room5.started = true;
room5.eliminate(room5.players.get('q')); room5.checkEnd();
assert.strictEqual(room5.winnerId, 'p', 'बचा खिलाड़ी जीतता है');
console.log('6 ठीक: आख़िरी जीवित खिलाड़ी जीतता है');

// लंबा यादृच्छिक खेल: कोई गड़बड़ी नहीं, खेल ख़त्म होता है
let finished = 0; let easyDone = 0;
for (let seed = 1; seed <= 60; seed++) {
  for (const hard of [false, true]) {
    clock = 2000000;
    const h = new WorldHub(now);
    const c = h.create({ id: 'p1', name: 'One' }, { hard });
    h.join({ id: 'p2', name: 'Two' }, c.code); h.join({ id: 'p3', name: 'Three' }, c.code);
    h.start('p1');
    const rm = h.rooms.get(c.code);
    // लॉबी: हर खिलाड़ी कुछ सामान लेता है, फिर 30 सेकंड पूरे होने दिए
    for (let k = 0; k < 12; k++) rm.act(['p1', 'p2', 'p3'][k % 3], 'lobby_take', { item: ['GRENADE', 'KNIFE', 'MEDKIT', 'MAGAZINE', 'GRANITE'][k % 5], count: 1 + (k % 3) }, clock);
    clock += LOBBY_MS + 100; rm.advance(clock);
    let guard = 0;
    while (!rm.over && guard < 40000) {
      const ids = ['p1', 'p2', 'p3'];
      const who = ids[(guard * 7 + seed) % 3];
      const acts = ['forward', 'forward', 'forward', 'backward', 'turnLeft', 'turnRight', 'ripPacket', 'loadMag', 'fire', 'fire', 'zip', 'ride', 'grenade', 'knife', 'medkit', 'target', 'repeat', 'where_plane', 'land', 'target_friend', 'friend_action'];
      const a = acts[(guard * 13 + seed * 5) % acts.length];
      const kinds = ['slap', 'kick', 'high_five', 'hug'];
      const arg = a === 'target' || a === 'target_friend' ? ids[(guard + 1) % 3]
        : a === 'friend_action' ? { target: ids[(guard + 2) % 3], action: kinds[guard % 4] } : null;
      rm.act(who, a, arg, clock);
      clock += 100; guard++;
      rm.advance(clock);
      for (const p of rm.players.values()) {
        assert.ok(p.hp <= 100 && p.hp >= (p.alive ? 0 : 0), 'हेल्थ सीमा में');
        assert.ok(p.pos <= rm.goal && p.pos >= 0, 'स्थिति सीमा में');
        assert.ok(p.bag.MEDKIT >= 0 && p.bag.GRENADE >= 0 && p.bag.KNIFE >= 0, 'बैग ऋणात्मक नहीं');
      }
    }
    if (rm.over) { finished++; if (!hard) easyDone++; }
  }
}
assert.strictEqual(easyDone, 60, 'सभी 60 आसान ऑनलाइन खेल ख़त्म हुए');
console.log(`7 ठीक: यादृच्छिक ऑनलाइन खेल बिना गड़बड़ी के चले; ख़त्म: ${finished} (आसान 60/60, कठिन ${finished - 60}/60)`);

// कमरा छोड़ना और सफ़ाई
hub.leave(A.id);
assert.strictEqual(hub.roomOf(A.id), null);
clock += 16 * 60 * 1000; hub.cleanup(clock);
assert.strictEqual(hub.rooms.size, 0, 'निष्क्रिय कमरा हटता है');
console.log('8 ठीक: कमरा छोड़ना और निष्क्रिय कमरों की सफ़ाई');
console.log('सारी world जाँचें पास');
