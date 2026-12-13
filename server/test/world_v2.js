'use strict';
// The World of Glory v2: लॉबी और सामान, Item Taker, विमान की उड़ान, ज़ोन की घोषणाएँ, विमान की सुरक्षा,
// ग्रेनाइट से विमान गिरना, रेस्ट रूम में उतरना, दोहराना, दोस्त वाली कार्रवाइयाँ, और घरों/लूट का अंत.
const assert = require('assert');
const http = require('http');
const { MemoryStore } = require('../store.js');
const { createApp } = require('../server.js');
const { Hub } = require('../hub.js');
const W = require('../world.js');

const { WorldHub, WorldRoom, LOBBY_MS, LOBBY_STOCK, PLANE_STEP, planeImmune, zoneNames, isRestPos, validateTaker, takerPrice } = W;
let n = 0;
const ok = (m) => console.log(`${++n} ठीक: ${m}`);

// एक खेल: दो खिलाड़ी (A मेज़बान, B), लॉबी चालू, समय हमारे हाथ में
// कमरा सीधे बनता है (तय seed के साथ) ताकि दुश्मनों और मॉन्स्टर की लेन हर बार एक-सी रहे
function game({ hard = false, takerA = null, extraA = null, extraB = null } = {}) {
  const T = { now: 5000 };
  const room = new WorldRoom({ code: '777777', hard, seed: 2024, hostId: 'a', hostName: 'Asha', now: T.now, hostExtra: extraA, hostTaker: takerA });
  room.addPlayer('b', 'Bilal', extraB, null);
  // यही करता है WorldHub.start: मैच शुरू, लॉबी 30 सेकंड की
  room.started = true;
  room.lobby = { active: true, leftMs: LOBBY_MS };
  room.lastNow = T.now;
  return {
    room, T,
    act: (who, action, arg) => room.act(who, action, arg, T.now),
    advance: (ms) => { T.now += ms; room.advance(T.now); },
    skipLobby: () => { T.now += LOBBY_MS + 100; room.advance(T.now); },
    ev: (who) => room.eventsFor(who, 0),
    has: (who, en) => room.eventsFor(who, 0).some((e) => e.en === en),
    hasPart: (who, part) => room.eventsFor(who, 0).some((e) => e.en.includes(part)),
    p: (id) => room.players.get(id),
  };
}

// 1) लॉबी: पहले आओ पहले पाओ, स्टॉक ख़त्म, त्रुटियाँ
{
  const g = game();
  assert.strictEqual(g.room.lobby.active, true);
  assert.strictEqual(g.act('a', 'lobby_take', { item: 'GRENADE', count: 3 }).ok, true);
  assert.strictEqual(g.p('a').bag.GRENADE, 3);
  assert.strictEqual(g.room.stock.GRENADE, 27, 'स्टॉक से तुरंत घटा');
  g.act('b', 'lobby_take', { item: 'GRENADE', count: 10 });
  g.act('b', 'lobby_take', { item: 'GRENADE', count: 10 });
  assert.strictEqual(g.room.stock.GRENADE, 7);
  g.act('a', 'lobby_take', { item: 'GRENADE', count: 10 });   // 7 मिले, फिर स्टॉक ख़त्म
  assert.strictEqual(g.p('a').bag.GRENADE, 10);
  assert.strictEqual(g.room.stock.GRENADE, 0);
  assert.ok(g.has('a', 'Stock finished'), 'आधा मिला तो स्टॉक ख़त्म की सूचना');
  g.act('b', 'lobby_take', { item: 'GRENADE', count: 1 });
  assert.strictEqual(g.p('b').bag.GRENADE, 20, 'स्टॉक ख़त्म: कुछ नहीं मिला');   // 10+10 से पहले खेप
  assert.ok(g.has('b', 'Stock finished'), 'स्टॉक ख़त्म पर सूचना');
  assert.strictEqual(g.act('b', 'lobby_take', { item: 'GRENADE', count: 11 }).ok, true, 'गलत गिनती पर भी कमरा नहीं टूटता');
  assert.ok(g.hasPart('b', 'You can take 1 to 10'), 'एक बार में 10 से ज़्यादा नहीं');
  g.act('b', 'lobby_take', { item: 'BOMB', count: 1 });
  assert.ok(g.hasPart('b', 'Unknown lobby item'));
  g.act('b', 'lobby_take', { item: 'AEROPLANE', count: 1 });
  assert.ok(g.hasPart('b', 'Unknown lobby item'), 'विमान लॉबी में नहीं मिलता, सिर्फ़ बैग में');
  const snap = g.room.snapshot('a');
  assert.strictEqual(snap.lobby.active, true);
  assert.ok(snap.lobby.endsInMs > 0 && snap.lobby.endsInMs <= LOBBY_MS);
  assert.deepStrictEqual(snap.lobby.stock, { ...LOBBY_STOCK, GRENADE: 0 }, 'लॉबी स्नैपशॉट में स्टॉक दिखता है');
  ok('लॉबी: पहले आओ पहले पाओ, स्टॉक तुरंत घटता है, स्टॉक ख़त्म पर सूचना, गलत गिनती/चीज़ रद्द');
}

