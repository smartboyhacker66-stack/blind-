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

module.exports = { makeGoogleVerifier, fetchGoogleJwks };
