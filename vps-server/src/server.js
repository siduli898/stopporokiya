import Fastify from 'fastify';
import cors from '@fastify/cors';
import rateLimit from '@fastify/rate-limit';
import websocket from '@fastify/websocket';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { config } from './config.js';
import {
  buildAlertDto,
  buildDeviceDto,
  buildLicenseDto,
  buildSafeZoneDto,
  isUserEntitled,
  openDatabase,
} from './db.js';
import {
  canonicalizeEmail,
  constantTimeEqualHex,
  createTurnCredentials,
  generateEmailOtpDigits,
  generateEmergencyUnlockCode,
  generateOpaqueToken,
  generatePairingCodeDigits,
  hashSecret,
  isDisposableEmailDomain,
  sha256Hex,
  signJwt,
  verifyJwt,
  verifySecret,
} from './security.js';
import { isSmtpConfigured, sendOtpEmail } from './mailer.js';
import { isFcmConfigured, sendFcmPushToTokens } from './fcm.js';

const db = openDatabase();
const fastify = Fastify({ logger: true, trustProxy: true });

const MAX_FAILED_LOGINS = 5;
const LOGIN_LOCK_MS = 15 * 60_000;
const MAX_OTP_ATTEMPTS = 5;
const OTP_RESEND_COOLDOWN_MS = 60_000;

await fastify.register(cors, {
  origin: (origin, cb) => {
    if (!origin) return cb(null, true); // Native Android clients send no Origin header
    if (config.corsAllowedOrigins.includes(origin)) return cb(null, true);
    return cb(null, false);
  },
  credentials: true,
});

await fastify.register(rateLimit, {
  max: 120,
  timeWindow: '1 minute',
});

await fastify.register(websocket, {
  options: { maxPayload: 128 * 1024 },
});

// Standard HTTP security headers on every response
fastify.addHook('onSend', async (_request, reply, payload) => {
  reply.header('X-Content-Type-Options', 'nosniff');
  reply.header('X-Frame-Options', 'DENY');
  reply.header('Referrer-Policy', 'no-referrer');
  reply.header('Permissions-Policy', 'geolocation=(), microphone=(), camera=()');
  if (config.nodeEnv === 'production') {
    reply.header('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
  }
  return payload;
});

// In-memory WebSocket registries scoped strictly by parent user ID and device ID
// parentSockets: userId -> Set<{ socket, sessionId }>
const parentSockets = new Map();
const childSockets = new Map(); // deviceId -> WebSocket

function addParentSocket(userId, entry) {
  if (!parentSockets.has(userId)) parentSockets.set(userId, new Set());
  parentSockets.get(userId).add(entry);
}

function removeParentSocket(userId, entry) {
  const set = parentSockets.get(userId);
  if (!set) return;
  set.delete(entry);
  if (set.size === 0) parentSockets.delete(userId);
}

function disconnectParentSockets(userId, { keepSessionId = null, onlySessionId = null } = {}) {
  const set = parentSockets.get(userId);
  if (!set) return;
  for (const entry of [...set]) {
    if (onlySessionId && entry.sessionId !== onlySessionId) continue;
    if (keepSessionId && entry.sessionId === keepSessionId) continue;
    try {
      entry.socket.close(4001, 'Session revoked');
    } catch {
      // Ignore already-closed sockets
    }
    set.delete(entry);
  }
  if (set.size === 0) parentSockets.delete(userId);
}

function sendToParent(userId, payload) {
  const set = parentSockets.get(userId);
  if (!set) return false;
  const serialized = JSON.stringify(payload);
  let delivered = false;
  for (const entry of set) {
    if (entry.socket.readyState === 1) {
      entry.socket.send(serialized);
      delivered = true;
    }
  }
  return delivered;
}

function getAccessibleDevice(deviceId, userId) {
  const owned = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, userId);
  if (owned) return { device: owned, role: 'owner' };
  const shared = db.prepare(`
    SELECT d.*
    FROM devices d
    INNER JOIN co_parent_links l ON l.device_id = d.id
    WHERE d.id = ? AND l.co_parent_id = ? AND l.status = 'active'
    LIMIT 1
  `).get(deviceId, userId);
  if (shared) return { device: shared, role: 'co_parent' };
  return null;
}

function getDeviceParentIds(deviceId, ownerParentId) {
  const ids = new Set();
  if (ownerParentId) ids.add(ownerParentId);
  const rows = db.prepare(`
    SELECT co_parent_id FROM co_parent_links
    WHERE device_id = ? AND status = 'active'
  `).all(deviceId);
  for (const r of rows) ids.add(r.co_parent_id);
  return [...ids];
}

function sendToDeviceParents(deviceId, ownerParentId, payload) {
  const recipients = getDeviceParentIds(deviceId, ownerParentId);
  let delivered = false;
  for (const uid of recipients) {
    if (sendToParent(uid, payload)) delivered = true;
  }
  return delivered;
}

function generateCoParentInviteCode() {
  const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const bytes = crypto.randomBytes(6);
  let code = '';
  for (let i = 0; i < 6; i += 1) {
    code += alphabet[bytes[i] % alphabet.length];
  }
  return code;
}

function sendToChild(deviceId, payload) {
  const sock = childSockets.get(deviceId);
  if (!sock || sock.readyState !== 1) return false;
  sock.send(JSON.stringify(payload));
  return true;
}

function sanitizeDeviceLabel(raw) {
  const cleaned = String(raw || '').replace(/[\r\n\t]+/g, ' ').trim().slice(0, 64);
  return cleaned || 'Astha Nest Device';
}

function computeDeviceClaimHash(rawFingerprint) {
  const clean = String(rawFingerprint || '').trim();
  if (clean.length < 16 || clean.length > 160) return null;
  return sha256Hex(`device:${clean.toLowerCase()}`);
}

function hasExistingTrialClaim(canonicalEmail, deviceClaimHash) {
  const emailClaim = db.prepare('SELECT 1 FROM trial_claims WHERE claim_hash = ?').get(sha256Hex(`email:${canonicalEmail}`));
  if (emailClaim) return true;
  if (deviceClaimHash) {
    const deviceClaim = db.prepare('SELECT 1 FROM trial_claims WHERE claim_hash = ?').get(deviceClaimHash);
    if (deviceClaim) return true;
  }
  return false;
}

function issueParentTokens(userRow, meta = {}) {
  const nowMs = Date.now();
  const sessionId = meta.sessionId || crypto.randomUUID();
  const deviceLabel = sanitizeDeviceLabel(meta.deviceLabel);
  const userAgent = meta.userAgent ? String(meta.userAgent).slice(0, 180) : null;
  const tokenVersion = Number(userRow.token_version || 0);

  const accessToken = signJwt(
    {
      sub: userRow.id,
      role: 'parent',
      email: userRow.email,
      tv: tokenVersion,
      sid: sessionId,
    },
    config.accessTokenTtlSec,
  );
  const refreshToken = generateOpaqueToken();
  const refreshExpiresMs = nowMs + config.refreshTokenTtlDays * 86_400_000;

  db.prepare(`
    INSERT INTO refresh_tokens (
      token_hash, user_id, session_id, device_label, user_agent,
      last_used_at_ms, expires_at_ms, revoked, created_at_ms
    ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)
  `).run(
    sha256Hex(refreshToken),
    userRow.id,
    sessionId,
    deviceLabel,
    userAgent,
    nowMs,
    refreshExpiresMs,
    nowMs,
  );

  const canon = userRow.canonical_email || canonicalizeEmail(userRow.email);
  const trialEligible = !hasExistingTrialClaim(canon, userRow.signup_device_hash || null);

  return {
    accessToken,
    refreshToken,
    sessionId,
    parentName: userRow.name,
    parentEmail: userRow.email,
    emailVerified: Boolean(userRow.email_verified),
    trialEligible,
    license: buildLicenseDto(userRow, nowMs),
  };
}

function getBearerPayload(request) {
  const header = request.headers.authorization || '';
  if (!header.startsWith('Bearer ')) return null;
  return verifyJwt(header.slice(7).trim());
}

function validateParentPayload(payload) {
  if (!payload || payload.role !== 'parent' || !payload.sub) return null;
  const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(payload.sub);
  if (!userRow) return null;

  const expectedTv = Number(userRow.token_version || 0);
  const tokenTv = payload.tv === undefined ? 0 : Number(payload.tv);
  if (tokenTv !== expectedTv) return null;

  if (payload.sid) {
    const activeSession = db.prepare(`
      SELECT session_id
      FROM refresh_tokens
      WHERE session_id = ? AND user_id = ? AND revoked = 0 AND expires_at_ms > ?
      LIMIT 1
    `).get(String(payload.sid), userRow.id, Date.now());
    if (!activeSession) return null;
  }

  return {
    payload,
    userRow,
    sessionId: payload.sid ? String(payload.sid) : null,
  };
}

function requireParent(request, reply) {
  const auth = validateParentPayload(getBearerPayload(request));
  if (!auth) {
    reply.code(401).send({ error: 'unauthorized', message: 'Valid Astha Nest session required.' });
    return null;
  }
  return auth;
}

function requireEntitledParent(request, reply) {
  const auth = requireParent(request, reply);
  if (!auth) return null;
  if (config.requireEmailVerification && !auth.userRow.email_verified) {
    reply.code(403).send({
      error: 'email_unverified',
      message: 'Verify your email address to unlock this feature.',
    });
    return null;
  }
  if (!isUserEntitled(auth.userRow, Date.now())) {
    reply.code(403).send({
      error: 'subscription_required',
      message: 'Your trial or license has expired. Activate a license key to continue.',
    });
    return null;
  }
  return auth;
}

function requireActiveChild(request, reply) {
  const payload = getBearerPayload(request);
  if (!payload || payload.role !== 'child' || !payload.deviceId || !payload.parentId) {
    reply.code(401).send({ error: 'unauthorized', message: 'Valid Astha Bird device token required.' });
    return null;
  }
  const deviceRow = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?')
    .get(payload.deviceId, payload.parentId);
  if (!deviceRow) {
    reply.code(401).send({ error: 'unpaired', message: 'Device is no longer paired.' });
    return null;
  }
  return { payload, deviceRow };
}

function isValidEmail(email) {
  return typeof email === 'string' && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());
}

function createEmailOtp(userId, email, purpose) {
  const nowMs = Date.now();
  const code = generateEmailOtpDigits();
  const expiresAtMs = nowMs + config.emailOtpTtlMinutes * 60_000;
  const codeHash = sha256Hex(`${purpose}:${userId}:${code}`);

  db.prepare('UPDATE email_otps SET used = 1 WHERE user_id = ? AND purpose = ? AND used = 0')
    .run(userId, purpose);
  db.prepare(`
    INSERT INTO email_otps (id, user_id, email, purpose, code_hash, attempts, expires_at_ms, used, created_at_ms)
    VALUES (?, ?, ?, ?, ?, 0, ?, 0, ?)
  `).run(crypto.randomUUID(), userId, email, purpose, codeHash, expiresAtMs, nowMs);

  return { code, expiresAtMs };
}

