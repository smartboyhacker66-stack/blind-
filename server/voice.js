'use strict';
// वॉइस चैट की सिग्नलिंग (WebRTC के लिए). सिर्फ़ Golden Pass वाले खिलाड़ी. सब कुछ मेमोरी में, थोड़े समय के लिए.
const TTL_MS = 10 * 60 * 1000;   // 10 मिनट बाद बातचीत अपने-आप बंद
const MAX_SESSIONS = 200;        // सर्वर पर ज़्यादा बोझ न पड़े
const MAX_DATA = 8000;           // एक संदेश का आकार सीमित

class VoiceHub {
  constructor(now = Date.now) {
    this.now = now;
    this.sessions = new Map();
    this.seq = 0;
  }

  cleanup(t = this.now()) {
    // बंद बातचीत 60 सेकंड तक रहती है, ताकि दूसरे खिलाड़ी का आख़िरी संदेश पहुँच जाए
    for (const [id, s] of this.sessions) if ((s.closed && t - (s.closedAt || 0) > 60000) || t - s.at > TTL_MS) this.sessions.delete(id);
  }

  busy(uid) {
    for (const s of this.sessions.values()) if (!s.closed && (s.a.id === uid || s.b.id === uid)) return true;
    return false;
  }

  invite(from, to, t = this.now()) {
    this.cleanup(t);
    if (this.sessions.size >= MAX_SESSIONS) return { error: 'busy_server' };
    if (this.busy(from.id) || this.busy(to.id)) return { error: 'already_in_call' };
    const id = `v${++this.seq}${Math.random().toString(36).slice(2, 8)}`;
    this.sessions.set(id, { id, a: from, b: to, state: 'ringing', at: t, closed: false, msgs: [] });
    this.push(id, to.id, 'invite', { from: from.name });
    return { id };
  }

  push(id, to, type, data) {
    const s = this.sessions.get(id);
    if (!s) return;
    this.seq += 1;
    s.msgs.push({ seq: this.seq, to, type, data: data === undefined ? null : data });
    if (s.msgs.length > 200) s.msgs.splice(0, s.msgs.length - 200);
  }

  other(s, uid) { return s.a.id === uid ? s.b : s.a; }

  accept(uid, id, t = this.now()) {
    const s = this.sessions.get(String(id || ''));
    if (!s || s.closed) return { error: 'not_found' };
    if (s.b.id !== uid || s.state !== 'ringing') return { error: 'not_allowed' };
    s.state = 'active'; s.at = t;
    this.push(id, s.a.id, 'accepted', { by: s.b.name });
    return { ok: true };
  }

  decline(uid, id) {
    const s = this.sessions.get(String(id || ''));
    if (!s || s.closed) return { error: 'not_found' };
    if (s.b.id !== uid) return { error: 'not_allowed' };
    s.closed = true; s.closedAt = this.now();
    this.push(id, s.a.id, 'declined', {});
    return { ok: true };
  }

  end(uid, id) {
    const s = this.sessions.get(String(id || ''));
    if (!s) return { error: 'not_found' };
    if (s.a.id !== uid && s.b.id !== uid) return { error: 'not_allowed' };
    if (!s.closed) this.push(id, this.other(s, uid).id, 'ended', {});
    s.closed = true; s.closedAt = this.now();
    return { ok: true };
  }

  signal(uid, id, kind, data) {
    const s = this.sessions.get(String(id || ''));
    if (!s || s.closed || s.state !== 'active') return { error: 'not_active' };
    if (s.a.id !== uid && s.b.id !== uid) return { error: 'not_allowed' };
    if (!['offer', 'answer', 'candidate'].includes(kind)) return { error: 'bad_kind' };
    const text = JSON.stringify(data == null ? null : data);
    if (text.length > MAX_DATA) return { error: 'too_big' };
    this.push(id, this.other(s, uid).id, kind, data);
    return { ok: true };
  }

  // मेरे लिए जो संदेश बचे हैं (since के बाद) और मेरी बातचीत की स्थिति
  state(uid, since = 0) {
    const mine = [];
    for (const s of this.sessions.values()) {
      if (s.a.id !== uid && s.b.id !== uid) continue;
      for (const m of s.msgs) if (m.to === uid && m.seq > since) mine.push({ id: s.id, seq: m.seq, type: m.type, data: m.data, peer: this.other(s, uid).name });
    }
    mine.sort((x, y) => x.seq - y.seq);
    return { msgs: mine.slice(0, 100), seq: this.seq };
  }
}

module.exports = { VoiceHub, TTL_MS, MAX_SESSIONS, MAX_DATA };
