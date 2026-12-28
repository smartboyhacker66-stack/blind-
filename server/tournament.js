// Tournament room state (pure logic, no I/O).
// Creator sets matches (2-4 player names each). Players claim their slot by username.
// A match is played as a race room; first and second place of each match advance.
// Creator decides when to make the final from advancing players.
// Item use (patch, puncture, power patch, slap) is blocked in tournament races.
const crypto = require('crypto');

const MAX_PLAYERS = 3;   // race engine supports 2 or 3 per room
const MIN_PLAYERS = 2;
const tournaments = new Map(); // id -> tournament
const byCreator = new Map();   // creatorId -> id (one open tournament per creator)

function fail(error) { return { ok: false, error }; }

function validNames(matches) {
  if (!Array.isArray(matches) || matches.length === 0 || matches.length > 32) return 'bad_matches';
  const seen = new Set();
  for (const m of matches) {
    if (!Array.isArray(m) || m.length < MIN_PLAYERS || m.length > MAX_PLAYERS) return 'bad_match_size';
    for (const n of m) {
      const k = String(n || '').trim().toLowerCase();
      if (!k) return 'bad_name';
      if (seen.has(k)) return 'duplicate_player';
      seen.add(k);
    }
  }
  return null;
}

function makeMatch(no, names) {
  return {
    no,
    status: 'waiting',              // waiting -> ready -> running -> done
    slots: names.map((n) => ({ name: String(n).trim(), userId: null })),
    results: null,                  // ordered array of userIds, first place first
  };
}

function create(creatorId, matches) {
  if (byCreator.has(creatorId)) {
    const old = tournaments.get(byCreator.get(creatorId));
    if (old && old.status !== 'finished') return fail('creator_has_open_tournament');
  }
  const err = validNames(matches);
  if (err) return fail(err);
  const id = crypto.randomBytes(4).toString('hex');
  const t = {
    id, creatorId, status: 'setup', round: 1, champion: null, createdAt: Date.now(),
    rounds: [matches.map((names, i) => makeMatch(i + 1, names))],
  };
  tournaments.set(id, t);
  byCreator.set(creatorId, id);
  return { ok: true, id };
}

function get(id) { return tournaments.get(id) || null; }

function currentRound(t) { return t.rounds[t.rounds.length - 1]; }

// A player claims the slot with their username. A slot can be claimed once.
function claim(t, userId, username) {
  if (t.status === 'finished') return fail('finished');
  const want = String(username || '').trim().toLowerCase();
  for (const m of currentRound(t)) {
    if (m.status !== 'waiting') continue;
    const slot = m.slots.find((s) => s.name.toLowerCase() === want);
    if (!slot) continue;
    if (slot.userId && slot.userId !== userId) return fail('slot_taken');
    slot.userId = userId;
    if (m.slots.every((s) => s.userId)) m.status = 'ready';
    t.status = 'open';
    return { ok: true, match: m.no };
  }
  return fail('no_slot_for_name');
}

function matchOf(t, matchNo) { return currentRound(t).find((x) => x.no === matchNo) || null; }

function startMatch(t, creatorId, matchNo, code) {
  if (t.creatorId !== creatorId) return fail('not_creator');
  const m = matchOf(t, matchNo);
  if (!m) return fail('no_match');
  if (m.status !== 'ready') return fail('match_not_ready');
  m.status = 'running';
  m.code = code || null;
  return { ok: true, userIds: m.slots.map((s) => s.userId) };
}

// Called by race.js when a tournament race room is done.
function onRaceDone(room) {
  const ref = room && room.tournament;
  if (!ref) return fail('not_tournament');
  const t = tournaments.get(ref.id);
  if (!t) return fail('no_tournament');
  const order = room.players.slice()
    .sort((a, b) => (b.finished - a.finished) || (a.finished ? a.time - b.time : b.pos - a.pos))
    .map((p) => p.id);
  return finishMatch(t, ref.match, order);
}

// Called by the race room when a match ends. orderedUserIds: first place first.
function finishMatch(t, matchNo, orderedUserIds) {
  const m = currentRound(t).find((x) => x.no === matchNo);
  if (!m || m.status !== 'running') return fail('not_running');
  m.status = 'done';
  m.results = orderedUserIds.slice();
  if (currentRound(t).every((x) => x.status === 'done')) t.status = 'round_done';
  return { ok: true };
}

// After a round: first and second of each match advance.
// Creator decides whether to make the next round from them.
function nextRound(t, creatorId) {
  if (t.creatorId !== creatorId) return fail('not_creator');
  if (t.status !== 'round_done') return fail('round_not_done');
  const adv = [];
  for (const m of currentRound(t)) m.results.slice(0, 2).forEach((u) => adv.push(u));
  const names = adv.map((u) => {
    for (const m of currentRound(t)) { const s = m.slots.find((x) => x.userId === u); if (s) return s.name; }
    return '';
  });
  if (names.length < MIN_PLAYERS) { t.status = 'finished'; t.champion = null; return { ok: true, finished: true }; }
  // Up to 4 advancing players form the final; more are grouped in order.
  const groups = [];
  for (let i = 0; i < names.length; i += MAX_PLAYERS) groups.push(names.slice(i, i + MAX_PLAYERS));
  if (groups.length === 1 && groups[0].length < MIN_PLAYERS) { t.status = 'finished'; return { ok: true, finished: true }; }
  // adv and names are in the same order, so slot i gets adv[i].
  const next = groups.map((g, i) => makeMatch(i + 1, g));
  let k = 0;
  for (const m of next) for (const s of m.slots) { s.userId = adv[k]; k += 1; }
  for (const m of next) if (m.slots.every((s) => s.userId)) m.status = 'ready';
  t.rounds.push(next);
  t.round += 1;
  t.status = 'open';
  return { ok: true, round: t.round };
}

function finish(t, creatorId) {
  if (t.creatorId !== creatorId) return fail('not_creator');
  if (t.status !== 'round_done') return fail('round_not_done');
  const m = currentRound(t);
  if (m.length === 1 && m[0].results) t.champion = m[0].results[0] || null;
  t.status = 'finished';
  return { ok: true, champion: t.champion };
}

// What a viewer sees. role: creator | player | audience.
function view(t, userId) {
  const role = t.creatorId === userId ? 'creator'
    : currentRound(t).some((m) => m.slots.some((s) => s.userId === userId)) ? 'player' : 'audience';
  return {
    id: t.id, status: t.status, round: t.round, role, champion: t.champion,
    matches: currentRound(t).map((m) => ({
      no: m.no, status: m.status, code: m.code || null,
      players: m.slots.map((s) => s.name),
      results: m.results ? m.results.map((u) => {
        const s = m.slots.find((x) => x.userId === u); return s ? s.name : '';
      }) : null,
    })),
  };
}

// Race rooms call this. Tournament races allow no items.
function itemsAllowed(room) { return !(room && room.tournament); }

module.exports = { create, get, claim, matchOf, startMatch, finishMatch, onRaceDone, nextRound, finish, view, itemsAllowed, MAX_PLAYERS, MIN_PLAYERS };