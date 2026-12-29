import crypto from 'node:crypto';
import fs from 'node:fs';
import { config } from './config.js';

let cachedServiceAccount = null;
let loadedPath = null;
let cachedAccessToken = null;
let cachedAccessTokenExpiryMs = 0;

function base64UrlEncode(input) {
  const buf = Buffer.isBuffer(input) ? input : Buffer.from(input, 'utf8');
  return buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

function loadServiceAccount() {
  const filePath = config.fcmServiceAccountPath;
  if (!filePath) return null;
  if (loadedPath === filePath && cachedServiceAccount) return cachedServiceAccount;
  try {
    if (!fs.existsSync(filePath)) return null;
    const raw = JSON.parse(fs.readFileSync(filePath, 'utf8'));
    if (!raw.project_id || !raw.client_email || !raw.private_key) return null;
    cachedServiceAccount = raw;
    loadedPath = filePath;
    return raw;
  } catch {
    return null;
  }
}

export function isFcmConfigured() {
  return Boolean(loadServiceAccount());
}

async function getOAuthAccessToken(sa, logger) {
  const nowMs = Date.now();
  if (cachedAccessToken && nowMs < cachedAccessTokenExpiryMs - 60_000) {
    return cachedAccessToken;
  }

  const nowSec = Math.floor(nowMs / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const claim = base64UrlEncode(JSON.stringify({
    iss: sa.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: sa.token_uri || 'https://oauth2.googleapis.com/token',
    iat: nowSec,
    exp: nowSec + 3600,
  }));
  const signingInput = `${header}.${claim}`;
  const signer = crypto.createSign('RSA-SHA256');
  signer.update(signingInput);
  signer.end();
  const signature = base64UrlEncode(signer.sign(sa.private_key));
  const assertion = `${signingInput}.${signature}`;

  const tokenUrl = sa.token_uri || 'https://oauth2.googleapis.com/token';
  const body = new URLSearchParams({
    grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
    assertion,
  });

  const resp = await fetch(tokenUrl, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body,
    signal: AbortSignal.timeout(8000),
  });
  if (!resp.ok) {
    if (logger) logger.warn({ status: resp.status }, '[fcm] OAuth token request failed');
    return null;
  }
  const data = await resp.json();
  if (!data.access_token) return null;
  cachedAccessToken = data.access_token;
  cachedAccessTokenExpiryMs = nowMs + (Number(data.expires_in) || 3500) * 1000;
  return cachedAccessToken;
}

export async function sendFcmPushToTokens({
  tokens,
  title,
  body,
  data = {},
  priority = 'HIGH',
  logger = null,
  onInvalidToken = null,
}) {
  const sa = loadServiceAccount();
  if (!sa || !Array.isArray(tokens) || tokens.length === 0) {
    return { configured: Boolean(sa), attempted: 0, sent: 0 };
  }

  let accessToken;
  try {
    accessToken = await getOAuthAccessToken(sa, logger);
  } catch (err) {
    if (logger) logger.warn(err, '[fcm] Failed to mint access token');
    return { configured: true, attempted: tokens.length, sent: 0 };
  }
  if (!accessToken) {
    return { configured: true, attempted: tokens.length, sent: 0 };
  }

  const endpoint = `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(sa.project_id)}/messages:send`;
  const stringData = {};
  for (const [k, v] of Object.entries(data)) {
    stringData[String(k)] = v == null ? '' : String(v);
  }
  if (title) stringData.title = String(title).slice(0, 120);
  if (body) stringData.body = String(body).slice(0, 240);

  let sent = 0;
  for (const token of tokens) {
    try {
      const resp = await fetch(endpoint, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${accessToken}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          message: {
            token,
            data: stringData,
            android: {
              priority: priority === 'HIGH' ? 'HIGH' : 'NORMAL',
              ttl: '86400s',
            },
          },
        }),
        signal: AbortSignal.timeout(8000),
      });

      if (resp.ok) {
        sent += 1;
      } else {
        const text = await resp.text().catch(() => '');
        if ((resp.status === 404 || text.includes('UNREGISTERED')) && typeof onInvalidToken === 'function') {
          onInvalidToken(token);
        } else if (logger) {
          logger.warn({ status: resp.status, text: text.slice(0, 200) }, '[fcm] Push rejected');
        }
      }
    } catch (err) {
      if (logger) logger.warn(err, '[fcm] Push transport error');
    }
  }

  return { configured: true, attempted: tokens.length, sent };
}
