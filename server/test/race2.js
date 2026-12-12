'use strict';
const assert = require('assert');
const { Race, VEHICLES, LENGTHS } = require('../race.js');
let n = 0; const ok = (m) => console.log(`${++n} ठीक: ${m}`);
const U = (id) => ({ id, name: 'P' + id });

// 1) तीन खिलाड़ी: तीसरे के जुड़ते ही गिनती; सबकी स्थिति और क्रम
let R = new Race(() => 0);
const code = R.create(U('a'), { max: 3, vehicle: 'car_sport', length: 1000 }).code;
assert.strictEqual(R.state('a', 0).status, 'waiting');
assert.ok(R.join(U('b'), code, 'bike_nimble').code);
assert.strictEqual(R.state('a', 0).status, 'waiting');      // 3 की जगह में अभी 2
assert.ok(R.join(U('c'), code, 'car_heavy').code);
assert.strictEqual(R.join(U('d'), code).error, 'not_found');  // शुरू होने के बाद या भरा हुआ
let st = R.state('a', 1000); assert.strictEqual(st.status, 'countdown'); assert.strictEqual(st.others.length, 2);
assert.strictEqual(st.length, 1000);
['a', 'b', 'c'].forEach((id) => R.input(id, { gas: true }, 6000));
let t = 6000, fin;
for (let i = 0; i < 300; i++) { t += 1000; fin = R.state('a', t); if (fin.status === 'done') break; }
assert.strictEqual(fin.status, 'done'); assert.strictEqual(fin.results.length, 3);
assert.ok(fin.results[0].finished); assert.ok(fin.rank >= 1 && fin.rank <= 3);
ok('तीन खिलाड़ी, 1000 मीटर, गिनती, क्रम और नतीजे');

// 2) गाड़ियों की खासियत अलग: स्पोर्ट कार ज़्यादा तेज़, भारी कार धीमी पर ब्रेक अच्छा
R = new Race(() => 0);
const c2 = R.create(U('x'), { vehicle: 'car_sport', length: 3000 }).code; R.join(U('y'), c2, 'car_heavy');
R.state('x', 6000); R.input('x', { gas: true }, 6000); R.input('y', { gas: true }, 6000);
const s2 = R.state('x', 40000);
assert.ok(s2.you.kmh > s2.opp.kmh, `स्पोर्ट ${s2.you.kmh} > भारी ${s2.opp.kmh}`);
assert.ok(VEHICLES.car_heavy.brake > VEHICLES.car_sport.brake && VEHICLES.car_sport.vmax > VEHICLES.car_heavy.vmax);
assert.strictEqual(Object.keys(VEHICLES).length, 7);
ok('हर गाड़ी की अपनी रफ़्तार, पकड़ और ब्रेक');

// 3) खुली लॉबी: सिर्फ़ इंतज़ार वाले कमरे दिखें; भरने पर हट जाएँ
R = new Race(() => 0);
const l1 = R.create(U('h1'), { vehicle: 'bike_cruiser' }).code;
const l2 = R.create(U('h2'), { max: 3, length: 500 }).code;
let lob = R.lobby(); assert.strictEqual(lob.length, 2);
assert.ok(lob.find((r) => r.code === l2 && r.max === 3 && r.length === 500));
R.join(U('g1'), l1, 'bike_sprint');       // l1 भर गया (2/2), शुरू
lob = R.lobby(); assert.deepStrictEqual(lob.map((r) => r.code), [l2]);
R.leave('h2'); assert.strictEqual(R.lobby().length, 0);   // मेज़बान गया तो कमरा बंद
ok('खुली लॉबी: खुले कमरे दिखे, भरे या बंद कमरे हटे');

// 4) मेज़बान "अभी शुरू करें" (3 की जगह 2 आने पर)
R = new Race(() => 0);
const c4 = R.create(U('m'), { max: 3 }).code;
assert.strictEqual(R.start('m').error, 'not_ready');
R.join(U('n'), c4);
assert.strictEqual(R.start('n').error, 'not_host');
assert.strictEqual(R.start('m').ok, true);
assert.strictEqual(R.state('m', 100).status, 'countdown');
ok('मेज़बान ही शुरू कर सकता है, कम से कम दो खिलाड़ी चाहिए');

// 5) बीच में एक छोड़े तो बाक़ी दो चलते रहें; दो छोड़ें तो आख़िरी जीतता है
R = new Race(() => 0);
const c5 = R.create(U('p'), { max: 3 }).code; R.join(U('q'), c5); R.join(U('r'), c5);
R.state('p', 6000); R.leave('q');
assert.notStrictEqual(R.state('p', 6100).status, 'done');
R.leave('r');
assert.strictEqual(R.state('p', 6200).status, 'done'); assert.strictEqual(R.state('p', 6200).winner, 'you');
ok('बीच में छोड़ने पर रेस जारी, और आख़िरी बचा खिलाड़ी जीतता है');