// 2) लॉबी में चाल नहीं, लॉबी बंद होने पर स्टॉक बचा नहीं, कोई और लॉबी-लेना नहीं
{
  const g = game();
  assert.strictEqual(g.act('a', 'forward').error, 'lobby', 'लॉबी में चलना मना');
  g.advance(5000);
  assert.strictEqual(g.p('a').pos, 0, 'लॉबी के दौरान कोई नहीं चलता');
  assert.strictEqual(g.p('a').alive, true);
  g.skipLobby();
  assert.strictEqual(g.room.lobby.active, false);
  assert.deepStrictEqual(g.room.stock, { GRENADE: 0, KNIFE: 0, MEDKIT: 0, MAGAZINE: 0, GRANITE: 0 }, 'बचा सामान हटा');
  assert.strictEqual(g.act('a', 'lobby_take', { item: 'KNIFE', count: 1 }).ok, true);
  assert.ok(g.hasPart('a', 'The lobby is closed'), 'लॉबी बंद होने के बाद नहीं ले सकते');
  assert.strictEqual(g.p('a').bag.KNIFE, 0);
  assert.ok(g.room.enemies.length >= 1, 'मैच शुरू होते ही पहली लहर पहले मीटर से');
  assert.ok(g.room.enemies.every((e) => e.at >= 1), 'दुश्मन पहले मीटर से आगे');
  ok('लॉबी बंद होने तक कोई नहीं चलता; बचा सामान हटता है; मैच के साथ ही दुश्मन आते हैं');
}