function verifyEmailOtp(userId, purpose, inputCode) {
  const cleanCode = String(inputCode || '').trim();
  if (!/^\d{6}$/.test(cleanCode)) {
    return { ok: false, status: 400, error: 'invalid_code', message: 'Enter the 6-digit verification code.' };
  }
  const nowMs = Date.now();
  const row = db.prepare(`
    SELECT * FROM email_otps
    WHERE user_id = ? AND purpose = ? AND used = 0
    ORDER BY created_at_ms DESC
    LIMIT 1
  `).get(userId, purpose);

  if (!row || row.expires_at_ms <= nowMs) {
    return { ok: false, status: 400, error: 'code_expired', message: 'Code is invalid or expired. Request a new one.' };
  }
  if (row.attempts >= MAX_OTP_ATTEMPTS) {
    db.prepare('UPDATE email_otps SET used = 1 WHERE id = ?').run(row.id);
    return { ok: false, status: 429, error: 'too_many_attempts', message: 'Too many wrong attempts. Request a new code.' };
  }

  const expectedHash = sha256Hex(`${purpose}:${userId}:${cleanCode}`);
  if (!constantTimeEqualHex(row.code_hash, expectedHash)) {
    db.prepare('UPDATE email_otps SET attempts = attempts + 1 WHERE id = ?').run(row.id);
    return { ok: false, status: 400, error: 'invalid_code', message: 'Incorrect verification code.' };
  }

  db.prepare('UPDATE email_otps SET used = 1 WHERE id = ?').run(row.id);
  return { ok: true };
}

function haversineMeters(lat1, lng1, lat2, lng2) {
  const toRad = (deg) => (deg * Math.PI) / 180;
  const R = 6_371_000;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a = Math.sin(dLat / 2) ** 2
    + Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(a));
}

const ALLOWED_ALERT_TYPES = new Set([
  'SIM_CHANGED',
  'SIM_REMOVED',
  'GPS_OFF',
  'AIRPLANE_ON',
  'WRONG_PIN',
  'ADMIN_DISABLED',
  'BATTERY_LOW',
  'SAFE_ZONE_EXIT',
  'SAFE_ZONE_ENTER',
  'LOCK_CHANGED',
]);

const ALLOWED_ALERT_SEVERITIES = new Set(['CRITICAL', 'WARNING', 'INFO']);

function createAndBroadcastAlert({
  parentId,
  deviceId,
  deviceName,
  type,
  severity,
  title,
  message,
  occurredAtMs = Date.now(),
}) {
  const safeType = ALLOWED_ALERT_TYPES.has(type) ? type : 'ADMIN_DISABLED';
  const safeSeverity = ALLOWED_ALERT_SEVERITIES.has(severity) ? severity : 'WARNING';
  const safeTitle = String(title || 'Safety Alert').trim().slice(0, 120);
  const safeMessage = String(message || '').trim().slice(0, 240);
  const safeDeviceName = String(deviceName || 'Astha Bird').trim().slice(0, 60);
  const id = crypto.randomUUID();

  db.prepare(`
    INSERT INTO safety_alerts (
      id, parent_id, device_id, device_name, type, severity, title, message, is_read, occurred_at_ms
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?)
  `).run(id, parentId, deviceId, safeDeviceName, safeType, safeSeverity, safeTitle, safeMessage, occurredAtMs);

  const dto = {
    id,
    deviceId,
    deviceName: safeDeviceName,
    type: safeType,
    severity: safeSeverity,
    title: safeTitle,
    message: safeMessage,
    isRead: false,
    occurredAtMs,
  };

  sendToDeviceParents(deviceId, parentId, { type: 'alert.new', alert: dto });

  // Fire-and-forget FCM push when configured (fans out to owner + active co-parents)
  const recipientIds = getDeviceParentIds(deviceId, parentId);
  const placeholders = recipientIds.map(() => '?').join(',');
  const tokenRows = recipientIds.length > 0
    ? db.prepare(`SELECT token FROM push_tokens WHERE user_id IN (${placeholders})`).all(...recipientIds)
    : [];
  if (tokenRows.length > 0 && isFcmConfigured()) {
    const tokens = tokenRows.map((r) => r.token);
    sendFcmPushToTokens({
      tokens,
      title: `${safeDeviceName}: ${safeTitle}`,
      body: safeMessage,
      priority: safeSeverity === 'CRITICAL' ? 'HIGH' : 'NORMAL',
      data: {
        alertId: id,
        deviceId,
        deviceName: safeDeviceName,
        alertType: safeType,
        severity: safeSeverity,
        occurredAtMs: String(occurredAtMs),
      },
      logger: fastify.log,
      onInvalidToken: (badToken) => {
        db.prepare('DELETE FROM push_tokens WHERE token = ?').run(badToken);
      },
    }).catch((err) => fastify.log.warn(err, '[fcm] Dispatch failed'));
  }

  return dto;
}

function evaluateSafeZones(deviceId, parentId, lat, lng, occurredAtMs) {
  const zones = db.prepare('SELECT * FROM safe_zones WHERE device_id = ? AND is_active = 1').all(deviceId);
  if (zones.length === 0) return;
  const device = db.prepare('SELECT name FROM devices WHERE id = ?').get(deviceId);
  const deviceName = device ? device.name : 'Astha Bird Device';

  for (const zone of zones) {
    const dist = haversineMeters(lat, lng, zone.latitude, zone.longitude);
    const nextState = dist <= zone.radius_meters ? 'inside' : 'outside';
    const prevState = zone.last_state;
    if (prevState !== nextState) {
      db.prepare('UPDATE safe_zones SET last_state = ?, updated_at_ms = ? WHERE id = ?')
        .run(nextState, occurredAtMs, zone.id);
      if (prevState === 'inside' || prevState === 'outside' || nextState === 'outside') {
        const isExit = nextState === 'outside';
        sendToDeviceParents(deviceId, parentId, {
          type: 'geofence.alert',
          zoneId: zone.id,
          zoneName: zone.name,
          deviceId,
          deviceName,
          transition: isExit ? 'exit' : 'enter',
          latitude: lat,
          longitude: lng,
          distanceMeters: Math.round(dist),
          occurredAtMs,
        });
        createAndBroadcastAlert({
          parentId,
          deviceId,
          deviceName,
          type: isExit ? 'SAFE_ZONE_EXIT' : 'SAFE_ZONE_ENTER',
          severity: isExit ? 'CRITICAL' : 'INFO',
          title: isExit ? `Left ${zone.name}` : `Arrived at ${zone.name}`,
          message: isExit
            ? `${deviceName} moved outside safe zone "${zone.name}" (${Math.round(dist)}m away).`
            : `${deviceName} entered safe zone "${zone.name}".`,
          occurredAtMs,
        });
      }
    }
  }
}

function readReleasesManifest() {
  const manifestPath = path.resolve(path.dirname(config.databasePath), 'releases.json');
  try {
    if (!fs.existsSync(manifestPath)) return null;
    return JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  } catch (err) {
    fastify.log.warn(err, 'Failed to parse releases.json');
    return null;
  }
}

function validateAllowedUpdateUrl(rawUrl) {
  if (typeof rawUrl !== 'string') return null;
  const trimmed = rawUrl.trim();
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'https:') return null;
    const host = parsed.hostname.toLowerCase();
    if (!config.updateAllowedHosts.includes(host)) return null;
    return parsed.toString();
  } catch {
    return null;
  }
}

function normalizeUpdateAppKey(raw) {
  const value = String(raw || '').trim().toLowerCase();
  if (value === 'nest' || value === 'parent') return { query: value, canonical: 'nest', fallback: 'parent' };
  if (value === 'bird' || value === 'child') return { query: value, canonical: 'bird', fallback: 'child' };
  return null;
}

// ---------------------------------------------------------------------------
// Health Check & Self-Hosted App Update Check
// ---------------------------------------------------------------------------
fastify.get('/health', async () => ({
  status: 'ok',
  version: '1.3.0',
  smtpConfigured: isSmtpConfigured(),
  fcmConfigured: isFcmConfigured(),
  serverTimeMs: Date.now(),
}));

fastify.get('/api/v1/app/update', async (request, reply) => {
  const normalized = normalizeUpdateAppKey(request.query && request.query.app);
  const currentCode = Number((request.query && request.query.versionCode) || 0);
  if (!normalized) {
    return reply.code(400).send({ error: 'invalid_app', message: 'Query parameter app must be nest, bird, parent, or child.' });
  }
  const safeCurrent = Number.isFinite(currentCode) && currentCode > 0 ? Math.floor(currentCode) : 0;
  const manifest = readReleasesManifest();
  const entry = manifest && (manifest[normalized.canonical] || manifest[normalized.fallback]);
  if (!entry || !Number.isFinite(Number(entry.versionCode))) {
    return reply.send({
      app: normalized.query,
      updateAvailable: false,
      latestVersionCode: safeCurrent,
      latestVersionName: '',
      mandatory: false,
      releaseNotes: '',
      apkUrl: null,
      sha256: null,
    });
  }

  const latestCode = Math.floor(Number(entry.versionCode));
  const apkUrl = validateAllowedUpdateUrl(entry.apkUrl);
  return reply.send({
    app: normalized.query,
    updateAvailable: latestCode > safeCurrent && Boolean(apkUrl),
    latestVersionCode: latestCode,
    latestVersionName: String(entry.versionName || ''),
    mandatory: Boolean(entry.mandatory),
    releaseNotes: String(entry.releaseNotes || ''),
    apkUrl,
    sha256: entry.sha256 ? String(entry.sha256).trim() : null,
  });
});

// ---------------------------------------------------------------------------
// Parent Auth, Email OTP Verification, Trial Lock & Password Recovery
// ---------------------------------------------------------------------------
fastify.post(
  '/api/v1/auth/register',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const body = request.body || {};
    const name = String(body.name || '').trim();
    const email = String(body.email || '').trim().toLowerCase();
    const password = String(body.password || '');
    const deviceClaimHash = computeDeviceClaimHash(body.deviceFingerprint);
    const deviceLabel = sanitizeDeviceLabel(body.deviceLabel);

    if (name.length < 2 || name.length > 80) {
      return reply.code(400).send({ error: 'invalid_name', message: 'Enter your name (2–80 characters).' });
    }
    if (!isValidEmail(email)) {
      return reply.code(400).send({ error: 'invalid_email', message: 'Enter a valid email address.' });
    }
    if (isDisposableEmailDomain(email)) {
      return reply.code(400).send({
        error: 'disposable_email',
        message: 'Temporary email addresses are not allowed. Use a trusted Gmail or personal email.',
      });
    }
    if (password.length < config.minPasswordLength || password.length > 128) {
      return reply.code(400).send({
        error: 'invalid_password',
        message: `Password must be at least ${config.minPasswordLength} characters.`,
      });
    }

    const canonicalEmail = canonicalizeEmail(email);
    const existing = db.prepare('SELECT id FROM users WHERE email = ? OR canonical_email = ?').get(email, canonicalEmail);
    if (existing) {
      return reply.code(409).send({
        error: 'email_exists',
        message: 'An Astha Nest account already exists for this email address.',
      });
    }

    const nowMs = Date.now();
    const id = crypto.randomUUID();
    const passwordHash = hashSecret(password);
    const trialEligible = !hasExistingTrialClaim(canonicalEmail, deviceClaimHash);
    const emailVerified = config.requireEmailVerification ? 0 : 1;
    const shouldGrantNow = emailVerified === 1 && trialEligible;
    const trialExpiresMs = shouldGrantNow ? nowMs + config.trialDurationHours * 3_600_000 : nowMs;
    const planName = trialEligible ? '3-Day Free Trial' : 'License Required';

    const createTx = db.transaction(() => {
      db.prepare(`
        INSERT INTO users (
          id, name, email, canonical_email, password_hash, email_verified, email_verified_at_ms,
          trial_started_at_ms, license_plan_name, license_expires_at_ms, max_devices,
          masked_license_key, signup_device_hash, token_version, failed_login_count, locked_until_ms,
          role, created_at_ms
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, 0, 0, 0, 'parent', ?)
      `).run(
        id,
        name,
        email,
        canonicalEmail,
        passwordHash,
        emailVerified,
        emailVerified ? nowMs : null,
        nowMs,
        planName,
        trialExpiresMs,
        config.trialMaxDevices,
        deviceClaimHash,
        nowMs,
      );

      if (shouldGrantNow) {
        db.prepare('INSERT OR IGNORE INTO trial_claims (id, claim_type, claim_hash, user_id, created_at_ms) VALUES (?, ?, ?, ?, ?)')
          .run(crypto.randomUUID(), 'email', sha256Hex(`email:${canonicalEmail}`), id, nowMs);
        if (deviceClaimHash) {
          db.prepare('INSERT OR IGNORE INTO trial_claims (id, claim_type, claim_hash, user_id, created_at_ms) VALUES (?, ?, ?, ?, ?)')
            .run(crypto.randomUUID(), 'device', deviceClaimHash, id, nowMs);
        }
      }
    });
    createTx();

    let verificationSent = false;
    if (!emailVerified) {
      const { code } = createEmailOtp(id, email, 'verify_email');
      const mailResult = await sendOtpEmail({
        to: email,
        name,
        code,
        purpose: 'verify_email',
        ttlMinutes: config.emailOtpTtlMinutes,
        logger: fastify.log,
      });
      verificationSent = mailResult.sent;
    }

    const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(id);
    return reply.code(201).send({
      ...issueParentTokens(userRow, { deviceLabel, userAgent: request.headers['user-agent'] }),
      verificationSent,
      trialEligible,
    });
  },
);

