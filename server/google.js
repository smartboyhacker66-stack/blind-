'use strict';
// Google ID token की जाँच (RS256). ईमेल सर्वर में सहेजा नहीं जाता; सिर्फ़ नाम और "आधिकारिक खाता" का निशान.
const crypto = require('crypto');

function b64url(s) { return Buffer.from(s.replace(/-/g, '+').replace(/_/g, '/'), 'base64'); }

function makeGoogleVerifier({ clientId, fetchJwks, now = () => Date.now() }) {
  let cache = { keys: null, at: 0 };
  async function keys() {
    if (cache.keys && now() - cache.at < 3600000) return cache.keys;
    cache = { keys: await fetchJwks(), at: now() };
    return cache.keys;
  }
  return async function verify(idToken) {
    try {
      const parts = String(idToken || '').split('.');
      if (parts.length !== 3) return null;
      const header = JSON.parse(b64url(parts[0]).toString('utf8'));
      const claims = JSON.parse(b64url(parts[1]).toString('utf8'));
      if (header.alg !== 'RS256') return null;
      const jwk = (await keys()).find((k) => k.kid === header.kid);
      if (!jwk) return null;
      const pub = crypto.createPublicKey({ key: jwk, format: 'jwk' });
      const ok = crypto.verify('RSA-SHA256', Buffer.from(parts[0] + '.' + parts[1]), pub, b64url(parts[2]));
      if (!ok) return null;
      if (!clientId || claims.aud !== clientId) return null;
      if (claims.iss !== 'accounts.google.com' && claims.iss !== 'https://accounts.google.com') return null;
      if (!claims.exp || claims.exp * 1000 < now()) return null;
      if (!claims.sub) return null;
      return { sub: String(claims.sub), name: String(claims.name || '').trim(), email: String(claims.email || '').toLowerCase(), emailVerified: claims.email_verified === true || claims.email_verified === 'true' };
    } catch (e) { return null; }
  };
}

async function fetchGoogleJwks() {
  const res = await fetch('https://www.googleapis.com/oauth2/v3/certs');
  if (!res.ok) throw new Error('jwks');
  return (await res.json()).keys || [];
}

// ---------- Firebase 'Sign in with Google' ----------
// ऐप Firebase Auth से Google लॉगिन करती है और सर्वर को Firebase ID token भेजती है. यहाँ उसकी जाँच होती है (RS256, issuer और audience = Firebase प्रोजेक्ट).
// लौटाया गया sub असली Google आईडी है (firebase.identities['google.com']), इसलिए पहले से जुड़े Google खाते वैसे ही मिलते हैं.
function firebaseProjectId(env = process.env) {
  if (env.FIREBASE_PROJECT_ID) return String(env.FIREBASE_PROJECT_ID).trim();
  let raw = env.FIREBASE_KEY;
  if (!raw) {
    for (const p of ['/etc/secrets/firebase-key.json', './firebase-key.json']) {
      try { raw = require('fs').readFileSync(p, 'utf8'); break; } catch (e) { /* अगला रास्ता */ }
    }
  }
  try { return String(JSON.parse(raw).project_id || '').trim(); } catch (e) { return ''; }
}

function makeFirebaseVerifier({ projectId, fetchJwks = fetchFirebaseJwks, now = () => Date.now() }) {
  let cache = { keys: null, at: 0 };
  async function keyFor(kid) {
    const fresh = cache.keys && now() - cache.at < 3600000;
    let jwk = fresh ? cache.keys.find((k) => k.kid === kid) : null;
    if (!jwk && (!fresh || now() - cache.at > 60000)) {       // अनजान kid: चाबियाँ बदली हो सकती हैं, एक मिनट में एक बार दोबारा लाइए
      cache = { keys: await fetchJwks(), at: now() };
      jwk = cache.keys.find((k) => k.kid === kid);
    }
    return jwk || null;
  }
  return async function verify(idToken) {
    try {
      if (!projectId) return null;
      const parts = String(idToken || '').split('.');
      if (parts.length !== 3) return null;
      const header = JSON.parse(b64url(parts[0]).toString('utf8'));
      const claims = JSON.parse(b64url(parts[1]).toString('utf8'));
      if (header.alg !== 'RS256' || !header.kid) return null;
      const jwk = await keyFor(header.kid);
      if (!jwk) return null;
      const pub = crypto.createPublicKey({ key: jwk, format: 'jwk' });
      if (!crypto.verify('RSA-SHA256', Buffer.from(parts[0] + '.' + parts[1]), pub, b64url(parts[2]))) return null;
      if (claims.aud !== projectId || claims.iss !== 'https://securetoken.google.com/' + projectId) return null;
      if (!claims.exp || claims.exp * 1000 < now()) return null;
      if (!claims.iat || claims.iat * 1000 > now() + 300000) return null;
      if (!claims.sub || typeof claims.sub !== 'string' || claims.sub.length > 128) return null;
      const fb = claims.firebase || {};
      if (fb.sign_in_provider !== 'google.com') return null;    // सिर्फ़ Google से साइन-इन मंज़ूर
      const ids = fb.identities && fb.identities['google.com'];
      const googleSub = Array.isArray(ids) && ids.length ? String(ids[0]) : 'firebase:' + claims.sub;
      return { sub: googleSub, name: String(claims.name || '').trim(), email: String(claims.email || '').toLowerCase(), emailVerified: claims.email_verified === true || claims.email_verified === 'true' };
    } catch (e) { return null; }
  };
}

async function fetchFirebaseJwks() {
  const res = await fetch('https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com', { signal: AbortSignal.timeout(10000) });
  if (!res.ok) throw new Error('jwks');
  return (await res.json()).keys || [];
}

module.exports = { makeGoogleVerifier, fetchGoogleJwks, makeFirebaseVerifier, fetchFirebaseJwks, firebaseProjectId };