// 3) Item Taker: सही गिनती और रफ़्तार, स्टॉक ख़त्म पर रुकना, दाम और जाँच
{
  // 5 आइटम प्रति सेकंड, 3 ग्रेनेड और 2 मेडकिट: 1 सेकंड में पूरे
  const g = game({ takerA: { speed: 5, quantities: { GRENADE: 3, KNIFE: 0, MEDKIT: 2, MAGAZINE: 0, GRANITE: 0 } } });
  g.advance(1000);
  assert.strictEqual(g.p('a').bag.GRENADE, 3, 'टेकर ने 3 ग्रेनेड लिए');
  assert.strictEqual(g.p('a').bag.MEDKIT, 2, 'टेकर ने 2 मेडकिट लिए');
  assert.strictEqual(g.room.stock.GRENADE, 27);
  assert.strictEqual(g.room.stock.MEDKIT, 18);
  assert.strictEqual(g.p('b').bag.GRENADE, 0, 'दूसरे खिलाड़ी का बैग नहीं छूता');
  assert.strictEqual(g.p('a').bag.KNIFE, 0, 'शून्य मात्रा वाली चीज़ नहीं');
  g.skipLobby();
  assert.ok(g.hasPart('a', 'Item taker collected: 3 grenade, 2 medkit'), 'लॉबी के अंत में टेकर का हिसाब');
  assert.strictEqual(g.p('a').bag.GRENADE, 3, 'मैच में भी वही बैग');

  // रफ़्तार 10 प्रति सेकंड: 1 सेकंड में 10, आधे सेकंड में 5 और
  const h = game({ takerA: { speed: 10, quantities: { GRENADE: 999, KNIFE: 0, MEDKIT: 0, MAGAZINE: 0, GRANITE: 0 } } });
  h.advance(1000);
  assert.strictEqual(h.p('a').bag.GRENADE, 10, 'रफ़्तार 10: एक सेकंड में 10');
  h.advance(500);
  assert.strictEqual(h.p('a').bag.GRENADE, 15, 'आधे सेकंड में 5 और');
  // स्टॉक ख़त्म: 100 प्रति सेकंड, पर कुल 5 ग्रेनाइट ही हैं
  const k = game({ takerA: { speed: 100, quantities: { GRENADE: 0, KNIFE: 0, MEDKIT: 0, MAGAZINE: 0, GRANITE: 999 } } });
  k.advance(1000);
  assert.strictEqual(k.p('a').bag.GRANITE, 5, 'स्टॉक से ज़्यादा नहीं लेता');
  assert.strictEqual(k.room.stock.GRANITE, 0);
  // इनपुट की जाँच (सर्वर भी यही इस्तेमाल करता है)
  assert.strictEqual(validateTaker(0, {}).error, 'bad_speed');
  assert.strictEqual(validateTaker(101, {}).error, 'bad_speed');
  assert.strictEqual(validateTaker(1.5, {}).error, 'bad_speed');
  assert.strictEqual(validateTaker('5', {}).error, 'bad_speed');
  assert.strictEqual(validateTaker(5, { GRENADE: 1000 }).error, 'bad_quantities');
  assert.strictEqual(validateTaker(5, { GRENADE: -1 }).error, 'bad_quantities');
  assert.strictEqual(validateTaker(5, { GRENADE: 2.5 }).error, 'bad_quantities');
  assert.strictEqual(validateTaker(5, { BOMB: 1 }).error, 'bad_quantities');
  assert.deepStrictEqual(validateTaker(100, { GRENADE: 999 }).quantities.MEDKIT, 0, 'छूटी मात्रा शून्य');
  assert.strictEqual(takerPrice(1), 51);
  assert.strictEqual(takerPrice(100), 150, 'सबसे महँगा: 50 + 100');
  ok('Item Taker: लिखी मात्रा ठीक, रफ़्तार (आइटम प्रति सेकंड) ठीक, स्टॉक ख़त्म पर रुकता है, इनपुट की जाँच और दाम');
}

// 4) विमान: उड़ान की रफ़्तार (हर tick 50 मीटर), ज़ोन और स्थिति की घोषणाएँ, आगे चलना बंद
{
  const g = game();
  g.skipLobby();
  g.p('a').bag.AEROPLANE = 1;
  assert.strictEqual(g.act('a', 'deploy_plane').ok, true);
  assert.strictEqual(g.p('a').flying, true);
  assert.strictEqual(g.p('a').bag.AEROPLANE, 0);
  assert.ok(g.hasPart('a', 'Plane over Zone 1 (0-500 m). Direction forward.'), 'उड़ान शुरू होते ही पहले ज़ोन की घोषणा');
  g.act('a', 'forward');
  assert.ok(g.hasPart('a', 'moves on its own'), 'उड़ते समय चलने की कार्रवाई नहीं');
  const p0 = g.p('a').pos;
  g.advance(100);
  assert.strictEqual(g.p('a').pos - p0, PLANE_STEP, 'एक tick (100 ms) में 50 मीटर');
  g.advance(900);
  assert.strictEqual(g.p('a').pos - p0, PLANE_STEP * 10, 'एक सेकंड में 500 मीटर');
  assert.ok(g.hasPart('a', 'Plane at 250 metres, Zone 1 (0-500 m). Direction forward.'), 'हर 250 मीटर पर स्थिति');
  assert.ok(g.hasPart('a', 'Plane over Zone 2 (500-1000 m). Direction forward.'), 'ज़ोन बदलने पर घोषणा');
  g.advance(1000);   // 1000 मीटर: रेस्ट रूम
  assert.ok(g.hasPart('a', 'Plane over Rest Room. Direction forward.'), 'रेस्ट रूम का नाम');
  assert.strictEqual(g.p('a').inRest, true);
  const snapPlane = g.room.snapshot('a').you.plane;
  assert.strictEqual(snapPlane.flying, true);
  assert.strictEqual(snapPlane.position, g.p('a').pos);
  assert.strictEqual(snapPlane.plane_shot_down, false);
  assert.strictEqual(zoneNames(0).en, 'Zone 1 (0-500 m)');
  assert.strictEqual(zoneNames(1500).en, 'Zone 4 (1500-2000 m)');
  assert.strictEqual(zoneNames(1000).en, 'Rest Room');
  assert.strictEqual(zoneNames(1000).hi, 'रेस्ट रूम');
  // ज़मीन के दुश्मन: मैच के बाद पैदा हुए दुश्मन रेस्ट रूम में नहीं होते
  g.advance(3000);
  assert.ok(g.room.enemies.every((e) => !isRestPos(e.at)), 'दुश्मन रेस्ट रूम में पैदा नहीं होते');
  assert.ok(g.hasPart('a', 'Enemy passed below you'), 'दुश्मन नीचे से गुज़रे तो घोषणा');
  ok('विमान 50 मीटर प्रति tick (500 मीटर/सेकंड) उड़ता है; ज़ोन, 250 मीटर और रेस्ट रूम की घोषणाएँ; दुश्मन रेस्ट रूम में नहीं');
}