fastify.post(
  '/api/v1/auth/verify-email',
  { config: { rateLimit: { max: 12, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const auth = requireParent(request, reply);
    if (!auth) return;
    const { userRow } = auth;
    if (userRow.email_verified) {
      return reply.send({
        ok: true,
        emailVerified: true,
        trialGranted: false,
        license: buildLicenseDto(userRow, Date.now()),
      });
    }

    const code = String((request.body && request.body.code) || '').trim();
    const check = verifyEmailOtp(userRow.id, 'verify_email', code);
    if (!check.ok) {
      return reply.code(check.status).send({ error: check.error, message: check.message });
    }

    const bodyDeviceHash = computeDeviceClaimHash(request.body && request.body.deviceFingerprint);
    const deviceClaimHash = bodyDeviceHash || userRow.signup_device_hash || null;
    const canonicalEmail = userRow.canonical_email || canonicalizeEmail(userRow.email);
    const nowMs = Date.now();

    let trialGranted = false;
    const verifyTx = db.transaction(() => {
      const eligible = !userRow.masked_license_key && !hasExistingTrialClaim(canonicalEmail, deviceClaimHash);
      let nextPlan = userRow.license_plan_name;
      let nextExpires = userRow.license_expires_at_ms;
      if (eligible) {
        nextPlan = '3-Day Free Trial';
        nextExpires = nowMs + config.trialDurationHours * 3_600_000;
        trialGranted = true;
        db.prepare('INSERT OR IGNORE INTO trial_claims (id, claim_type, claim_hash, user_id, created_at_ms) VALUES (?, ?, ?, ?, ?)')
          .run(crypto.randomUUID(), 'email', sha256Hex(`email:${canonicalEmail}`), userRow.id, nowMs);
        if (deviceClaimHash) {
          db.prepare('INSERT OR IGNORE INTO trial_claims (id, claim_type, claim_hash, user_id, created_at_ms) VALUES (?, ?, ?, ?, ?)')
            .run(crypto.randomUUID(), 'device', deviceClaimHash, userRow.id, nowMs);
        }
      } else if (!userRow.masked_license_key) {
        nextPlan = 'License Required';
      }

      db.prepare(`
        UPDATE users
        SET email_verified = 1, email_verified_at_ms = ?, license_plan_name = ?,
            license_expires_at_ms = ?, signup_device_hash = COALESCE(signup_device_hash, ?)
        WHERE id = ?
      `).run(nowMs, nextPlan, nextExpires, deviceClaimHash, userRow.id);
    });
    verifyTx();

    const updated = db.prepare('SELECT * FROM users WHERE id = ?').get(userRow.id);
    return reply.send({
      ok: true,
      emailVerified: true,
      trialGranted,
      license: buildLicenseDto(updated, nowMs),
    });
  },
);

fastify.post(
  '/api/v1/auth/resend-verification',
  { config: { rateLimit: { max: 5, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const auth = requireParent(request, reply);
    if (!auth) return;
    const { userRow } = auth;
    if (userRow.email_verified) {
      return reply.send({ ok: true, sent: false, message: 'Your email is already verified.' });
    }

    const latest = db.prepare(`
      SELECT created_at_ms FROM email_otps
      WHERE user_id = ? AND purpose = 'verify_email'
      ORDER BY created_at_ms DESC LIMIT 1
    `).get(userRow.id);
    const nowMs = Date.now();
    if (latest && nowMs - latest.created_at_ms < OTP_RESEND_COOLDOWN_MS) {
      const waitSec = Math.ceil((OTP_RESEND_COOLDOWN_MS - (nowMs - latest.created_at_ms)) / 1000);
      return reply.code(429).send({
        error: 'cooldown',
        message: `Please wait ${waitSec}s before requesting another code.`,
      });
    }

    const { code } = createEmailOtp(userRow.id, userRow.email, 'verify_email');
    const mailResult = await sendOtpEmail({
      to: userRow.email,
      name: userRow.name,
      code,
      purpose: 'verify_email',
      ttlMinutes: config.emailOtpTtlMinutes,
      logger: fastify.log,
    });

    return reply.send({
      ok: true,
      sent: mailResult.sent,
      message: mailResult.sent
        ? 'A new 6-digit verification code was sent to your email.'
        : 'Email delivery is unavailable right now. Please try again later or contact support.',
    });
  },
);

fastify.post(
  '/api/v1/auth/login',
  { config: { rateLimit: { max: 15, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const body = request.body || {};
    const email = String(body.email || '').trim().toLowerCase();
    const password = String(body.password || '');
    const deviceLabel = sanitizeDeviceLabel(body.deviceLabel);
    const nowMs = Date.now();

    const userRow = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    if (userRow && userRow.locked_until_ms && userRow.locked_until_ms > nowMs) {
      const waitMin = Math.max(1, Math.ceil((userRow.locked_until_ms - nowMs) / 60_000));
      return reply.code(423).send({
        error: 'account_locked',
        message: `Too many failed sign-in attempts. Try again in ${waitMin} minute(s).`,
      });
    }

    if (!userRow || !verifySecret(password, userRow.password_hash)) {
      if (userRow) {
        const nextFails = Number(userRow.failed_login_count || 0) + 1;
        const lockUntil = nextFails >= MAX_FAILED_LOGINS ? nowMs + LOGIN_LOCK_MS : 0;
        db.prepare('UPDATE users SET failed_login_count = ?, locked_until_ms = ? WHERE id = ?')
          .run(lockUntil ? 0 : nextFails, lockUntil, userRow.id);
      }
      return reply.code(401).send({ error: 'invalid_credentials', message: 'Invalid email or password.' });
    }

    db.prepare('UPDATE users SET failed_login_count = 0, locked_until_ms = 0 WHERE id = ?').run(userRow.id);
    return reply.send(issueParentTokens(userRow, { deviceLabel, userAgent: request.headers['user-agent'] }));
  },
);

fastify.post(
  '/api/v1/auth/forgot-password',
  { config: { rateLimit: { max: 6, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const email = String((request.body && request.body.email) || '').trim().toLowerCase();
    if (!isValidEmail(email)) {
      return reply.code(400).send({ error: 'invalid_email', message: 'Enter a valid email address.' });
    }

    // Always return a neutral message to prevent account enumeration
    const userRow = db.prepare('SELECT id, name, email FROM users WHERE email = ?').get(email);
    let sent = false;
    if (userRow) {
      const { code } = createEmailOtp(userRow.id, userRow.email, 'reset_password');
      const mailResult = await sendOtpEmail({
        to: userRow.email,
        name: userRow.name,
        code,
        purpose: 'reset_password',
        ttlMinutes: config.emailOtpTtlMinutes,
        logger: fastify.log,
      });
      sent = mailResult.sent;
    }

    return reply.send({
      ok: true,
      smtpConfigured: isSmtpConfigured(),
      sent,
      message: isSmtpConfigured()
        ? 'If an account matches that email, a 6-digit reset code has been sent.'
        : 'Email service is not configured yet. Ask your administrator for a one-time reset code.',
    });
  },
);

fastify.post(
  '/api/v1/auth/reset-password',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const body = request.body || {};
    const email = String(body.email || '').trim().toLowerCase();
    const code = String(body.code || '').trim();
    const newPassword = String(body.newPassword || '');

    if (!isValidEmail(email)) {
      return reply.code(400).send({ error: 'invalid_email', message: 'Enter a valid email address.' });
    }
    if (newPassword.length < config.minPasswordLength || newPassword.length > 128) {
      return reply.code(400).send({
        error: 'invalid_password',
        message: `New password must be at least ${config.minPasswordLength} characters.`,
      });
    }

    const userRow = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    if (!userRow) {
      return reply.code(400).send({ error: 'invalid_code', message: 'Invalid email or reset code.' });
    }

    const check = verifyEmailOtp(userRow.id, 'reset_password', code);
    if (!check.ok) {
      return reply.code(check.status).send({ error: check.error, message: check.message });
    }

    const newHash = hashSecret(newPassword);
    db.prepare(`
      UPDATE users
      SET password_hash = ?, token_version = token_version + 1,
          failed_login_count = 0, locked_until_ms = 0
      WHERE id = ?
    `).run(newHash, userRow.id);
    db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?').run(userRow.id);
    disconnectParentSockets(userRow.id);

    return reply.send({ ok: true, message: 'Password updated. Please sign in with your new password.' });
  },
);

fastify.post('/api/v1/auth/refresh', async (request, reply) => {
  const body = request.body || {};
  const refreshToken = String(body.refreshToken || '').trim();
  const deviceLabel = body.deviceLabel ? sanitizeDeviceLabel(body.deviceLabel) : null;
  if (!refreshToken) {
    return reply.code(400).send({ error: 'missing_token', message: 'Refresh token required.' });
  }
  const tokenHash = sha256Hex(refreshToken);
  const row = db.prepare('SELECT * FROM refresh_tokens WHERE token_hash = ?').get(tokenHash);
  if (!row || row.revoked || row.expires_at_ms <= Date.now()) {
    return reply.code(401).send({ error: 'invalid_refresh', message: 'Session expired. Please sign in again.' });
  }
  const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(row.user_id);
  if (!userRow) {
    return reply.code(401).send({ error: 'user_not_found', message: 'Account not found.' });
  }

  db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE token_hash = ?').run(tokenHash);
  const nextSessionId = row.session_id || crypto.randomUUID();
  return reply.send(issueParentTokens(userRow, {
    sessionId: nextSessionId,
    deviceLabel: deviceLabel || row.device_label,
    userAgent: request.headers['user-agent'] || row.user_agent,
  }));
});

fastify.post('/api/v1/auth/logout', async (request, reply) => {
  const refreshToken = String((request.body && request.body.refreshToken) || '').trim();
  if (refreshToken) {
    const tokenHash = sha256Hex(refreshToken);
    const row = db.prepare('SELECT user_id, session_id FROM refresh_tokens WHERE token_hash = ?').get(tokenHash);
    db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE token_hash = ?').run(tokenHash);
    if (row && row.session_id) {
      disconnectParentSockets(row.user_id, { onlySessionId: row.session_id });
    }
  }
  return reply.send({ ok: true });
});

// ---------------------------------------------------------------------------
// Active Session Management & Account Profile
// ---------------------------------------------------------------------------
fastify.get('/api/v1/auth/sessions', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const nowMs = Date.now();
  const rows = db.prepare(`
    SELECT session_id, device_label, created_at_ms, last_used_at_ms, expires_at_ms
    FROM refresh_tokens
    WHERE user_id = ? AND revoked = 0 AND expires_at_ms > ?
    ORDER BY last_used_at_ms DESC, created_at_ms DESC
  `).all(auth.userRow.id, nowMs);

  const seen = new Set();
  const sessions = [];
  for (const r of rows) {
    const sid = r.session_id || 'legacy';
    if (seen.has(sid)) continue;
    seen.add(sid);
    sessions.push({
      sessionId: sid,
      deviceLabel: r.device_label || 'Astha Nest Device',
      createdAtMs: r.created_at_ms,
      lastUsedAtMs: r.last_used_at_ms || r.created_at_ms,
      expiresAtMs: r.expires_at_ms,
      isCurrent: Boolean(auth.sessionId && sid === auth.sessionId),
    });
  }
  return reply.send(sessions);
});

fastify.post('/api/v1/auth/logout-others', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const { userRow, sessionId } = auth;
  const keepSid = sessionId || crypto.randomUUID();
  const deviceLabel = sanitizeDeviceLabel(request.body && request.body.deviceLabel);

  db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?').run(userRow.id);
  db.prepare('UPDATE users SET token_version = token_version + 1 WHERE id = ?').run(userRow.id);
  disconnectParentSockets(userRow.id, { keepSessionId: keepSid });

  const updated = db.prepare('SELECT * FROM users WHERE id = ?').get(userRow.id);
  const tokens = issueParentTokens(updated, {
    sessionId: keepSid,
    deviceLabel,
    userAgent: request.headers['user-agent'],
  });
  return reply.send({ ok: true, ...tokens });
});

fastify.delete('/api/v1/auth/sessions/:sessionId', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const targetId = String(request.params.sessionId || '').trim();
  if (!targetId) return reply.code(400).send({ error: 'invalid_session', message: 'Session ID required.' });

  const info = db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ? AND session_id = ? AND revoked = 0')
    .run(auth.userRow.id, targetId);
  if (info.changes === 0) {
    return reply.code(404).send({ error: 'not_found', message: 'Session not found.' });
  }
  disconnectParentSockets(auth.userRow.id, { onlySessionId: targetId });
  return reply.send({ ok: true });
});

fastify.get('/api/v1/account/profile', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const u = auth.userRow;
  const nowMs = Date.now();
  const activeSessionCount = db.prepare(`
    SELECT COUNT(DISTINCT COALESCE(session_id, token_hash)) AS cnt
    FROM refresh_tokens
    WHERE user_id = ? AND revoked = 0 AND expires_at_ms > ?
  `).get(u.id, nowMs).cnt;

  return reply.send({
    id: u.id,
    name: u.name,
    email: u.email,
    emailVerified: Boolean(u.email_verified),
    activeSessionCount,
    license: buildLicenseDto(u, nowMs),
  });
});

fastify.patch('/api/v1/account/profile', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const name = String((request.body && request.body.name) || '').trim();
  if (name.length < 2 || name.length > 80) {
    return reply.code(400).send({ error: 'invalid_name', message: 'Enter your name (2–80 characters).' });
  }
  db.prepare('UPDATE users SET name = ? WHERE id = ?').run(name, auth.userRow.id);
  return reply.send({ ok: true, name });
});

fastify.post(
  '/api/v1/account/change-password',
  { config: { rateLimit: { max: 8, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const auth = requireParent(request, reply);
    if (!auth) return;
    const { userRow, sessionId } = auth;
    const body = request.body || {};
    const currentPassword = String(body.currentPassword || '');
    const newPassword = String(body.newPassword || '');
    const deviceLabel = sanitizeDeviceLabel(body.deviceLabel);

    if (!verifySecret(currentPassword, userRow.password_hash)) {
      return reply.code(401).send({ error: 'wrong_password', message: 'Current password is incorrect.' });
    }
    if (newPassword.length < config.minPasswordLength || newPassword.length > 128) {
      return reply.code(400).send({
        error: 'invalid_password',
        message: `New password must be at least ${config.minPasswordLength} characters.`,
      });
    }
    if (currentPassword === newPassword) {
      return reply.code(400).send({ error: 'same_password', message: 'Choose a different new password.' });
    }

    const keepSid = sessionId || crypto.randomUUID();
    db.prepare('UPDATE users SET password_hash = ?, token_version = token_version + 1 WHERE id = ?')
      .run(hashSecret(newPassword), userRow.id);
    db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?').run(userRow.id);
    disconnectParentSockets(userRow.id, { keepSessionId: keepSid });

    const updated = db.prepare('SELECT * FROM users WHERE id = ?').get(userRow.id);
    const tokens = issueParentTokens(updated, {
      sessionId: keepSid,
      deviceLabel,
      userAgent: request.headers['user-agent'],
    });
    return reply.send({ ok: true, ...tokens });
  },
);

fastify.delete('/api/v1/account', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const currentPassword = String((request.body && request.body.currentPassword) || '');
  if (!verifySecret(currentPassword, auth.userRow.password_hash)) {
    return reply.code(401).send({ error: 'wrong_password', message: 'Enter your current password to delete this account.' });
  }

  const devices = db.prepare('SELECT id FROM devices WHERE parent_id = ?').all(auth.userRow.id);
  for (const d of devices) {
    const sock = childSockets.get(d.id);
    if (sock) {
      try { sock.close(4001, 'Account deleted'); } catch { /* ignore */ }
      childSockets.delete(d.id);
    }
  }
  disconnectParentSockets(auth.userRow.id);
  // Deleting user cascades devices/locations/zones/notifications/tokens; trial_claims intentionally remain
  db.prepare('DELETE FROM users WHERE id = ?').run(auth.userRow.id);
  return reply.send({ ok: true });
});

// ---------------------------------------------------------------------------
// Parent Device Registry & Pairing
// ---------------------------------------------------------------------------
fastify.get('/api/v1/devices', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const owned = db.prepare('SELECT * FROM devices WHERE parent_id = ? ORDER BY last_seen_at_ms DESC')
    .all(auth.userRow.id)
    .map((row) => buildDeviceDto(row, 'owner'));
  const shared = db.prepare(`
    SELECT d.*
    FROM devices d
    INNER JOIN co_parent_links l ON l.device_id = d.id
    WHERE l.co_parent_id = ? AND l.status = 'active'
    ORDER BY d.last_seen_at_ms DESC
  `).all(auth.userRow.id)
    .map((row) => buildDeviceDto(row, 'co_parent'));
  return reply.send([...owned, ...shared]);
});

// ---------------------------------------------------------------------------
// Co-Parent Monitoring (Invite / Accept / List / Revoke / Leave)
// ---------------------------------------------------------------------------
fastify.get('/api/v1/devices/:id/co-parents', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?')
    .get(deviceId, auth.userRow.id);
  if (!device) {
    return reply.code(404).send({ error: 'not_found', message: 'Device not found or owner access required.' });
  }
  const rows = db.prepare(`
    SELECT l.id, l.co_parent_id, l.created_at_ms, u.name, u.email
    FROM co_parent_links l
    INNER JOIN users u ON u.id = l.co_parent_id
    WHERE l.device_id = ? AND l.owner_parent_id = ? AND l.status = 'active'
    ORDER BY l.created_at_ms DESC
  `).all(deviceId, auth.userRow.id);
  return reply.send(rows.map((r) => ({
    id: r.id,
    coParentId: r.co_parent_id,
    name: r.name,
    email: r.email,
    createdAtMs: r.created_at_ms,
  })));
});

fastify.post('/api/v1/devices/:id/co-parents/invite', async (request, reply) => {
  const auth = requireEntitledParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT id, name FROM devices WHERE id = ? AND parent_id = ?')
    .get(deviceId, auth.userRow.id);
  if (!device) {
    return reply.code(404).send({ error: 'not_found', message: 'Device not found or owner access required.' });
  }
  const existingCount = db.prepare(
    "SELECT COUNT(*) AS cnt FROM co_parent_links WHERE device_id = ? AND status = 'active'",
  ).get(deviceId).cnt;
  if (existingCount >= 5) {
    return reply.code(403).send({
      error: 'coparent_limit',
      message: 'Maximum 5 co-parents can monitor one child device.',
    });
  }

  const nowMs = Date.now();
  const expiresAtMs = nowMs + 15 * 60_000;
  db.prepare('DELETE FROM co_parent_invites WHERE device_id = ? OR expires_at_ms < ?').run(deviceId, nowMs);

  let code = generateCoParentInviteCode();
  for (let i = 0; i < 5; i += 1) {
    const exists = db.prepare('SELECT 1 FROM co_parent_invites WHERE code = ?').get(code);
    if (!exists) break;
    code = generateCoParentInviteCode();
  }
  db.prepare(`
    INSERT INTO co_parent_invites (code, owner_parent_id, device_id, expires_at_ms, claimed, created_at_ms)
    VALUES (?, ?, ?, ?, 0, ?)
  `).run(code, auth.userRow.id, deviceId, expiresAtMs, nowMs);

  return reply.code(201).send({
    code,
    deviceId: device.id,
    deviceName: device.name,
    expiresAtMs,
  });
});

fastify.delete('/api/v1/devices/:id/co-parents/:linkId', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const linkId = String(request.params.linkId || '');
  const row = db.prepare(`
    SELECT id, co_parent_id FROM co_parent_links
    WHERE id = ? AND device_id = ? AND owner_parent_id = ?
  `).get(linkId, deviceId, auth.userRow.id);
  if (!row) {
    return reply.code(404).send({ error: 'not_found', message: 'Co-parent link not found.' });
  }
  db.prepare('DELETE FROM co_parent_links WHERE id = ?').run(linkId);
  sendToParent(row.co_parent_id, { type: 'coparent.revoked', deviceId });
  return reply.code(204).send();
});

