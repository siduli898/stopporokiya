import crypto from 'node:crypto';
import { config } from './config.js';

const SCRYPT_KEY_LEN = 64;

const DISPOSABLE_EMAIL_DOMAINS = new Set([
  '10minutemail.com', '10minutemail.net', 'tempmail.com', 'temp-mail.org', 'tempmailo.com',
  'guerrillamail.com', 'guerrillamail.net', 'guerrillamail.org', 'sharklasers.com', 'grr.la',
  'mailinator.com', 'mailinator.net', 'yopmail.com', 'yopmail.fr', 'yopmail.net',
  'trashmail.com', 'trashmail.net', 'dispostable.com', 'getnada.com', 'nada.email',
  'mohmal.com', 'maildrop.cc', 'fakeinbox.com', 'throwawaymail.com', 'emailondeck.com',
  'mintemail.com', 'mytemp.email', 'burnermail.io', 'tempinbox.com', 'inboxkitten.com',
  'mailnesia.com', 'moakt.com', 'tmail.ws', 'dropmail.me', 'anonaddy.me',
  'mailcatch.com', 'spambog.com', 'tempr.email', 'discard.email', 'crazymailing.com',
  'generator.email', 'fakemail.net', 'tmpmail.org', 'tmpmail.net', 'getairmail.com',
]);

function base64UrlEncode(input) {
  const buf = Buffer.isBuffer(input) ? input : Buffer.from(input, 'utf8');
  return buf.toString('base64').replace(/=/g, '').replace(/\+/g, '-').replace(/\//g, '_');
}

function base64UrlDecode(str) {
  let padded = str.replace(/-/g, '+').replace(/_/g, '/');
  while (padded.length % 4 !== 0) padded += '=';
  return Buffer.from(padded, 'base64');
}

export function hashSecret(plain) {
  const salt = crypto.randomBytes(16).toString('hex');
  const derived = crypto.scryptSync(String(plain), salt, SCRYPT_KEY_LEN).toString('hex');
  return `${salt}:${derived}`;
}

export function verifySecret(plain, stored) {
  if (!plain || !stored || !stored.includes(':')) return false;
  const [salt, keyHex] = stored.split(':');
  if (!salt || !keyHex) return false;
  try {
    const derived = crypto.scryptSync(String(plain), salt, SCRYPT_KEY_LEN);
    const storedBuf = Buffer.from(keyHex, 'hex');
    if (derived.length !== storedBuf.length) return false;
    return crypto.timingSafeEqual(derived, storedBuf);
  } catch {
    return false;
  }
}

export function sha256Hex(value) {
  return crypto.createHash('sha256').update(String(value)).digest('hex');
}

export function constantTimeEqualHex(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false;
  try {
    return crypto.timingSafeEqual(Buffer.from(a, 'hex'), Buffer.from(b, 'hex'));
  } catch {
    return false;
  }
}

export function canonicalizeEmail(rawEmail) {
  const trimmed = String(rawEmail || '').trim().toLowerCase();
  const atIdx = trimmed.indexOf('@');
  if (atIdx <= 0 || atIdx === trimmed.length - 1) return trimmed;
  let local = trimmed.slice(0, atIdx);
  let domain = trimmed.slice(atIdx + 1);

  if (domain === 'googlemail.com') domain = 'gmail.com';
  if (domain === 'gmail.com') {
    const plusIdx = local.indexOf('+');
    if (plusIdx !== -1) local = local.slice(0, plusIdx);
    local = local.replace(/\./g, '');
  } else if (
    domain === 'outlook.com' ||
    domain === 'hotmail.com' ||
    domain === 'live.com' ||
    domain === 'yahoo.com' ||
    domain === 'icloud.com'
  ) {
    const plusIdx = local.indexOf('+');
    if (plusIdx !== -1) local = local.slice(0, plusIdx);
  }
  return `${local}@${domain}`;
}

export function isDisposableEmailDomain(rawEmail) {
  const trimmed = String(rawEmail || '').trim().toLowerCase();
  const atIdx = trimmed.lastIndexOf('@');
  if (atIdx === -1) return false;
  const domain = trimmed.slice(atIdx + 1);
  if (DISPOSABLE_EMAIL_DOMAINS.has(domain)) return true;
  // Check parent domain (e.g., sub.mailinator.com)
  const parts = domain.split('.');
  if (parts.length > 2) {
    const rootDomain = parts.slice(-2).join('.');
    if (DISPOSABLE_EMAIL_DOMAINS.has(rootDomain)) return true;
  }
  return false;
}

export function generateOpaqueToken() {
  return crypto.randomBytes(36).toString('base64url');
}

export function generatePairingCodeDigits() {
  return crypto.randomInt(0, 1_000_000).toString().padStart(6, '0');
}

export function generateEmailOtpDigits() {
  return crypto.randomInt(0, 1_000_000).toString().padStart(6, '0');
}

export function generateEmergencyUnlockCode() {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let out = '';
  for (let i = 0; i < 8; i += 1) {
    out += alphabet[crypto.randomInt(0, alphabet.length)];
  }
  return out;
}

export function signJwt(payload, expiresInSec = config.accessTokenTtlSec) {
  const header = base64UrlEncode(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const nowSec = Math.floor(Date.now() / 1000);
  const fullPayload = {
    ...payload,
    iat: nowSec,
    exp: nowSec + expiresInSec,
  };
  const body = base64UrlEncode(JSON.stringify(fullPayload));
  const data = `${header}.${body}`;
  const sig = crypto.createHmac('sha256', config.jwtSecret).update(data).digest();
  return `${data}.${base64UrlEncode(sig)}`;
}

export function verifyJwt(token) {
  if (!token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  const [headerB64, bodyB64, signature] = parts;
  const data = `${headerB64}.${bodyB64}`;
  const expected = crypto.createHmac('sha256', config.jwtSecret).update(data).digest();
  const actual = base64UrlDecode(signature);
  if (expected.length !== actual.length || !crypto.timingSafeEqual(expected, actual)) {
    return null;
  }
  try {
    const header = JSON.parse(base64UrlDecode(headerB64).toString('utf8'));
    if (!header || header.alg !== 'HS256' || (header.typ && header.typ !== 'JWT')) {
      return null;
    }
    const payload = JSON.parse(base64UrlDecode(bodyB64).toString('utf8'));
    const nowSec = Math.floor(Date.now() / 1000);
    if (!payload.exp || typeof payload.exp !== 'number' || payload.exp < nowSec) return null;
    return payload;
  } catch {
    return null;
  }
}

export function createTurnCredentials(userId, ttlSec = 3600) {
  const expiresAt = Math.floor(Date.now() / 1000) + ttlSec;
  const username = `${expiresAt}:${userId}`;
  const credential = crypto
    .createHmac('sha1', config.turnSecret)
    .update(username)
    .digest('base64');
  return { username, credential };
}

export function generateLicenseKeyString() {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const group = () => {
    let s = '';
    for (let i = 0; i < 4; i += 1) {
      s += alphabet[crypto.randomInt(0, alphabet.length)];
    }
    return s;
  };
  return `ASTH-${group()}-${group()}-${group()}`;
}

export function maskLicenseKey(rawKey) {
  const clean = String(rawKey).trim().toUpperCase();
  const prefix = clean.startsWith('NRPD-') ? 'NRPD' : 'ASTH';
  if (clean.length < 4) return `${prefix}-****`;
  return `${prefix}-••••-••••-${clean.slice(-4)}`;
}