// 6) दूरी के विकल्प
assert.deepStrictEqual(LENGTHS, [500, 1000, 1500, 3000, 5000, 10000, 20000]);
R = new Race(() => 0); const c6 = R.create(U('z'), { length: 777 }).code;
assert.strictEqual(R.state('z', 0).length, 1500);   // ग़लत दूरी पर डिफ़ॉल्ट
ok('दूरी 500 से 20000 मीटर; ग़लत मान पर 1500');

// 7) ईंधन ख़त्म: रुकना, 15 सेकंड की चेतावनी, फिर टक्कर और बिगड़े पुर्ज़े; समय रहते निकलने पर बचाव
{
  const R7 = new Race(() => 0);
  const c7 = R7.create(U('f'), { vehicle: 'car_heavy', fuel: 0.5, length: 3000 }).code; R7.join(U('g'), c7, 'bike_sprint', 50);
  R7.state('f', 6000); R7.input('f', { gas: true }, 6000); R7.input('g', { gas: true }, 6000);
  let tt = 6000, ev = false;
  for (let i = 0; i < 60 && !ev; i++) { tt += 1000; const s = R7.state('f', tt); if (s.you.stalled) ev = true; }
  assert.ok(ev, 'ईंधन ख़त्म होकर गाड़ी रुकनी चाहिए');
  let s7 = R7.state('f', tt); assert.ok(s7.you.evacLeft > 0 && s7.you.evacLeft <= 15);
  assert.ok(s7.events.some((e) => e.type === 'fuel_empty' && e.who === 'you'));
  for (let i = 0; i < 20; i++) { tt += 1000; s7 = R7.state('f', tt); if (s7.you.crashed) break; }
  assert.ok(s7.you.crashed && s7.you.destroyed.length === 2);
  assert.ok(R7.damage('f').parts.length === 2); assert.strictEqual(R7.damage('f'), null);
  const c7b = R7.create(U('h'), { vehicle: 'bike_sprint', fuel: 0.3, length: 3000 }).code; R7.join(U('i'), c7b, 'bike_sprint', 50);
  R7.state('h', 6000); R7.input('h', { gas: true }, 6000);
  let t2 = 6000; for (let i = 0; i < 40; i++) { t2 += 1000; if (R7.state('h', t2).you.stalled) break; }
  R7.leave('h');
  assert.ok(!R7.state('i', t2 + 1000).events.some((e) => e.type === 'crash'));
  ok('ईंधन ख़त्म: गाड़ी रुकी, 15 सेकंड की गिनती, न निकलने पर टक्कर और दो पुर्ज़े बिगड़े, समय रहते निकलने पर बचे');
}

// 8) थप्पड़
{
  const R8 = new Race(() => 0);
  const c8 = R8.create(U('s1'), { max: 3 }).code; R8.join(U('s2'), c8);
  assert.strictEqual(R8.slap('s1', 'nobody', 100).error, 'no_target');
  assert.strictEqual(R8.slap('s1', 'Ps2', 100).ok, true);
  assert.strictEqual(R8.slap('s1', 'Ps2', 200).error, 'too_fast');
  assert.strictEqual(R8.slap('s1', 'Ps2', 4000).ok, true);
  const e = R8.state('s2', 5000).events.filter((x) => x.type === 'slap');
  assert.ok(e.length === 2 && e[0].toYou === true && e[0].name === 'Ps1');
  assert.deepStrictEqual(R8.state('s2', 5000).names, ['Ps1', 'Ps2']);
  ok('थप्पड़: एक ही कमरे के खिलाड़ी को, तेज़ी की सीमा, घटना सामने वाले को दिखी');
}

// 9) लंबी दौड़ का मोड़ और निम्बल बाइक की स्पीड-ब्रेकर
{
  const { curvesFor } = require('../race.js');
  assert.ok(curvesFor(20000).length < 25 && curvesFor(1500).length >= 3);
  const R9 = new Race(() => 0);
  const c9 = R9.create(U('n1'), { vehicle: 'bike_nimble', length: 3000 }).code; R9.join(U('n2'), c9, 'bike_nimble', 50);
  R9.state('n1', 6000); R9.input('n1', { gas: true }, 6000); R9.input('n2', { gas: true }, 6000);
  let t9 = 6000, bumps = 0;
  for (let i = 0; i < 80; i++) { t9 += 1000; bumps = R9.state('n1', t9).events.filter((x) => x.type === 'bump').length; if (bumps > 0) break; }
  assert.ok(bumps > 0);
  ok('लंबी दौड़ में मोड़ कम; निम्बल बाइक स्पीड-ब्रेकर पर धीमी');
}
console.log('\nसारी रेस जाँचें पास');