fastify.post(
  '/api/v1/co-parents/accept',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const auth = requireParent(request, reply);
    if (!auth) return;
    const code = String((request.body && request.body.code) || '').trim().toUpperCase();
    if (!/^[A-Z0-9]{6}$/.test(code)) {
      return reply.code(400).send({ error: 'invalid_code', message: 'Enter the 6-character co-parent invite code.' });
    }
    const nowMs = Date.now();
    const acceptTx = db.transaction(() => {
      const inv = db.prepare('SELECT * FROM co_parent_invites WHERE code = ?').get(code);
      if (!inv || inv.claimed || inv.expires_at_ms <= nowMs) {
        return { error: 'invalid_invite', status: 404, message: 'Invite code is invalid or expired.' };
      }
      if (inv.owner_parent_id === auth.userRow.id) {
        return { error: 'self_invite', status: 400, message: 'You already own this child device.' };
      }
      const device = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?')
        .get(inv.device_id, inv.owner_parent_id);
      if (!device) {
        return { error: 'device_missing', status: 404, message: 'This child device is no longer paired.' };
      }
      db.prepare('UPDATE co_parent_invites SET claimed = 1 WHERE code = ?').run(code);
      db.prepare(`
        INSERT INTO co_parent_links (id, owner_parent_id, co_parent_id, device_id, status, created_at_ms)
        VALUES (?, ?, ?, ?, 'active', ?)
        ON CONFLICT(co_parent_id, device_id) DO UPDATE SET status = 'active'
      `).run(crypto.randomUUID(), inv.owner_parent_id, auth.userRow.id, inv.device_id, nowMs);
      return { device, ownerParentId: inv.owner_parent_id };
    });

    const result = acceptTx();
    if (result.error) {
      return reply.code(result.status).send({ error: result.error, message: result.message });
    }
    sendToParent(result.ownerParentId, {
      type: 'coparent.joined',
      deviceId: result.device.id,
      coParentName: auth.userRow.name,
      coParentEmail: auth.userRow.email,
    });
    return reply.code(201).send(buildDeviceDto(result.device, 'co_parent'));
  },
);