// 5) घोषणाएँ दोहराना और स्थिति बताना
{
  const g = game();
  g.skipLobby();
  g.room.enemies.length = 0;   // दुश्मन की घोषणा इस जाँच में न आए
  g.p('a').bag.AEROPLANE = 1;
  g.act('a', 'deploy_plane');
  g.advance(500);   // 250 मीटर पर पहली स्थिति की घोषणा हो चुकी
  const last = g.p('a').lastAnn;
  assert.ok(last && last.en.includes('Plane at 250 metres'), 'आख़िरी घोषणा याद');
  g.act('a', 'repeat');
  const after = g.ev('a');
  assert.strictEqual(after[after.length - 1].en, last.en, 'दोहराओ ने आख़िरी घोषणा फिर सुनाई');
  g.act('a', 'where_plane');
  const w = g.ev('a');
  assert.ok(w[w.length - 1].en === `Plane at ${g.p('a').pos} metres, Zone 1 (0-500 m). Direction forward.`, 'कहाँ है बताया (मीटर, ज़ोन, दिशा)');
  assert.ok(w[w.length - 1].hi.includes(`${g.p('a').pos} मीटर`), 'हिंदी में भी');
  // विमान नहीं: दोहराओ ख़ाली हो तो सूचना
  const h = game();
  h.act('b', 'where_plane');
  assert.ok(h.hasPart('b', 'You are not in the plane.'));
  ok('दोहराओ पिछली घोषणा दोबारा सुनाता है; कहाँ है: मीटर, ज़ोन और दिशा (हिंदी/अंग्रेज़ी)');
}

// 6) विमान की सुरक्षा: ज़मीनी हमले असर नहीं करते; एकल नियम
{
  assert.strictEqual(planeImmune({ flying: true }, 'enemy'), true);
  assert.strictEqual(planeImmune({ flying: true }, 'monster'), true);
  assert.strictEqual(planeImmune({ flying: true }, 'shot'), true);
  assert.strictEqual(planeImmune({ flying: true }, 'grenade'), true);
  assert.strictEqual(planeImmune({ flying: true }, 'knife'), true);
  assert.strictEqual(planeImmune({ flying: true }, 'granite'), false, 'ग्रेनाइट ही विमान गिरा सकता है');
  assert.strictEqual(planeImmune({ flying: false }, 'enemy'), false, 'ज़मीन पर सुरक्षा नहीं');

  const g = game();
  g.skipLobby();
  const a = g.p('a'), b = g.p('b');
  a.bag.AEROPLANE = 1; g.act('a', 'deploy_plane');
  // दुश्मन ठीक उस लेन में जहाँ विमान अगले tick में होगा
  g.room.enemies.push({ at: a.pos + PLANE_STEP + 4, lane: a.lane, hp: 2, cd: new Map() });
  // दानव भी पास और उसी लेन में
  g.room.monster = { at: a.pos + PLANE_STEP + 5, lane: a.lane, hp: 3, dmg: 50, cd: new Map() };
  g.advance(100);
  assert.strictEqual(a.hp, 100, 'ज़मीनी दुश्मन और दानव विमान को नहीं छूते');
  // ज़मीन पर खड़ा B विमान पर गोली चलाए, तो गोली असर नहीं करती
  b.pos = a.pos; b.lane = a.lane; b.mag = 8; b.target = 'a';
  g.act('b', 'fire');
  assert.strictEqual(a.hp, 100, 'गोली विमान पर असर नहीं करती');
  // चाकू और ग्रेनेड भी नहीं
  b.bag.KNIFE = 1; b.bag.GRENADE = 1;
  g.act('b', 'knife');
  g.act('b', 'grenade');
  assert.strictEqual(a.alive, true, 'चाकू/ग्रेनेड से विमान में बैठा खिलाड़ी बाहर नहीं');
  assert.strictEqual(a.hp, 100);
  ok('विमान पर ज़मीनी दुश्मन, दानव, गोली, चाकू और ग्रेनेड का असर नहीं; नियम एक फ़ंक्शन में');
}

