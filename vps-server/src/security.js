import crypto from 'node:crypto';
import { config } from './config.js';

const SCRYPT_KEY_LEN = 64;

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
  const derived = crypto.scryptSync(String(plain), salt, SCRYPT_KEY_LEN);
  const storedBuf = Buffer.from(keyHex, 'hex');
  if (derived.length !== storedBuf.length) return false;
  return crypto.timingSafeEqual(derived, storedBuf);
}

export function sha256Hex(value) {
  return crypto.createHash('sha256').update(String(value)).digest('hex');
}

export function generateOpaqueToken() {
  return crypto.randomBytes(36).toString('base64url');
}

export function generatePairingCodeDigits() {
  // Cryptographically random 6-digit numeric code (000000-999999)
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
  const [header, body, signature] = parts;
  const data = `${header}.${body}`;
  const expected = crypto.createHmac('sha256', config.jwtSecret).update(data).digest();
  const actual = base64UrlDecode(signature);
  if (expected.length !== actual.length || !crypto.timingSafeEqual(expected, actual)) {
    return null;
  }
  try {
    const payload = JSON.parse(base64UrlDecode(body).toString('utf8'));
    const nowSec = Math.floor(Date.now() / 1000);
    if (!payload.exp || payload.exp < nowSec) return null;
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
  return `NRPD-${group()}-${group()}-${group()}`;
}

export function maskLicenseKey(rawKey) {
  const clean = String(rawKey).trim().toUpperCase();
  if (clean.length < 4) return 'NRPD-****';
  return `NRPD-••••-••••-${clean.slice(-4)}`;
}
