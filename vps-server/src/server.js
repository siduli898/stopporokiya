import Fastify from 'fastify';
import cors from '@fastify/cors';
import rateLimit from '@fastify/rate-limit';
import websocket from '@fastify/websocket';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { config } from './config.js';
import { openDatabase, buildDeviceDto, buildLicenseDto, buildSafeZoneDto } from './db.js';
import {
  createTurnCredentials,
  generateEmergencyUnlockCode,
  generateOpaqueToken,
  generatePairingCodeDigits,
  hashSecret,
  sha256Hex,
  signJwt,
  verifyJwt,
  verifySecret,
} from './security.js';

const db = openDatabase();
const fastify = Fastify({ logger: true, trustProxy: true });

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

// In-memory WebSocket registries scoped strictly by parent user ID and device ID
const parentSockets = new Map(); // userId -> Set<WebSocket>
const childSockets = new Map();  // deviceId -> WebSocket

function addParentSocket(userId, socket) {
  if (!parentSockets.has(userId)) parentSockets.set(userId, new Set());
  parentSockets.get(userId).add(socket);
}

function removeParentSocket(userId, socket) {
  const set = parentSockets.get(userId);
  if (!set) return;
  set.delete(socket);
  if (set.size === 0) parentSockets.delete(userId);
}

function sendToParent(userId, payload) {
  const set = parentSockets.get(userId);
  if (!set) return false;
  const serialized = JSON.stringify(payload);
  let delivered = false;
  for (const sock of set) {
    if (sock.readyState === 1) {
      sock.send(serialized);
      delivered = true;
    }
  }
  return delivered;
}

function sendToChild(deviceId, payload) {
  const sock = childSockets.get(deviceId);
  if (!sock || sock.readyState !== 1) return false;
  sock.send(JSON.stringify(payload));
  return true;
}

function issueParentTokens(userRow) {
  const nowMs = Date.now();
  const accessToken = signJwt(
    { sub: userRow.id, role: 'parent', email: userRow.email },
    config.accessTokenTtlSec,
  );
  const refreshToken = generateOpaqueToken();
  const refreshExpiresMs = nowMs + config.refreshTokenTtlDays * 86_400_000;
  db.prepare(`
    INSERT INTO refresh_tokens (token_hash, user_id, expires_at_ms, revoked, created_at_ms)
    VALUES (?, ?, ?, 0, ?)
  `).run(sha256Hex(refreshToken), userRow.id, refreshExpiresMs, nowMs);

  return {
    accessToken,
    refreshToken,
    parentName: userRow.name,
    parentEmail: userRow.email,
    license: buildLicenseDto(userRow, nowMs),
  };
}

function getBearerPayload(request) {
  const header = request.headers.authorization || '';
  if (!header.startsWith('Bearer ')) return null;
  return verifyJwt(header.slice(7).trim());
}

function requireParent(request, reply) {
  const payload = getBearerPayload(request);
  if (!payload || payload.role !== 'parent' || !payload.sub) {
    reply.code(401).send({ error: 'unauthorized', message: 'Valid parent session required.' });
    return null;
  }
  return payload;
}

function requireChild(request, reply) {
  const payload = getBearerPayload(request);
  if (!payload || payload.role !== 'child' || !payload.deviceId || !payload.parentId) {
    reply.code(401).send({ error: 'unauthorized', message: 'Valid child device token required.' });
    return null;
  }
  return payload;
}

function isValidEmail(email) {
  return typeof email === 'string' && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());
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