fastify.delete('/api/v1/co-parents/leave/:deviceId', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.deviceId || '');
  const info = db.prepare('DELETE FROM co_parent_links WHERE device_id = ? AND co_parent_id = ?')
    .run(deviceId, auth.userRow.id);
  if (info.changes === 0) {
    return reply.code(404).send({ error: 'not_found', message: 'Shared child device not found.' });
  }
  return reply.code(204).send();
});

fastify.delete('/api/v1/devices/:id', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const info = db.prepare('DELETE FROM devices WHERE id = ? AND parent_id = ?').run(deviceId, auth.userRow.id);
  if (info.changes === 0) {
    return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });
  }
  const sock = childSockets.get(deviceId);
  if (sock) {
    try { sock.close(4001, 'Unpaired by parent'); } catch { /* ignore */ }
    childSockets.delete(deviceId);
  }
  return reply.code(204).send();
});

fastify.post('/api/v1/pairing/create', async (request, reply) => {
  const auth = requireEntitledParent(request, reply);
  if (!auth) return;
  const { userRow } = auth;

  const deviceCount = db.prepare('SELECT COUNT(*) AS cnt FROM devices WHERE parent_id = ?').get(userRow.id).cnt;
  if (deviceCount >= userRow.max_devices) {
    return reply.code(403).send({
      error: 'device_limit',
      message: `Your plan allows up to ${userRow.max_devices} paired Astha Bird device(s).`,
    });
  }

  const nowMs = Date.now();
  const expiresAtMs = nowMs + 10 * 60_000;
  db.prepare('DELETE FROM pairing_codes WHERE parent_id = ? OR expires_at_ms < ?').run(userRow.id, nowMs);

  let code = generatePairingCodeDigits();
  for (let i = 0; i < 5; i += 1) {
    const exists = db.prepare('SELECT 1 FROM pairing_codes WHERE code = ?').get(code);
    if (!exists) break;
    code = generatePairingCodeDigits();
  }
  const qrPayload = JSON.stringify({
    app: 'astha-family',
    server: `https://${config.publicDomain}`,
    code,
    exp: expiresAtMs,
  });

  db.prepare(`
    INSERT INTO pairing_codes (code, parent_id, qr_payload, expires_at_ms, claimed, created_at_ms)
    VALUES (?, ?, ?, ?, 0, ?)
  `).run(code, userRow.id, qrPayload, expiresAtMs, nowMs);

  return reply.code(201).send({ code, qrPayload, expiresAtMs });
});

fastify.get('/api/v1/pairing/provisioning-info', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const manifest = readReleasesManifest();
  const birdEntry = manifest && (manifest.bird || manifest.child);
  const rawApkUrl = config.birdProvisioningApkUrl || (birdEntry && birdEntry.apkUrl) || '';
  const apkUrl = validateAllowedUpdateUrl(rawApkUrl);
  const sha256Checksum = config.birdProvisioningSha256Checksum
    || (birdEntry && (birdEntry.sha256UrlSafe || birdEntry.sha256Base64))
    || null;
  const configured = Boolean(apkUrl && sha256Checksum);

  const payload = configured ? JSON.stringify({
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME':
      'com.aistudio.nirapodchild.mzvqkr/com.example.child.receiver.NirapodDeviceAdminReceiver',
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION': apkUrl,
    'android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_CHECKSUM': sha256Checksum,
    'android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED': true,
    'android.app.extra.PROVISIONING_SKIP_ENCRYPTION': false,
    'android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE': {
      server: `https://${config.publicDomain}`,
    },
  }) : null;

  return reply.send({
    configured,
    apkUrl: apkUrl || null,
    sha256Checksum: sha256Checksum || null,
    provisioningQrPayload: payload,
    requireDeviceOwnerPairing: config.requireDeviceOwnerPairing,
    adbCommand: 'adb shell dpm set-device-owner com.aistudio.nirapodchild.mzvqkr/com.example.child.receiver.NirapodDeviceAdminReceiver',
  });
});

// ---------------------------------------------------------------------------
// Parent Push Tokens & Safety Alerts Inbox
// ---------------------------------------------------------------------------
fastify.get('/api/v1/account/push-status', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const count = db.prepare('SELECT COUNT(*) AS cnt FROM push_tokens WHERE user_id = ?').get(auth.userRow.id).cnt;
  return reply.send({
    fcmServerConfigured: isFcmConfigured(),
    registeredTokens: count,
    deliveryMode: isFcmConfigured() && count > 0 ? 'FCM_PRIMARY' : 'VPS_FALLBACK',
  });
});

fastify.post('/api/v1/account/push-token', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const token = String((request.body && request.body.fcmToken) || '').trim();
  const platform = String((request.body && request.body.platform) || 'android').trim().slice(0, 20);
  if (token.length < 20 || token.length > 512) {
    return reply.code(400).send({ error: 'invalid_token', message: 'Valid FCM token required.' });
  }
  const nowMs = Date.now();
  db.prepare(`
    INSERT INTO push_tokens (token, user_id, session_id, platform, updated_at_ms)
    VALUES (?, ?, ?, ?, ?)
    ON CONFLICT(token) DO UPDATE SET
      user_id = excluded.user_id,
      session_id = excluded.session_id,
      platform = excluded.platform,
      updated_at_ms = excluded.updated_at_ms
  `).run(token, auth.userRow.id, auth.sessionId, platform, nowMs);

  return reply.send({ ok: true, fcmServerConfigured: isFcmConfigured() });
});

fastify.delete('/api/v1/account/push-token', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const token = String((request.body && request.body.fcmToken) || '').trim();
  if (token) {
    db.prepare('DELETE FROM push_tokens WHERE token = ? AND user_id = ?').run(token, auth.userRow.id);
  }
  return reply.send({ ok: true });
});

fastify.get('/api/v1/alerts', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const limit = Math.max(1, Math.min(100, Number((request.query && request.query.limit) || 50)));
  const rows = db.prepare(`
    SELECT * FROM safety_alerts
    WHERE parent_id = ?
       OR device_id IN (SELECT device_id FROM co_parent_links WHERE co_parent_id = ? AND status = 'active')
    ORDER BY occurred_at_ms DESC
    LIMIT ?
  `).all(auth.userRow.id, auth.userRow.id, limit);
  const unreadCount = db.prepare(`
    SELECT COUNT(*) AS cnt FROM safety_alerts
    WHERE (parent_id = ? OR device_id IN (SELECT device_id FROM co_parent_links WHERE co_parent_id = ? AND status = 'active'))
      AND is_read = 0
  `).get(auth.userRow.id, auth.userRow.id).cnt;
  return reply.send({
    alerts: rows.map(buildAlertDto),
    unreadCount,
    fcmServerConfigured: isFcmConfigured(),
  });
});

fastify.post('/api/v1/alerts/read-all', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  db.prepare('UPDATE safety_alerts SET is_read = 1 WHERE parent_id = ? AND is_read = 0').run(auth.userRow.id);
  return reply.send({ ok: true, unreadCount: 0 });
});

fastify.post('/api/v1/alerts/:id/read', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const alertId = String(request.params.id || '');
  db.prepare('UPDATE safety_alerts SET is_read = 1 WHERE id = ? AND parent_id = ?').run(alertId, auth.userRow.id);
  const unreadCount = db.prepare('SELECT COUNT(*) AS cnt FROM safety_alerts WHERE parent_id = ? AND is_read = 0')
    .get(auth.userRow.id).cnt;
  return reply.send({ ok: true, unreadCount });
});

// ---------------------------------------------------------------------------
// Parent Remote Phone Lock & Daily App Usage Report
// ---------------------------------------------------------------------------
fastify.post('/api/v1/devices/:id/lock', async (request, reply) => {
  const auth = requireEntitledParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });
  const row = access.device;

  const body = request.body || {};
  const lockMessage = String(body.message || 'Phone locked by parent. Please return home or call immediately.')
    .replace(/[\r\n]+/g, ' ')
    .trim()
    .slice(0, 180);
  const rawPhone = String(body.callbackNumber || '').replace(/[^\d+\-\s()]/g, '').trim().slice(0, 24);
  const callbackNumber = rawPhone || null;
  const lockedAtMs = Date.now();

  db.prepare(`
    UPDATE devices
    SET is_locked = 1, lock_message = ?, lock_callback_number = ?, locked_at_ms = ?
    WHERE id = ?
  `).run(lockMessage, callbackNumber, lockedAtMs, deviceId);

  const delivered = sendToChild(deviceId, {
    type: 'device.lock',
    deviceId,
    message: lockMessage,
    callbackNumber,
    lockedAtMs,
  });

  sendToDeviceParents(deviceId, row.parent_id, {
    type: 'lock.state',
    deviceId,
    isLocked: true,
    lockMessage,
    lockCallbackNumber: callbackNumber,
    lockedAtMs,
  });

  createAndBroadcastAlert({
    parentId: auth.userRow.id,
    deviceId,
    deviceName: row.name,
    type: 'LOCK_CHANGED',
    severity: 'INFO',
    title: 'Phone locked remotely',
    message: delivered
      ? `${row.name} received the lock command.`
      : `${row.name} is offline; lock will apply when it reconnects.`,
    occurredAtMs: lockedAtMs,
  });

  return reply.send({
    ok: true,
    delivered,
    isLocked: true,
    lockMessage,
    lockCallbackNumber: callbackNumber,
    lockedAtMs,
  });
});

fastify.post('/api/v1/devices/:id/unlock', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });
  const row = access.device;

  const nowMs = Date.now();
  db.prepare(`
    UPDATE devices
    SET is_locked = 0, lock_message = NULL, lock_callback_number = NULL, locked_at_ms = 0
    WHERE id = ?
  `).run(deviceId);

  const delivered = sendToChild(deviceId, { type: 'device.unlock', deviceId, unlockedAtMs: nowMs });
  sendToDeviceParents(deviceId, row.parent_id, {
    type: 'lock.state',
    deviceId,
    isLocked: false,
    lockMessage: null,
    lockCallbackNumber: null,
    lockedAtMs: 0,
  });

  return reply.send({ ok: true, delivered, isLocked: false });
});