// 7) ग्रेनाइट विमान गिराता है (धमाके के दायरे में), दूर का धमाका नहीं
{
  const g = game();
  g.skipLobby();
  const a = g.p('a'), b = g.p('b');
  a.bag.AEROPLANE = 1; g.act('a', 'deploy_plane');
  g.advance(100);
  const p0 = a.pos;
  // B ज़मीन पर, धमाका उस जगह जहाँ 32 tick बाद विमान होगा (पहला tick धमाके से पहले चलता है)
  b.pos = p0 + PLANE_STEP * 31;
  b.bag.GRANITE = 1;
  g.act('b', 'granite');
  g.advance(3300);
  assert.strictEqual(a.flying, false, 'ग्रेनाइट से विमान गिरा');
  assert.strictEqual(a.planeShotDown, true, 'plane_shot_down सच');
  assert.strictEqual(a.hp, 60, 'विमान गिरने पर 40 की चोट');
  assert.ok(g.hasPart('a', 'Granite shot your plane down! You crash-landed.'), 'गिरने की सूचना');
  assert.strictEqual(a.pos, p0 + PLANE_STEP * 31, 'वहीं क्रैश-लैंड, जहाँ विमान धमाके के समय था');

  // दूर का धमाका: विमान सुरक्षित
  const h = game();
  h.skipLobby();
  const c = h.p('a'), d = h.p('b');
  c.bag.AEROPLANE = 1; h.act('a', 'deploy_plane');
  h.advance(100);
  const q0 = c.pos;
  d.pos = q0 + PLANE_STEP * 31 + 100;   // विमान से 100 मीटर दूर
  d.bag.GRANITE = 1;
  h.act('b', 'granite');
  h.advance(3300);
  assert.strictEqual(c.flying, true, 'दूर का धमाका विमान नहीं गिराता');
  assert.strictEqual(c.hp, 100);
  ok('ग्रेनाइट धमाका विमान गिराता है (40 चोट, वहीं क्रैश-लैंड); 100 मीटर दूर का धमाका नहीं');
}

// 8) रेस्ट रूम में उतरना सुरक्षित; लड़ाई वाले ज़ोन में उतरे तो हमला
{
  const g = game();
  g.skipLobby();
  const a = g.p('a');
  a.bag.AEROPLANE = 1; g.act('a', 'deploy_plane');
  g.advance(20 * 100);   // 1000 मीटर: रेस्ट रूम में
  assert.strictEqual(a.pos, 1000);
  g.room.enemies.push({ at: a.pos + 3, lane: a.lane, hp: 2, cd: new Map() });
  g.act('a', 'land');
  assert.strictEqual(a.flying, false);
  assert.ok(g.hasPart('a', 'You landed in the Rest Room at 1000 metres. You are safe here.'));
  g.advance(1000);
  assert.strictEqual(a.hp, 100, 'रेस्ट रूम में दुश्मन हमला नहीं करता');

  const h = game();
  h.skipLobby();
  const c = h.p('a');
  c.bag.AEROPLANE = 1; h.act('a', 'deploy_plane');
  h.advance(6 * 100);   // 300 मीटर: लड़ाई का ज़ोन
  h.room.enemies.push({ at: c.pos + 3, lane: c.lane, hp: 2, cd: new Map() });
  h.act('a', 'land');
  assert.ok(h.hasPart('a', 'Danger zone.'), 'लड़ाई वाले ज़ोन में उतरे');
  h.advance(200);
  assert.ok(c.hp < 100, 'लड़ाई वाले ज़ोन में दुश्मन वार करता है');
  // उड़ते समय रेस्ट रूम को छोड़ने पर ज़ोन-घोषणा और दूसरी अवस्था
  ok('रेस्ट रूम में उतरने पर सुरक्षा; लड़ाई वाले ज़ोन में उतरने पर हमला');
}