function evaluateSafeZones(deviceId, parentId, lat, lng, occurredAtMs) {
  const zones = db.prepare('SELECT * FROM safe_zones WHERE device_id = ? AND is_active = 1').all(deviceId);
  if (zones.length === 0) return;
  const device = db.prepare('SELECT name FROM devices WHERE id = ?').get(deviceId);
  const deviceName = device ? device.name : 'Child Device';

  for (const zone of zones) {
    const dist = haversineMeters(lat, lng, zone.latitude, zone.longitude);
    const nextState = dist <= zone.radius_meters ? 'inside' : 'outside';
    const prevState = zone.last_state;
    if (prevState !== nextState) {
      db.prepare('UPDATE safe_zones SET last_state = ?, updated_at_ms = ? WHERE id = ?')
        .run(nextState, occurredAtMs, zone.id);
      // Emit alert on real transitions (ignore initial unknown baseline unless outside)
      if (prevState === 'inside' || prevState === 'outside' || nextState === 'outside') {
        sendToParent(parentId, {
          type: 'geofence.alert',
          zoneId: zone.id,
          zoneName: zone.name,
          deviceId,
          deviceName,
          transition: nextState === 'outside' ? 'exit' : 'enter',
          latitude: lat,
          longitude: lng,
          distanceMeters: Math.round(dist),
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

// ---------------------------------------------------------------------------
// Health Check & Self-Hosted App Update Check
// ---------------------------------------------------------------------------
fastify.get('/health', async () => ({
  status: 'ok',
  version: '1.1.0',
  serverTimeMs: Date.now(),
}));

fastify.get('/api/v1/app/update', async (request, reply) => {
  const appKey = String((request.query && request.query.app) || '').trim().toLowerCase();
  const currentCode = Number((request.query && request.query.versionCode) || 0);
  if (appKey !== 'parent' && appKey !== 'child') {
    return reply.code(400).send({ error: 'invalid_app', message: 'Query parameter app must be parent or child.' });
  }
  const safeCurrent = Number.isFinite(currentCode) && currentCode > 0 ? Math.floor(currentCode) : 0;
  const manifest = readReleasesManifest();
  const entry = manifest && manifest[appKey];
  if (!entry || !Number.isFinite(Number(entry.versionCode))) {
    return reply.send({
      app: appKey,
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
  const apkUrl = typeof entry.apkUrl === 'string' && /^https:\/\//i.test(entry.apkUrl.trim())
    ? entry.apkUrl.trim()
    : null;
  return reply.send({
    app: appKey,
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
// Parent Auth & 3-Day Trial
// ---------------------------------------------------------------------------
fastify.post(
  '/api/v1/auth/register',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const body = request.body || {};
    const name = String(body.name || '').trim();
    const email = String(body.email || '').trim().toLowerCase();
    const password = String(body.password || '');

    if (name.length < 2 || name.length > 80) {
      return reply.code(400).send({ error: 'invalid_name', message: 'Enter your name (2–80 characters).' });
    }
    if (!isValidEmail(email)) {
      return reply.code(400).send({ error: 'invalid_email', message: 'Enter a valid email address.' });
    }
    if (password.length < 6 || password.length > 128) {
      return reply.code(400).send({ error: 'invalid_password', message: 'Password must be at least 6 characters.' });
    }

    const existing = db.prepare('SELECT id FROM users WHERE email = ?').get(email);
    if (existing) {
      return reply.code(409).send({ error: 'email_exists', message: 'An account with this email already exists.' });
    }

    const nowMs = Date.now();
    const trialExpiresMs = nowMs + config.trialDurationHours * 3_600_000;
    const id = crypto.randomUUID();
    const passwordHash = hashSecret(password);

    db.prepare(`
      INSERT INTO users (
        id, name, email, password_hash, trial_started_at_ms,
        license_plan_name, license_expires_at_ms, max_devices, masked_license_key, created_at_ms
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?)
    `).run(id, name, email, passwordHash, nowMs, '3-Day Free Trial', trialExpiresMs, config.trialMaxDevices, nowMs);

    const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(id);
    return reply.code(201).send(issueParentTokens(userRow));
  },
);

fastify.post(
  '/api/v1/auth/login',
  { config: { rateLimit: { max: 15, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const body = request.body || {};
    const email = String(body.email || '').trim().toLowerCase();
    const password = String(body.password || '');

    const userRow = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
    if (!userRow || !verifySecret(password, userRow.password_hash)) {
      return reply.code(401).send({ error: 'invalid_credentials', message: 'Invalid email or password.' });
    }
    return reply.send(issueParentTokens(userRow));
  },
);

fastify.post('/api/v1/auth/refresh', async (request, reply) => {
  const refreshToken = String((request.body && request.body.refreshToken) || '').trim();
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
  return reply.send(issueParentTokens(userRow));
});

fastify.post('/api/v1/auth/logout', async (request, reply) => {
  const refreshToken = String((request.body && request.body.refreshToken) || '').trim();
  if (refreshToken) {
    db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE token_hash = ?').run(sha256Hex(refreshToken));
  }
  return reply.send({ ok: true });
});

// ---------------------------------------------------------------------------
// Parent Device Registry & Pairing
// ---------------------------------------------------------------------------
fastify.get('/api/v1/devices', async (request, reply) => {
  const parent = requireParent(request, reply);
  if (!parent) return;
  const rows = db.prepare('SELECT * FROM devices WHERE parent_id = ? ORDER BY last_seen_at_ms DESC').all(parent.sub);
  return reply.send(rows.map(buildDeviceDto));
});

fastify.delete('/api/v1/devices/:id', async (request, reply) => {
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const info = db.prepare('DELETE FROM devices WHERE id = ? AND parent_id = ?').run(deviceId, parent.sub);
  if (info.changes === 0) {
    return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });
  }
  const sock = childSockets.get(deviceId);
  if (sock) {
    sock.close(4001, 'Unpaired by parent');
    childSockets.delete(deviceId);
  }
  return reply.code(204).send();
});

fastify.post('/api/v1/pairing/create', async (request, reply) => {
  const parent = requireParent(request, reply);
  if (!parent) return;

  const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(parent.sub);
  if (!userRow) return reply.code(401).send({ error: 'unauthorized', message: 'Account not found.' });

  const deviceCount = db.prepare('SELECT COUNT(*) AS cnt FROM devices WHERE parent_id = ?').get(parent.sub).cnt;
  if (deviceCount >= userRow.max_devices) {
    return reply.code(403).send({
      error: 'device_limit',
      message: `Your plan allows up to ${userRow.max_devices} paired child device(s).`,
    });
  }

  const nowMs = Date.now();
  const expiresAtMs = nowMs + 10 * 60_000; // 10-minute TTL
  db.prepare('DELETE FROM pairing_codes WHERE parent_id = ? OR expires_at_ms < ?').run(parent.sub, nowMs);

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
  `).run(code, parent.sub, qrPayload, expiresAtMs, nowMs);

  return reply.code(201).send({ code, qrPayload, expiresAtMs });
});

// ---------------------------------------------------------------------------
// Parent Location History
// ---------------------------------------------------------------------------
fastify.get('/api/v1/devices/:id/location/history', async (request, reply) => {
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
  if (!device) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
  if (!device) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const rows = db.prepare('SELECT * FROM safe_zones WHERE device_id = ? ORDER BY created_at_ms DESC').all(deviceId);
  return reply.send(rows.map(buildSafeZoneDto));
});

fastify.post('/api/v1/devices/:id/safe-zones', async (request, reply) => {
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
  if (!device) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const zoneId = String(request.params.zoneId || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
  if (!device) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const zoneId = String(request.params.zoneId || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
  if (!device) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

  const info = db.prepare('DELETE FROM safe_zones WHERE id = ? AND device_id = ?').run(zoneId, deviceId);
  if (info.changes === 0) return reply.code(404).send({ error: 'not_found', message: 'Safe zone not found.' });
  return reply.code(204).send();
});

// ---------------------------------------------------------------------------
// Parent Anti-Uninstall & PIN Guard
// ---------------------------------------------------------------------------
fastify.patch('/api/v1/devices/:id/guard', async (request, reply) => {
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const enabled = Boolean(request.body && request.body.antiUninstallEnabled);

  const row = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const pin = String((request.body && request.body.pin) || '').trim();
  if (!/^\d{4,6}$/.test(pin)) {
    return reply.code(400).send({ error: 'invalid_pin', message: 'PIN must be 4 to 6 digits.' });
  }

  const row = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const row = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(parent.sub);
  if (!userRow) return reply.code(404).send({ error: 'not_found', message: 'Account not found.' });
  return reply.send(buildLicenseDto(userRow, Date.now()));
});

fastify.post(
  '/api/v1/license/activate',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const parent = requireParent(request, reply);
    if (!parent) return;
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
      const userRow = db.prepare('SELECT * FROM users WHERE id = ?').get(parent.sub);
      if (!userRow) {
        return { error: 'user_not_found', status: 404, message: 'Account not found.' };
      }

      const nowMs = Date.now();
      const baseMs = Math.max(nowMs, userRow.license_expires_at_ms);
      const newExpiresMs = baseMs + keyRow.duration_days * 86_400_000;

      db.prepare(`
        UPDATE license_keys SET redeemed_by_user_id = ?, redeemed_at_ms = ? WHERE id = ?
      `).run(parent.sub, nowMs, keyRow.id);

      db.prepare(`
        UPDATE users
        SET license_plan_name = ?, license_expires_at_ms = ?, max_devices = ?, masked_license_key = ?
        WHERE id = ?
      `).run(keyRow.plan_name, newExpiresMs, keyRow.max_devices, keyRow.masked_key, parent.sub);

      return { user: db.prepare('SELECT * FROM users WHERE id = ?').get(parent.sub) };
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
  const auth = getBearerPayload(request);
  if (!auth || (!auth.sub && !auth.deviceId)) {
    return reply.code(401).send({ error: 'unauthorized', message: 'Authentication required.' });
  }
  const actorId = auth.role === 'child' ? auth.deviceId : auth.sub;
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
// Child Companion Endpoints (Ready for Separate Child APK)
// ---------------------------------------------------------------------------
fastify.post(
  '/api/v1/pairing/claim',
  { config: { rateLimit: { max: 10, timeWindow: '15 minutes' } } },
  async (request, reply) => {
    const body = request.body || {};
    const code = String(body.code || '').trim();
    const name = String(body.name || 'Child Device').trim().slice(0, 60);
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
      if (!parentRow) return { error: 'parent_missing', status: 404, message: 'Parent account not found.' };

      const count = db.prepare('SELECT COUNT(*) AS cnt FROM devices WHERE parent_id = ?').get(parentRow.id).cnt;
      if (count >= parentRow.max_devices) {
        return { error: 'device_limit', status: 403, message: 'Parent account reached maximum device limit.' };
      }

      const deviceId = crypto.randomUUID();
      db.prepare('UPDATE pairing_codes SET claimed = 1 WHERE code = ?').run(code);
      db.prepare(`
        INSERT INTO devices (id, parent_id, name, model, android_version, is_online, last_seen_at_ms, created_at_ms)
        VALUES (?, ?, ?, ?, ?, 1, ?, ?)
      `).run(deviceId, parentRow.id, name, model, androidVersion, nowMs, nowMs);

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
  const child = requireChild(request, reply);
  if (!child) return;
  const row = db.prepare('SELECT * FROM devices WHERE id = ? AND parent_id = ?').get(child.deviceId, child.parentId);
  if (!row) return reply.code(404).send({ error: 'unpaired', message: 'Device is no longer paired.' });
  return reply.send({
    antiUninstallEnabled: Boolean(row.anti_uninstall_enabled),
    pinConfigured: Boolean(row.pin_hash),
    pinUpdatedAtMs: row.pin_updated_at_ms,
    locationIntervalSec: row.location_interval_sec,
  });
});

fastify.post('/api/v1/child/heartbeat', async (request, reply) => {
  const child = requireChild(request, reply);
  if (!child) return;
  const body = request.body || {};
  const nowMs = Date.now();
  const batteryPercent = Math.max(0, Math.min(100, Number(body.batteryPercent || 0)));
  const isCharging = body.isCharging ? 1 : 0;
  const signalQuality = String(body.signalQuality || 'Good').slice(0, 24);
  const deviceAdminActive = body.deviceAdminActive ? 1 : 0;
  const isOnline = body.isOnline === false ? 0 : 1;

  db.prepare(`
    UPDATE devices
    SET is_online = ?, battery_percent = ?, is_charging = ?, signal_quality = ?,
        device_admin_active = ?, last_seen_at_ms = ?
    WHERE id = ? AND parent_id = ?
  `).run(isOnline, batteryPercent, isCharging, signalQuality, deviceAdminActive, nowMs, child.deviceId, child.parentId);

  sendToParent(child.parentId, {
    type: 'device.status',
    deviceId: child.deviceId,
    isOnline: Boolean(isOnline),
    batteryPercent,
    isCharging: Boolean(isCharging),
    signalQuality,
    deviceAdminActive: Boolean(deviceAdminActive),
    timestampMs: nowMs,
  });

  return reply.send({ ok: true, serverTimeMs: nowMs });
});

fastify.post('/api/v1/child/location', async (request, reply) => {
  const child = requireChild(request, reply);
  if (!child) return;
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
  `).run(child.deviceId, lat, lng, accuracy, speed, addressLabel, recordedAtMs);

  db.prepare(`
    UPDATE devices
    SET latitude = ?, longitude = ?, accuracy_meters = ?, speed_mps = ?,
        address_label = COALESCE(?, address_label), location_updated_at_ms = ?, last_seen_at_ms = ?, is_online = 1
    WHERE id = ? AND parent_id = ?
  `).run(lat, lng, accuracy, speed, addressLabel, recordedAtMs, Date.now(), child.deviceId, child.parentId);

  sendToParent(child.parentId, {
    type: 'location.update',
    deviceId: child.deviceId,
    latitude: lat,
    longitude: lng,
    accuracyMeters: accuracy,
    speedMps: speed,
    addressLabel,
    recordedAtMs,
  });

  evaluateSafeZones(child.deviceId, child.parentId, lat, lng, recordedAtMs);

  return reply.send({ ok: true });
});

fastify.post(
  '/api/v1/child/guard/verify-pin',
  { config: { rateLimit: { max: 8, timeWindow: '5 minutes' } } },
  async (request, reply) => {
    const child = requireChild(request, reply);
    if (!child) return;
    const pin = String((request.body && request.body.pin) || '').trim();
    const row = db.prepare('SELECT pin_hash FROM devices WHERE id = ? AND parent_id = ?').get(child.deviceId, child.parentId);
    if (!row || !row.pin_hash) return reply.send({ valid: false });
    return reply.send({ valid: verifySecret(pin, row.pin_hash) });
  },
);

fastify.post(
  '/api/v1/child/guard/verify-unlock',
  { config: { rateLimit: { max: 8, timeWindow: '5 minutes' } } },
  async (request, reply) => {
    const child = requireChild(request, reply);
    if (!child) return;
    const code = String((request.body && request.body.code) || '').trim().toUpperCase();
    if (!code) return reply.send({ valid: false });

    const consumeTx = db.transaction(() => {
      const codeHash = sha256Hex(code);
      const row = db.prepare(`
        SELECT id, expires_at_ms, used
        FROM emergency_unlock_codes
        WHERE device_id = ? AND code_hash = ? AND used = 0
      `).get(child.deviceId, codeHash);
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
    const child = requireChild(request, reply);
    if (!child) return;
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
    `).run(child.deviceId, packageName, appLabel, title, textPreview, postedAtMs);

    sendToParent(child.parentId, {
      type: 'notification.new',
      id: Number(info.lastInsertRowid),
      deviceId: child.deviceId,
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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
  if (!device) return reply.code(404).send({ error: 'not_found', message: 'Device not found.' });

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
  const parent = requireParent(request, reply);
  if (!parent) return;
  const deviceId = String(request.params.id || '');
  const device = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parent.sub);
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
    const parentId = payload.sub;
    addParentSocket(parentId, socket);

    socket.on('message', (raw) => {
      try {
        const msg = JSON.parse(raw.toString('utf8'));
        const deviceId = String(msg.deviceId || '');
        const owns = db.prepare('SELECT id FROM devices WHERE id = ? AND parent_id = ?').get(deviceId, parentId);
        if (!owns) return;

        const allowedTypes = new Set([
          'stream.request',
          'stream.command',
          'webrtc.offer',
          'webrtc.ice',
          'location.ping',
          'location.interval',
        ]);
        if (!allowedTypes.has(msg.type)) return;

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

    socket.on('close', () => removeParentSocket(parentId, socket));
    return;
  }

  // Child device WebSocket connection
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
  sendToParent(parentId, {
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
      ]);
      if (!allowedTypes.has(msg.type)) return;
      sendToParent(parentId, { ...msg, deviceId });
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
      sendToParent(parentId, {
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

// Hourly retention cleanup to keep 80 GB SSD lean
setInterval(() => {
  try {
    const cutoff = Date.now() - config.locationRetentionDays * 86_400_000;
    const notifCutoff = Date.now() - 7 * 86_400_000;
    db.prepare('DELETE FROM location_points WHERE recorded_at_ms < ?').run(cutoff);
    db.prepare('DELETE FROM child_notifications WHERE posted_at_ms < ?').run(notifCutoff);
    db.prepare('DELETE FROM pairing_codes WHERE expires_at_ms < ?').run(Date.now());
    db.prepare('DELETE FROM emergency_unlock_codes WHERE expires_at_ms < ?').run(Date.now());
    db.prepare('DELETE FROM refresh_tokens WHERE expires_at_ms < ? OR revoked = 1').run(Date.now() - 86_400_000);
  } catch (err) {
    fastify.log.error(err, 'Cleanup failed');
  }
}, 3_600_000).unref();

fastify.listen({ port: config.port, host: config.host })
  .then(() => {
    fastify.log.info(`Astha VPS listening on http://${config.host}:${config.port} (domain: ${config.publicDomain})`);
  })
  .catch((err) => {
    fastify.log.error(err);
    process.exit(1);
  });