fastify.get('/api/v1/devices/:id/usage', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });
  const device = access.device;

  const requestedDate = String((request.query && request.query.date) || '').trim();
  const row = /^\d{4}-\d{2}-\d{2}$/.test(requestedDate)
    ? db.prepare('SELECT * FROM device_usage_reports WHERE device_id = ? AND report_date = ?').get(deviceId, requestedDate)
    : db.prepare('SELECT * FROM device_usage_reports WHERE device_id = ? ORDER BY report_date DESC LIMIT 1').get(deviceId);

  if (!row) {
    return reply.send({
      deviceId,
      reportDate: requestedDate || new Date().toISOString().slice(0, 10),
      totalScreenTimeMs: 0,
      usageAccessGranted: Boolean(device.usage_access_granted),
      updatedAtMs: 0,
      entries: [],
    });
  }

  let entries = [];
  try {
    entries = JSON.parse(row.entries_json || '[]');
  } catch {
    entries = [];
  }

  return reply.send({
    deviceId,
    reportDate: row.report_date,
    totalScreenTimeMs: row.total_screen_time_ms,
    usageAccessGranted: Boolean(device.usage_access_granted),
    updatedAtMs: row.updated_at_ms,
    entries,
  });
});

// ---------------------------------------------------------------------------
// Parent Location History
// ---------------------------------------------------------------------------
fastify.get('/api/v1/devices/:id/location/history', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const range = String((request.query && request.query.range) || '24h');
  const sinceMs = range === 'today' ? Date.now() - 12 * 3_600_000 : Date.now() - 24 * 3_600_000;
  const rows = db.prepare(`
    SELECT latitude, longitude, accuracy_meters, speed_mps, address_label, recorded_at_ms
    FROM location_points
    WHERE device_id = ? AND recorded_at_ms >= ?
    ORDER BY recorded_at_ms ASC
    LIMIT 500
  `).all(deviceId, sinceMs);

  return reply.send(
    rows.map((r) => ({
      latitude: r.latitude,
      longitude: r.longitude,
      accuracyMeters: r.accuracy_meters,
      speedMps: r.speed_mps,
      addressLabel: r.address_label || null,
      recordedAtMs: r.recorded_at_ms,
    })),
  );
});

// ---------------------------------------------------------------------------
// Parent Safe Zones (Geofencing)
// ---------------------------------------------------------------------------
fastify.get('/api/v1/devices/:id/safe-zones', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const rows = db.prepare('SELECT * FROM safe_zones WHERE device_id = ? ORDER BY created_at_ms DESC').all(deviceId);
  return reply.send(rows.map(buildSafeZoneDto));
});

fastify.post('/api/v1/devices/:id/safe-zones', async (request, reply) => {
  const auth = requireEntitledParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });
  const device = access.device;

  const body = request.body || {};
  const name = String(body.name || '').trim().slice(0, 60);
  const lat = Number(body.latitude);
  const lng = Number(body.longitude);
  const radius = Math.max(50, Math.min(10_000, Math.round(Number(body.radiusMeters || 250))));
  if (!name) {
    return reply.code(400).send({ error: 'invalid_name', message: 'Safe zone name is required.' });
  }
  if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
    return reply.code(400).send({ error: 'invalid_coordinates', message: 'Valid coordinates required.' });
  }

  const count = db.prepare('SELECT COUNT(*) AS cnt FROM safe_zones WHERE device_id = ?').get(deviceId).cnt;
  if (count >= 12) {
    return reply.code(403).send({ error: 'zone_limit', message: 'Maximum 12 safe zones per device.' });
  }

  const nowMs = Date.now();
  const id = crypto.randomUUID();
  let initialState = null;
  if (device.latitude != null && device.longitude != null) {
    initialState = haversineMeters(device.latitude, device.longitude, lat, lng) <= radius ? 'inside' : 'outside';
  }
  db.prepare(`
    INSERT INTO safe_zones (id, device_id, name, latitude, longitude, radius_meters, is_active, last_state, created_at_ms, updated_at_ms)
    VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
  `).run(id, deviceId, name, lat, lng, radius, initialState, nowMs, nowMs);

  const row = db.prepare('SELECT * FROM safe_zones WHERE id = ?').get(id);
  return reply.code(201).send(buildSafeZoneDto(row));
});

fastify.patch('/api/v1/devices/:id/safe-zones/:zoneId', async (request, reply) => {
  const auth = requireEntitledParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const zoneId = String(request.params.zoneId || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const existing = db.prepare('SELECT * FROM safe_zones WHERE id = ? AND device_id = ?').get(zoneId, deviceId);
  if (!existing) return reply.code(404).send({ error: 'not_found', message: 'Safe zone not found.' });

  const body = request.body || {};
  const nextName = body.name != null ? String(body.name).trim().slice(0, 60) || existing.name : existing.name;
  const nextRadius = body.radiusMeters != null
    ? Math.max(50, Math.min(10_000, Math.round(Number(body.radiusMeters))))
    : existing.radius_meters;
  const nextActive = body.isActive != null ? (body.isActive ? 1 : 0) : existing.is_active;

  db.prepare(`
    UPDATE safe_zones
    SET name = ?, radius_meters = ?, is_active = ?, updated_at_ms = ?
    WHERE id = ? AND device_id = ?
  `).run(nextName, nextRadius, nextActive, Date.now(), zoneId, deviceId);

  const row = db.prepare('SELECT * FROM safe_zones WHERE id = ?').get(zoneId);
  return reply.send(buildSafeZoneDto(row));
});

fastify.delete('/api/v1/devices/:id/safe-zones/:zoneId', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const zoneId = String(request.params.zoneId || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const info = db.prepare('DELETE FROM safe_zones WHERE id = ? AND device_id = ?').run(zoneId, deviceId);
  if (info.changes === 0) return reply.code(404).send({ error: 'not_found', message: 'Safe zone not found.' });
  return reply.code(204).send();
});

// ---------------------------------------------------------------------------
// Parent Anti-Uninstall & PIN Guard
// ---------------------------------------------------------------------------
fastify.patch('/api/v1/devices/:id/guard', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const enabled = Boolean(request.body && request.body.antiUninstallEnabled);

  const row = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, auth.userRow.id);
  if (!row) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  db.prepare('UPDATE devices SET anti_uninstall_enabled = ? WHERE id = ?').run(enabled ? 1 : 0, deviceId);
  sendToChild(deviceId, { type: 'guard.policy', antiUninstallEnabled: enabled });

  return reply.send({
    antiUninstallEnabled: enabled,
    pinConfigured: Boolean(row.pin_hash),
    pinUpdatedAtMs: row.pin_updated_at_ms,
  });
});

fastify.post('/api/v1/devices/:id/guard/pin', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const pin = String((request.body && request.body.pin) || '').trim();
  if (!/^\d{4,6}$/.test(pin)) {
    return reply.code(400).send({ error: 'invalid_pin', message: 'PIN must be 4 to 6 digits.' });
  }

  const row = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, auth.userRow.id);
  if (!row) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const nowMs = Date.now();
  const pinHash = hashSecret(pin);
  db.prepare('UPDATE devices SET pin_hash = ?, pin_updated_at_ms = ? WHERE id = ?').run(pinHash, nowMs, deviceId);
  sendToChild(deviceId, { type: 'guard.pin_updated', pinUpdatedAtMs: nowMs });

  return reply.send({
    antiUninstallEnabled: Boolean(row.anti_uninstall_enabled),
    pinConfigured: true,
    pinUpdatedAtMs: nowMs,
  });
});

fastify.post('/api/v1/devices/:id/guard/unlock-code', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const row = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, auth.userRow.id);
  if (!row) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const nowMs = Date.now();
  const expiresAtMs = nowMs + 15 * 60_000;
  const code = generateEmergencyUnlockCode();
  db.prepare('UPDATE emergency_unlock_codes SET used = 1 WHERE device_id = ? AND used = 0').run(deviceId);
  db.prepare(`
    INSERT INTO emergency_unlock_codes (id, device_id, code_hash, expires_at_ms, used, created_at_ms)
    VALUES (?, ?, ?, ?, 0, ?)
  `).run(crypto.randomUUID(), deviceId, sha256Hex(code), expiresAtMs, nowMs);

  return reply.code(201).send({ code, expiresAtMs });
});

// ---------------------------------------------------------------------------
// Parent Licensing (3-Day Trial & Key Activation)
// ---------------------------------------------------------------------------
fastify.get('/api/v1/license/status', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  return reply.send(buildLicenseDto(auth.userRow, Date.now()));
});

fastify.post(
  '/api/v1/license/activate',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const auth = requireParent(request, reply);
    if (!auth) return;
    const rawKey = String((request.body && request.body.licenseKey) || '').trim().toUpperCase();
    if (rawKey.length < 8) {
      return reply.code(400).send({ error: 'invalid_key', message: 'Enter a valid license key.' });
    }

    const redeemTx = db.transaction(() => {
      const keyHash = sha256Hex(rawKey);
      const keyRow = db.prepare('SELECT * FROM license_keys WHERE key_hash = ?').get(keyHash);
      if (!keyRow || keyRow.revoked) {
        return { error: 'invalid_key', status: 404, message: 'License key not found or revoked.' };
      }
      if (keyRow.redeemed_by_user_id) {
        return { error: 'already_used', status: 409, message: 'This license key has already been redeemed.' };
      }
      const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(auth.userRow.id);
      if (!userRow) {
        return { error: 'user_not_found', status: 404, message: 'Account not found.' };
      }

      const nowMs = Date.now();
      const baseMs = Math.max(nowMs, userRow.license_expires_at_ms);
      const newExpiresMs = baseMs + keyRow.duration_days * 86_400_000;

      db.prepare('UPDATE license_keys SET redeemed_by_user_id = ?, redeemed_at_ms = ? WHERE id = ?')
        .run(auth.userRow.id, nowMs, keyRow.id);

      db.prepare(`
        UPDATE users
        SET license_plan_name = ?, license_expires_at_ms = ?, max_devices = ?, masked_license_key = ?
        WHERE id = ?
      `).run(keyRow.plan_name, newExpiresMs, keyRow.max_devices, keyRow.masked_key, auth.userRow.id);

      return { user: db.prepare('SELECT * FROM users WHERE id = ?').get(auth.userRow.id) };
    });

    const result = redeemTx();
    if (result.error) {
      return reply.code(result.status).send({ error: result.error, message: result.message });
    }
    return reply.send(buildLicenseDto(result.user, Date.now()));
  },
);

// ---------------------------------------------------------------------------
// WebRTC ICE Servers (STUN + Ephemeral HMAC TURN credentials)
// ---------------------------------------------------------------------------
fastify.get('/api/v1/rtc/ice-servers', async (request, reply) => {
  const payload = getBearerPayload(request);
  let actorId = null;
  if (payload && payload.role === 'parent') {
    const valid = validateParentPayload(payload);
    if (valid) actorId = valid.userRow.id;
  } else if (payload && payload.role === 'child' && payload.deviceId && payload.parentId) {
    const exists = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?')
      .get(payload.deviceId, payload.parentId);
    if (exists) actorId = payload.deviceId;
  }
  if (!actorId) {
    return reply.code(401).send({ error: 'unauthorized', message: 'Authentication required.' });
  }
  const creds = createTurnCredentials(actorId, 3600);
  const host = config.publicDomain;

  return reply.send({
    iceServers: [
      { urls: [`stun:${host}:3478`, 'stun:stun.l.google.com:19302'] },
      {
        urls: [
          `turn:${host}:3478?transport=udp`,
          `turn:${host}:3478?transport=tcp`,
          `turns:${host}:5349?transport=tcp`,
        ],
        username: creds.username,
        credential: creds.credential,
      },
    ],
  });
});