// 9) दोस्त: निशाना, कार्रवाइयाँ और चोट के नियम
{
  const g = game();
  g.skipLobby();
  const a = g.p('a'), b = g.p('b');
  a.pos = 100; b.pos = 300;   // एक ही ज़ोन (0-500)
  assert.strictEqual(g.act('a', 'target_friend', { target: 'b' }).ok, true);
  assert.strictEqual(a.friend, 'b', 'दोस्त चुना गया');
  assert.ok(g.has('b', 'Asha chose you as a friend.'), 'दोस्त को भी बताया');
  // स्लैप: चोट नहीं, दोनों को आवाज़
  g.act('a', 'friend_action', { target: 'b', action: 'slap' });
  assert.strictEqual(b.hp, 100);
  const sa = g.ev('a').filter((e) => e.en === 'You slapped Bilal playfully.');
  assert.strictEqual(sa.length, 1); assert.strictEqual(sa[0].sound, 'swish');
  const sb = g.ev('b').filter((e) => e.en === 'Asha slapped you playfully.');
  assert.strictEqual(sb.length, 1); assert.strictEqual(sb[0].sound, 'thud');
  // ऊँची-पाँच: दोनों को 'ding'
  g.act('a', 'friend_action', { target: 'b', action: 'high_five' });
  assert.ok(g.ev('b').some((e) => e.en === 'Asha gave you a high five!' && e.sound === 'ding'));
  // लात लड़ाई वाले ज़ोन में 10 की चोट
  g.act('a', 'friend_action', { target: 'b', action: 'kick' });
  assert.strictEqual(b.hp, 90, 'लड़ाई वाले ज़ोन में लात से 10 की चोट');
  assert.ok(g.ev('b').some((e) => e.en.startsWith('Asha kicked you!') && e.sound === 'thud'));
  // गले मिलना लड़ाई में: सेहत नहीं बढ़ती
  g.act('a', 'friend_action', { target: 'b', action: 'hug' });
  assert.strictEqual(b.hp, 90, 'लड़ाई में गले मिलने से सेहत नहीं बढ़ती');
  // रेस्ट रूम में दोनों को ले जाएँ
  a.pos = 1100; b.pos = 1200;
  g.act('a', 'target_friend', { target: 'b' });
  g.act('a', 'friend_action', { target: 'b', action: 'kick' });
  assert.strictEqual(b.hp, 90, 'रेस्ट रूम में लात से चोट नहीं');
  b.hp = 60;
  g.act('a', 'friend_action', { target: 'b', action: 'hug' });
  assert.strictEqual(b.hp, 65, 'रेस्ट रूम में गले मिलने से 5 सेहत');
  assert.ok(g.ev('b').some((e) => e.en === 'Asha hugged you. Health 65.' && e.sound === 'ding'));
  // अलग ज़ोन में दोस्त नहीं
  b.pos = 1700; g.act('a', 'friend_action', { target: 'b', action: 'slap' });
  assert.ok(g.hasPart('a', 'No friend here.'), 'अलग ज़ोन का खिलाड़ी दोस्त नहीं');
  // लात से दोस्त मर जाए: बाक़ी आख़िरी जीवित विजेता
  b.pos = 1100; b.hp = 10;
  g.act('a', 'friend_action', { target: 'b', action: 'kick' });
  assert.strictEqual(b.alive, true, 'रेस्ट रूम में लात से नहीं मरता');
  a.pos = 100; b.pos = 100; b.hp = 10;
  g.act('a', 'friend_action', { target: 'b', action: 'kick' });
  assert.strictEqual(b.alive, false, 'लड़ाई में लात से 0 सेहत पर बाहर');
  assert.strictEqual(g.room.over, true);
  assert.strictEqual(g.room.winnerId, 'a', 'आख़िरी जीवित खिलाड़ी जीता');
  ok('दोस्त: चुनना, थप्पड़, ऊँची-पाँच, लात (लड़ाई में चोट, रेस्ट रूम में नहीं), गले मिलना (रेस्ट रूम में 5 सेहत)');
}