// ---------------------------------------------------------------------------
// Astha Bird Companion Endpoints
// ---------------------------------------------------------------------------
fastify.post(
  '/api/v1/pairing/claim',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const body = request.body || {};
    const code = String(body.code || '').trim();
    const name = String(body.name || 'Astha Bird Device').trim().slice(0, 60);
    const model = String(body.model || 'Android Device').trim().slice(0, 60);
    const androidVersion = String(body.androidVersion || '7.0+').trim().slice(0, 20);

    if (!/^\d{6}$/.test(code)) {
      return reply.code(400).send({ error: 'invalid_code', message: 'Enter a 6-digit pairing code.' });
    }

    const claimTx = db.transaction(() => {
      const nowMs = Date.now();
      const pairing = db.prepare('SELECT * FROM pairing_codes WHERE code = ?').get(code);
      if (!pairing || pairing.claimed || pairing.expires_at_ms <= nowMs) {
        return { error: 'invalid_or_expired', status: 400, message: 'Pairing code is invalid or expired.' };
      }

      const parentRow = db.prepare('SELECT * FROM users WHERE id = ?').get(pairing.parent_id);
      if (!parentRow) return { error: 'parent_missing', status: 404, message: 'Astha Nest account not found.' };
      if (!isUserEntitled(parentRow, nowMs)) {
        return {
          error: 'subscription_required',
          status: 403,
          message: 'The Astha Nest account needs an active trial or license before pairing.',
        };
      }

      const count = db.prepare('SELECT COUNT(*) AS cnt FROM devices WHERE parent_id = ?').get(parentRow.id).cnt;
      if (count >= parentRow.max_devices) {
        return { error: 'device_limit', status: 403, message: 'Astha Nest account reached maximum device limit.' };
      }

      const deviceOwnerActive = body.deviceOwnerActive ? 1 : 0;
      if (config.requireDeviceOwnerPairing && !deviceOwnerActive) {
        return {
          error: 'device_owner_required',
          status: 403,
          message: 'Managed Device (Device Owner) mode must be enabled on Astha Bird before pairing.',
        };
      }

      const deviceId = crypto.randomUUID();
      db.prepare('UPDATE pairing_codes SET claimed = 1 WHERE code = ?').run(code);
      db.prepare(`
        INSERT INTO devices (
          id, parent_id, name, model, android_version, is_online, device_owner_active, last_seen_at_ms, created_at_ms
        ) VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?)
      `).run(deviceId, parentRow.id, name, model, androidVersion, deviceOwnerActive, nowMs, nowMs);

      return { deviceId, parentId: parentRow.id, name, nowMs };
    });

    const result = claimTx();
    if (result.error) {
      return reply.code(result.status).send({ error: result.error, message: result.message });
    }

    const deviceToken = signJwt(
      { deviceId: result.deviceId, parentId: result.parentId, role: 'child' },
      365 * 86_400,
    );

    sendToParent(result.parentId, {
      type: 'device.paired',
      deviceId: result.deviceId,
      name: result.name,
    });

    return reply.code(201).send({
      deviceId: result.deviceId,
      parentId: result.parentId,
      deviceToken,
      policy: {
        antiUninstallEnabled: false,
        pinConfigured: false,
        locationIntervalSec: 120,
      },
    });
  },
);

fastify.get('/api/v1/child/policy', async (request, reply) => {
  const child = requireActiveChild(request, reply);
  if (!child) return;
  const row = child.deviceRow;
  return reply.send({
    antiUninstallEnabled: Boolean(row.anti_uninstall_enabled),
    pinConfigured: Boolean(row.pin_hash),
    pinUpdatedAtMs: row.pin_updated_at_ms,
    locationIntervalSec: row.location_interval_sec,
    isLocked: Boolean(row.is_locked),
    lockMessage: row.lock_message || null,
    lockCallbackNumber: row.lock_callback_number || null,
    lockedAtMs: row.locked_at_ms || 0,
  });
});

fastify.post('/api/v1/child/heartbeat', async (request, reply) => {
  const child = requireActiveChild(request, reply);
  if (!child) return;
  const { deviceId, parentId } = child.payload;
  const body = request.body || {};
  const nowMs = Date.now();
  const batteryPercent = Math.max(0, Math.min(100, Number(body.batteryPercent || 0)));
  const isCharging = body.isCharging ? 1 : 0;
  const signalQuality = String(body.signalQuality || 'Good').slice(0, 24);
  const deviceAdminActive = body.deviceAdminActive ? 1 : 0;
  const deviceOwnerActive = body.deviceOwnerActive === undefined
    ? child.deviceRow.device_owner_active
    : (body.deviceOwnerActive ? 1 : 0);
  const usageAccessGranted = body.usageAccessGranted === undefined
    ? child.deviceRow.usage_access_granted
    : (body.usageAccessGranted ? 1 : 0);
  const isOnline = body.isOnline === false ? 0 : 1;

  db.prepare(`
    UPDATE devices
    SET is_online = ?, battery_percent = ?, is_charging = ?, signal_quality = ?,
        device_admin_active = ?, device_owner_active = ?, usage_access_granted = ?, last_seen_at_ms = ?
    WHERE id = ? AND parent_id = ?
  `).run(
    isOnline, batteryPercent, isCharging, signalQuality,
    deviceAdminActive, deviceOwnerActive, usageAccessGranted, nowMs,
    deviceId, parentId,
  );

  sendToDeviceParents(deviceId, parentId, {
    type: 'device.status',
    deviceId,
    isOnline: Boolean(isOnline),
    batteryPercent,
    isCharging: Boolean(isCharging),
    signalQuality,
    deviceAdminActive: Boolean(deviceAdminActive),
    deviceOwnerActive: Boolean(deviceOwnerActive),
    usageAccessGranted: Boolean(usageAccessGranted),
    timestampMs: nowMs,
  });

  return reply.send({ ok: true, serverTimeMs: nowMs });
});

fastify.post(
  '/api/v1/child/alerts',
  { config: { rateLimit: { max: 30, timeWindow: '1 minute' } } },
  async (request, reply) => {
    const child = requireActiveChild(request, reply);
    if (!child) return;
    const { deviceId, parentId } = child.payload;
    const body = request.body || {};
    const type = String(body.type || '').trim().toUpperCase();
    const severity = String(body.severity || 'WARNING').trim().toUpperCase();
    const title = String(body.title || '').trim();
    const message = String(body.message || '').trim();
    const occurredAtMs = Number(body.occurredAtMs) || Date.now();

    if (!ALLOWED_ALERT_TYPES.has(type) || !title) {
      return reply.code(400).send({ error: 'invalid_alert', message: 'Valid alert type and title required.' });
    }

    const dto = createAndBroadcastAlert({
      parentId,
      deviceId,
      deviceName: child.deviceRow.name,
      type,
      severity,
      title,
      message,
      occurredAtMs,
    });

    return reply.code(201).send({ ok: true, alert: dto });
  },
);

fastify.post('/api/v1/child/lock-ack', async (request, reply) => {
  const child = requireActiveChild(request, reply);
  if (!child) return;
  const { deviceId, parentId } = child.payload;
  const body = request.body || {};
  const isLocked = Boolean(body.isLocked);
  const nowMs = Date.now();

  if (!isLocked && child.deviceRow.is_locked) {
    db.prepare(`
      UPDATE devices
      SET is_locked = 0, lock_message = NULL, lock_callback_number = NULL, locked_at_ms = 0
      WHERE id = ? AND parent_id = ?
    `).run(deviceId, parentId);
    sendToDeviceParents(deviceId, parentId, {
      type: 'lock.state',
      deviceId,
      isLocked: false,
      lockMessage: null,
      lockCallbackNumber: null,
      lockedAtMs: 0,
    });
    createAndBroadcastAlert({
      parentId,
      deviceId,
      deviceName: child.deviceRow.name,
      type: 'LOCK_CHANGED',
      severity: 'INFO',
      title: 'Phone unlocked with Parent PIN',
      message: `${child.deviceRow.name} was unlocked locally.`,
      occurredAtMs: nowMs,
    });
  }

  return reply.send({ ok: true, isLocked });
});

fastify.post(
  '/api/v1/child/usage',
  { config: { rateLimit: { max: 20, timeWindow: '5 minutes' } } },
  async (request, reply) => {
    const child = requireActiveChild(request, reply);
    if (!child) return;
    const { deviceId, parentId } = child.payload;
    const body = request.body || {};
    const reportDate = String(body.reportDate || new Date().toISOString().slice(0, 10)).trim();
    if (!/^\d{4}-\d{2}-\d{2}$/.test(reportDate)) {
      return reply.code(400).send({ error: 'invalid_date', message: 'reportDate must be YYYY-MM-DD.' });
    }
    const usageAccessGranted = body.usageAccessGranted === false ? 0 : 1;
    const rawEntries = Array.isArray(body.entries) ? body.entries.slice(0, 20) : [];
    const entries = rawEntries
      .map((e) => ({
        packageName: String((e && e.packageName) || '').trim().slice(0, 120),
        appLabel: String((e && e.appLabel) || '').trim().slice(0, 60),
        foregroundMs: Math.max(0, Math.min(86_400_000, Math.floor(Number((e && e.foregroundMs) || 0)))),
        lastUsedAtMs: Math.max(0, Math.floor(Number((e && e.lastUsedAtMs) || 0))),
      }))
      .filter((e) => e.packageName && e.foregroundMs > 0);
    const totalScreenTimeMs = Math.max(
      0,
      Math.min(86_400_000, Math.floor(Number(body.totalScreenTimeMs) || entries.reduce((sum, e) => sum + e.foregroundMs, 0))),
    );
    const nowMs = Date.now();

    db.prepare('UPDATE devices SET usage_access_granted = ? WHERE id = ? AND parent_id = ?')
      .run(usageAccessGranted, deviceId, parentId);

    db.prepare(`
      INSERT INTO device_usage_reports (id, device_id, report_date, total_screen_time_ms, entries_json, updated_at_ms)
      VALUES (?, ?, ?, ?, ?, ?)
      ON CONFLICT(device_id, report_date) DO UPDATE SET
        total_screen_time_ms = excluded.total_screen_time_ms,
        entries_json = excluded.entries_json,
        updated_at_ms = excluded.updated_at_ms
    `).run(crypto.randomUUID(), deviceId, reportDate, totalScreenTimeMs, JSON.stringify(entries), nowMs);

    sendToDeviceParents(deviceId, parentId, {
      type: 'usage.updated',
      deviceId,
      reportDate,
      totalScreenTimeMs,
      usageAccessGranted: Boolean(usageAccessGranted),
      updatedAtMs: nowMs,
      entries,
    });

    return reply.send({ ok: true, reportDate, totalScreenTimeMs, updatedAtMs: nowMs });
  },
);