// 10) दोस्त का निशाना ज़ोन बदलने या उतरने पर साफ़
{
  const g = game();
  g.skipLobby();
  const a = g.p('a'), b = g.p('b');
  a.pos = 490; b.pos = 490;
  g.act('a', 'target_friend', { target: 'b' });
  assert.strictEqual(a.friend, 'b');
  g.act('b', 'forward');   // 500 पर ज़ोन बदला
  assert.strictEqual(a.friend, null, 'दोस्त का ज़ोन बदला तो निशाना साफ़');
  assert.ok(g.hasPart('a', 'Friend target cleared.'));
  ok('दोस्त का निशाना ज़ोन बदलने पर साफ़ होता है');
}

// 11) घर और लूट का अंत: पुरानी कार्रवाई अब नहीं
{
  const g = game();
  g.skipLobby();
  assert.strictEqual(g.act('a', 'loot').error, 'bad_action', 'लूट की कार्रवाई नहीं रही');
  assert.strictEqual(g.room.houses, undefined, 'घर नहीं बनते');
  assert.strictEqual(g.room.nextHouse, undefined);
  assert.strictEqual(W.GOAL, 3000);
  ok('लूट और घर की कार्रवाई हटी; कमरे में घर नहीं बनते');
}

// 12) HTTP: दुकान में विमान और Item Taker, सेटिंग का लागू होना, बैलेंस की जाँच
(async () => {
  const store = new MemoryStore();
  const srv = createApp(store, new Hub(), { legacyAuth: true });
  await new Promise((r) => srv.listen(0, '127.0.0.1', r));
  const port = srv.address().port;
  const C = (method, path, body, token) => new Promise((resolve, reject) => {
    const data = body ? JSON.stringify(body) : null;
    const req = http.request({ host: '127.0.0.1', port, path, method, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(data ? { 'Content-Length': Buffer.byteLength(data) } : {}) } }, (res) => {
      let d = ''; res.on('data', (c) => (d += c)); res.on('end', () => resolve({ status: res.statusCode, body: d ? JSON.parse(d) : {} }));
    });
    req.on('error', reject); if (data) req.write(data); req.end();
  });
  const mk = async (name) => {
    const r = await C('POST', '/api/register', { name, password: 'abcd1234', birthYear: 1990, telegramUsername: 'tg_' + name.toLowerCase() + '2' });
    assert.strictEqual(r.status, 200, 'खाता बने');
    return { id: r.body.id, name, token: r.body.token };
  };
  const give = async (id, rupees) => { await store.adjustBalance(id, -(await store.getBalance(id))); await store.adjustBalance(id, rupees); };
  await store.setSetting('shopOpen', '1');
  const a = await mk('Kiran'), b = await mk('Lata');

  // विमान: 3000 गेम रुपये; पैसे कम हों तो रद्द
  await give(a.id, 2999);
  let r = await C('POST', '/api/shop/buy', { item: 'world_aeroplane' }, a.token);
  assert.strictEqual(r.status, 402, 'विमान के लिए पैसे कम');
  await give(a.id, 3100);
  r = await C('POST', '/api/shop/buy', { item: 'world_aeroplane' }, a.token);
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.balance, 100); assert.ok(r.body.invoice);
  assert.strictEqual((await store.getUser(a.id)).worldBag.AEROPLANE, 1, 'विमान बैग में');

  // Item Taker: गलत इनपुट 400; पैसे कम 402; सही पर 50 + speed कटता है और सेटिंग रहती है
  await give(b.id, 500);
  r = await C('POST', '/api/shop/buy', { item: 'world_itemtaker', speed: 0, quantities: {} }, b.token);
  assert.strictEqual(r.status, 400, 'speed 0 नहीं चलेगा');
  r = await C('POST', '/api/shop/buy', { item: 'world_itemtaker', speed: 5, quantities: { GRENADE: 1000 } }, b.token);
  assert.strictEqual(r.status, 400, 'मात्रा 999 से ज़्यादा नहीं');
  r = await C('POST', '/api/shop/buy', { item: 'world_itemtaker', speed: 5, quantities: { GRENADE: 3, MEDKIT: 2 } }, b.token);
  assert.strictEqual(r.status, 200); assert.strictEqual(r.body.balance, 500 - 55, '50 + 5 गेम रुपये');
  assert.strictEqual(r.body.price, 55);
  assert.deepStrictEqual((await store.getUser(b.id)).itemTaker, { speed: 5, quantities: { GRENADE: 3, KNIFE: 0, MEDKIT: 2, MAGAZINE: 0, GRANITE: 0 } });
  await give(b.id, 10);
  r = await C('POST', '/api/shop/buy', { item: 'world_itemtaker', speed: 100, quantities: { GRENADE: 1 } }, b.token);
  assert.strictEqual(r.status, 402, 'speed 100 का दाम 150; पैसे कम');

  // कमरा बनाते समय विमान और टेकर लागू होते हैं, फिर ख़ाली
  await give(a.id, 0);
  await store.adjustBalance(a.id, 10);
  await store.updateUser(b.id, { itemTaker: { speed: 10, quantities: { GRENADE: 4, KNIFE: 0, MEDKIT: 0, MAGAZINE: 0, GRANITE: 0 } } });
  const cr = await C('POST', '/api/world/create', { hard: false }, a.token);
  assert.strictEqual(cr.status, 200);
  const jn = await C('POST', '/api/world/join', { code: cr.body.code }, b.token);
  assert.strictEqual(jn.status, 200);
  assert.strictEqual((await store.getUser(b.id)).itemTaker, null, 'सेटिंग एक बार लागू होकर ख़ाली');
  let st = (await C('GET', '/api/world/state?since=0', null, b.token)).body;
  assert.strictEqual(st.started, false, 'मैच अभी शुरू नहीं');
  assert.strictEqual(st.you.taker.need.GRENADE, 4, 'Item Taker की सेटिंग कमरे में लागू');
  // मेज़बान ने शुरू किया
  assert.strictEqual((await C('POST', '/api/world/start', null, a.token)).status, 200);
  st = (await C('GET', '/api/world/state?since=0', null, a.token)).body;
  assert.strictEqual(st.lobby.active, true);
  assert.strictEqual(st.lobby.stock.MAGAZINE, LOBBY_STOCK.MAGAZINE);
  // खिलाड़ी ने लॉबी से लिया (HTTP)
  r = await C('POST', '/api/world/act', { action: 'lobby_take', arg: { item: 'KNIFE', count: 2 } }, a.token);
  assert.strictEqual(r.status, 200);
  st = (await C('GET', '/api/world/state?since=0', null, a.token)).body;
  assert.strictEqual(st.you.bag.KNIFE, 2);
  assert.strictEqual(st.you.bag.AEROPLANE, 1, 'विमान बैग में, लॉबी से पहले उड़ाने के लिए तैयार');
  assert.strictEqual(st.lobby.stock.KNIFE, LOBBY_STOCK.KNIFE - 2);
  r = await C('POST', '/api/world/act', { action: 'deploy_plane' }, a.token);
  assert.strictEqual(r.status, 200);
  st = (await C('GET', '/api/world/state?since=0', null, a.token)).body;
  assert.strictEqual(st.you.plane.flying, true, 'लॉबी में विमान तैयार');
  // लूट की कार्रवाई अब कोई नहीं: HTTP पर साफ़ त्रुटि
  r = await C('POST', '/api/world/act', { action: 'loot' }, a.token);
  assert.strictEqual(r.body.error, 'bad_action');
  srv.close();
  ok('दुकान: विमान और Item Taker की जाँच, दाम 50 + speed, सेटिंग कमरे में लागू होकर ख़ाली; लॉबी HTTP पर');
  console.log('सारी world_v2 जाँचें पास');
  process.exit(0);
})().catch((e) => { console.log('फ़ेल:', e); process.exit(1); });