fastify.post('/api/v1/child/location', async (request, reply) => {
  const child = requireActiveChild(request, reply);
  if (!child) return;
  const { deviceId, parentId } = child.payload;
  const body = request.body || {};
  const lat = Number(body.latitude);
  const lng = Number(body.longitude);
  if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
    return reply.code(400).send({ error: 'invalid_coordinates', message: 'Valid latitude and longitude required.' });
  }
  const accuracy = Number.isFinite(Number(body.accuracyMeters)) ? Number(body.accuracyMeters) : 0;
  const speed = Number.isFinite(Number(body.speedMps)) ? Number(body.speedMps) : 0;
  const addressLabel = body.addressLabel ? String(body.addressLabel).slice(0, 140) : null;
  const recordedAtMs = Number(body.recordedAtMs) || Date.now();

  db.prepare(`
    INSERT INTO location_points (device_id, latitude, longitude, accuracy_meters, speed_mps, address_label, recorded_at_ms)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(deviceId, lat, lng, accuracy, speed, addressLabel, recordedAtMs);

  db.prepare(`
    UPDATE devices
    SET latitude = ?, longitude = ?, accuracy_meters = ?, speed_mps = ?,
        address_label = COALESCE(?, address_label), location_updated_at_ms = ?, last_seen_at_ms = ?, is_online = 1
    WHERE id = ? AND parent_id = ?
  `).run(lat, lng, accuracy, speed, addressLabel, recordedAtMs, Date.now(), deviceId, parentId);

  sendToDeviceParents(deviceId, parentId, {
    type: 'location.update',
    deviceId,
    latitude: lat,
    longitude: lng,
    accuracyMeters: accuracy,
    speedMps: speed,
    addressLabel,
    recordedAtMs,
  });

  evaluateSafeZones(deviceId, parentId, lat, lng, recordedAtMs);

  return reply.send({ ok: true });
});

fastify.post(
  '/api/v1/child/guard/verify-pin',
  { config: { rateLimit: { max: 8, timeWindow: '5 minutes' } } },
  async (request, reply) => {
    const child = requireActiveChild(request, reply);
    if (!child) return;
    const pin = String((request.body && request.body.pin) || '').trim();
    if (!child.deviceRow.pin_hash) return reply.send({ valid: false });
    return reply.send({ valid: verifySecret(pin, child.deviceRow.pin_hash) });
  },
);

fastify.post(
  '/api/v1/child/guard/verify-unlock',
  { config: { rateLimit: { max: 8, timeWindow: '5 minutes' } } },
  async (request, reply) => {
    const child = requireActiveChild(request, reply);
    if (!child) return;
    const { deviceId } = child.payload;
    const code = String((request.body && request.body.code) || '').trim().toUpperCase();
    if (!code) return reply.send({ valid: false });

    const consumeTx = db.transaction(() => {
      const codeHash = sha256Hex(code);
      const row = db.prepare(`
        SELECT id, expires_at_ms, used
        FROM emergency_unlock_codes
        WHERE device_id = ? AND code_hash = ? AND used = 0
      `).get(deviceId, codeHash);
      if (!row || row.expires_at_ms <= Date.now()) return false;
      db.prepare('UPDATE emergency_unlock_codes SET used = 1 WHERE id = ?').run(row.id);
      return true;
    });

    return reply.send({ valid: consumeTx() });
  },
);

// ---------------------------------------------------------------------------
// Live Child Notifications Tracking
// ---------------------------------------------------------------------------
fastify.post(
  '/api/v1/child/notifications',
  { config: { rateLimit: { max: 60, timeWindow: '1 minute' } } },
  async (request, reply) => {
    const child = requireActiveChild(request, reply);
    if (!child) return;
    const { deviceId, parentId } = child.payload;
    const body = request.body || {};
    const packageName = String(body.packageName || '').trim().slice(0, 120);
    const appLabel = String(body.appLabel || packageName || 'App').trim().slice(0, 60);
    const title = String(body.title || '').trim().slice(0, 120);
    const textPreview = String(body.textPreview || '').trim().slice(0, 240);
    const postedAtMs = Number(body.postedAtMs) || Date.now();

    if (!packageName || (!title && !textPreview)) {
      return reply.code(400).send({ error: 'empty_notification', message: 'Notification content required.' });
    }

    const info = db.prepare(`
      INSERT INTO child_notifications (device_id, package_name, app_label, title, text_preview, posted_at_ms)
      VALUES (?, ?, ?, ?, ?, ?)
    `).run(deviceId, packageName, appLabel, title, textPreview, postedAtMs);

    sendToDeviceParents(deviceId, parentId, {
      type: 'notification.new',
      id: Number(info.lastInsertRowid),
      deviceId,
      packageName,
      appLabel,
      title,
      textPreview,
      postedAtMs,
    });

    return reply.code(201).send({ ok: true, id: Number(info.lastInsertRowid) });
  },
);

fastify.get('/api/v1/devices/:id/notifications', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const access = getAccessibleDevice(deviceId, auth.userRow.id);
  if (!access) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const limit = Math.max(1, Math.min(100, Number((request.query && request.query.limit) || 50)));
  const rows = db.prepare(`
    SELECT id, device_id, package_name, app_label, title, text_preview, posted_at_ms
    FROM child_notifications
    WHERE device_id = ?
    ORDER BY posted_at_ms DESC
    LIMIT ?
  `).all(deviceId, limit);

  return reply.send(
    rows.map((r) => ({
      id: r.id,
      deviceId: r.device_id,
      packageName: r.package_name,
      appLabel: r.app_label,
      title: r.title,
      textPreview: r.text_preview,
      postedAtMs: r.posted_at_ms,
    })),
  );
});

fastify.delete('/api/v1/devices/:id/notifications', async (request, reply) => {
  const auth = requireParent(request, reply);
  if (!auth) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, auth.userRow.id);
  if (!device) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  db.prepare('DELETE FROM child_notifications WHERE device_id = ?').run(deviceId);
  return reply.code(204).send();
});

// ---------------------------------------------------------------------------
// WebSocket Signaling Hub (/ws/signal?token=<jwt>)
// ---------------------------------------------------------------------------
fastify.get('/ws/signal', { websocket: true }, (socket, req) => {
  const token = String((req.query && req.query.token) || '').trim();
  const payload = verifyJwt(token);
  if (!payload || (payload.role !== 'parent' && payload.role !== 'child')) {
    socket.close(4001, 'Unauthorized');
    return;
  }

  if (payload.role === 'parent') {
    const auth = validateParentPayload(payload);
    if (!auth) {
      socket.close(4001, 'Unauthorized');
      return;
    }
    const parentId = auth.userRow.id;
    const entry = { socket, sessionId: auth.sessionId };
    addParentSocket(parentId, entry);

    socket.on('message', (raw) => {
      try {
        const msg = JSON.parse(raw.toString('utf8'));
        const deviceId = String(msg.deviceId || '');
        const access = getAccessibleDevice(deviceId, parentId);
        if (!access) return;

        const allowedTypes = new Set([
          'stream.request',
          'stream.command',
          'webrtc.offer',
          'webrtc.ice',
          'location.ping',
          'location.interval',
          'usage.request',
        ]);
        if (!allowedTypes.has(msg.type)) return;

        if (msg.type === 'stream.request' || msg.type === 'webrtc.offer') {
          const freshParent = db.prepare('SELECT * FROM users WHERE id = ?').get(parentId);
          if (!isUserEntitled(freshParent, Date.now())) {
            socket.send(JSON.stringify({
              type: 'stream.ended',
              deviceId,
              reason: 'Active trial or license required.',
            }));
            return;
          }
        }

        if (msg.type === 'location.interval') {
          const sec = Math.max(15, Math.min(900, Number(msg.intervalSec || 120)));
          db.prepare('UPDATE devices SET location_interval_sec = ? WHERE id = ?').run(sec, deviceId);
          sendToChild(deviceId, { type: 'location.interval', intervalSec: sec });
          return;
        }
        sendToChild(deviceId, { ...msg, parentId });
      } catch {
        // Ignore malformed client frames
      }
    });

    socket.on('close', () => removeParentSocket(parentId, entry));
    return;
  }

  // Astha Bird WebSocket connection
  const { deviceId, parentId } = payload;
  const exists = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parentId);
  if (!exists) {
    socket.close(4002, 'Device unpaired');
    return;
  }

  childSockets.set(deviceId, socket);
  const nowMs = Date.now();
  db.prepare('UPDATE devices SET is_online = 1, last_seen_at_ms = ? WHERE id = ?').run(nowMs, deviceId);
  const fresh = db.prepare('SELECT * FROM devices WHERE id = ?').get(deviceId);
  sendToDeviceParents(deviceId, parentId, {
    type: 'device.status',
    deviceId,
    isOnline: true,
    batteryPercent: fresh.battery_percent,
    isCharging: Boolean(fresh.is_charging),
    signalQuality: fresh.signal_quality,
    deviceAdminActive: Boolean(fresh.device_admin_active),
    timestampMs: nowMs,
  });

  socket.on('message', (raw) => {
    try {
      const msg = JSON.parse(raw.toString('utf8'));
      const allowedTypes = new Set([
        'webrtc.answer',
        'webrtc.ice',
        'audio.level',
        'stream.ended',
        'location.update',
        'location.status',
        'device.status',
        'notification.new',
        'usage.updated',
        'lock.state',
      ]);
      if (!allowedTypes.has(msg.type)) return;
      sendToDeviceParents(deviceId, parentId, { ...msg, deviceId });
    } catch {
      // Ignore malformed frames
    }
  });

  socket.on('close', () => {
    if (childSockets.get(deviceId) === socket) {
      childSockets.delete(deviceId);
    }
    const offMs = Date.now();
    db.prepare('UPDATE devices SET is_online = 0, last_seen_at_ms = ? WHERE id = ?').run(offMs, deviceId);
    const current = db.prepare('SELECT * FROM devices WHERE id = ?').get(deviceId);
    if (current) {
      sendToDeviceParents(deviceId, parentId, {
        type: 'device.status',
        deviceId,
        isOnline: false,
        batteryPercent: current.battery_percent,
        isCharging: Boolean(current.is_charging),
        signalQuality: current.signal_quality,
        deviceAdminActive: Boolean(current.device_admin_active),
        timestampMs: offMs,
      });
    }
  });
});

// Hourly retention cleanup to keep SSD lean
setInterval(() => {
  try {
    const nowMs = Date.now();
    const cutoff = nowMs - config.locationRetentionDays * 86_400_000;
    const notifCutoff = nowMs - 7 * 86_400_000;
    const alertCutoff = nowMs - 30 * 86_400_000;
    db.prepare('DELETE FROM location_points WHERE recorded_at_ms < ?').run(cutoff);
    db.prepare('DELETE FROM child_notifications WHERE posted_at_ms < ?').run(notifCutoff);
    db.prepare('DELETE FROM safety_alerts WHERE occurred_at_ms < ?').run(alertCutoff);
    db.prepare('DELETE FROM device_usage_reports WHERE updated_at_ms < ?').run(alertCutoff);
    db.prepare('DELETE FROM pairing_codes WHERE expires_at_ms < ?').run(nowMs);
    db.prepare('DELETE FROM co_parent_invites WHERE expires_at_ms < ?').run(nowMs);
    db.prepare('DELETE FROM emergency_unlock_codes WHERE expires_at_ms < ?').run(nowMs);
    db.prepare('DELETE FROM email_otps WHERE expires_at_ms < ?').run(nowMs - 86_400_000);
    db.prepare('DELETE FROM refresh_tokens WHERE expires_at_ms < ? OR revoked = 1').run(nowMs - 86_400_000);
  } catch (err) {
    fastify.log.error(err, 'Cleanup failed');
  }
}, 3_600_000).unref();

fastify.listen({ port: config.port, host: config.host })
  .then(() => {
    fastify.log.info(`Astha Nest & Bird VPS listening on http://${config.host}:${config.port} (domain: ${config.publicDomain})`);
  })
  .catch((err) => {
    fastify.log.error(err);
    process.exit(1);
  });
