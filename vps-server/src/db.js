import Database from 'better-sqlite3';
import fs from 'node:fs';
import path from 'node:path';
import { config } from './config.js';
import { canonicalizeEmail, sha256Hex } from './security.js';

function addColumnIfMissing(db, table, columnDef) {
  const columnName = columnDef.split(/\s+/)[0];
  const cols = db.prepare(`PRAGMA table_info(${table})`).all();
  if (!cols.some((c) => c.name === columnName)) {
    db.exec(`ALTER TABLE ${table} ADD COLUMN ${columnDef}`);
  }
}

export function openDatabase(dbPath = config.databasePath) {
  fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  const db = new Database(dbPath);
  db.pragma('journal_mode = WAL');
  db.pragma('foreign_keys = ON');
  db.pragma('synchronous = NORMAL');

  db.exec(`
    CREATE TABLE IF NOT EXISTS users (
      id TEXT PRIMARY KEY,
      name TEXT NOT NULL,
      email TEXT NOT NULL UNIQUE,
      password_hash TEXT NOT NULL,
      trial_started_at_ms INTEGER NOT NULL,
      license_plan_name TEXT NOT NULL DEFAULT '3-Day Free Trial',
      license_expires_at_ms INTEGER NOT NULL,
      max_devices INTEGER NOT NULL DEFAULT 2,
      masked_license_key TEXT,
      created_at_ms INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS refresh_tokens (
      token_hash TEXT PRIMARY KEY,
      user_id TEXT NOT NULL,
      expires_at_ms INTEGER NOT NULL,
      revoked INTEGER NOT NULL DEFAULT 0,
      created_at_ms INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS email_otps (
      id TEXT PRIMARY KEY,
      user_id TEXT NOT NULL,
      email TEXT NOT NULL,
      purpose TEXT NOT NULL,
      code_hash TEXT NOT NULL,
      attempts INTEGER NOT NULL DEFAULT 0,
      expires_at_ms INTEGER NOT NULL,
      used INTEGER NOT NULL DEFAULT 0,
      created_at_ms INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_email_otps_user_purpose
      ON email_otps(user_id, purpose, created_at_ms DESC);

    CREATE TABLE IF NOT EXISTS trial_claims (
      id TEXT PRIMARY KEY,
      claim_type TEXT NOT NULL,
      claim_hash TEXT NOT NULL UNIQUE,
      user_id TEXT,
      created_at_ms INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS devices (
      id TEXT PRIMARY KEY,
      parent_id TEXT NOT NULL,
      name TEXT NOT NULL,
      model TEXT NOT NULL DEFAULT 'Android Device',
      android_version TEXT NOT NULL DEFAULT '7.0+',
      is_online INTEGER NOT NULL DEFAULT 0,
      battery_percent INTEGER NOT NULL DEFAULT 0,
      is_charging INTEGER NOT NULL DEFAULT 0,
      signal_quality TEXT NOT NULL DEFAULT 'Unknown',
      last_seen_at_ms INTEGER NOT NULL DEFAULT 0,
      anti_uninstall_enabled INTEGER NOT NULL DEFAULT 0,
      device_admin_active INTEGER NOT NULL DEFAULT 0,
      pin_hash TEXT,
      pin_updated_at_ms INTEGER NOT NULL DEFAULT 0,
      latitude REAL,
      longitude REAL,
      accuracy_meters REAL,
      speed_mps REAL,
      address_label TEXT,
      location_updated_at_ms INTEGER NOT NULL DEFAULT 0,
      location_interval_sec INTEGER NOT NULL DEFAULT 120,
      created_at_ms INTEGER NOT NULL,
      FOREIGN KEY (parent_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_devices_parent ON devices(parent_id);

    CREATE TABLE IF NOT EXISTS pairing_codes (
      code TEXT PRIMARY KEY,
      parent_id TEXT NOT NULL,
      qr_payload TEXT NOT NULL,
      expires_at_ms INTEGER NOT NULL,
      claimed INTEGER NOT NULL DEFAULT 0,
      created_at_ms INTEGER NOT NULL,
      FOREIGN KEY (parent_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS emergency_unlock_codes (
      id TEXT PRIMARY KEY,
      device_id TEXT NOT NULL,
      code_hash TEXT NOT NULL,
      expires_at_ms INTEGER NOT NULL,
      used INTEGER NOT NULL DEFAULT 0,
      created_at_ms INTEGER NOT NULL,
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );

    CREATE TABLE IF NOT EXISTS location_points (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      device_id TEXT NOT NULL,
      latitude REAL NOT NULL,
      longitude REAL NOT NULL,
      accuracy_meters REAL NOT NULL DEFAULT 0,
      speed_mps REAL NOT NULL DEFAULT 0,
      address_label TEXT,
      recorded_at_ms INTEGER NOT NULL,
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_location_device_time
      ON location_points(device_id, recorded_at_ms DESC);

    CREATE TABLE IF NOT EXISTS license_keys (
      id TEXT PRIMARY KEY,
      key_hash TEXT NOT NULL UNIQUE,
      masked_key TEXT NOT NULL,
      plan_name TEXT NOT NULL,
      duration_days INTEGER NOT NULL,
      max_devices INTEGER NOT NULL DEFAULT 2,
      redeemed_by_user_id TEXT,
      redeemed_at_ms INTEGER,
      revoked INTEGER NOT NULL DEFAULT 0,
      created_at_ms INTEGER NOT NULL,
      FOREIGN KEY (redeemed_by_user_id) REFERENCES users(id) ON DELETE SET NULL
    );

    CREATE TABLE IF NOT EXISTS child_notifications (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      device_id TEXT NOT NULL,
      package_name TEXT NOT NULL,
      app_label TEXT NOT NULL,
      title TEXT NOT NULL,
      text_preview TEXT NOT NULL,
      posted_at_ms INTEGER NOT NULL,
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_notifications_device_time
      ON child_notifications(device_id, posted_at_ms DESC);

    CREATE TABLE IF NOT EXISTS safe_zones (
      id TEXT PRIMARY KEY,
      device_id TEXT NOT NULL,
      name TEXT NOT NULL,
      latitude REAL NOT NULL,
      longitude REAL NOT NULL,
      radius_meters INTEGER NOT NULL DEFAULT 250,
      is_active INTEGER NOT NULL DEFAULT 1,
      last_state TEXT,
      created_at_ms INTEGER NOT NULL,
      updated_at_ms INTEGER NOT NULL,
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_safe_zones_device
      ON safe_zones(device_id);

    CREATE TABLE IF NOT EXISTS safety_alerts (
      id TEXT PRIMARY KEY,
      parent_id TEXT NOT NULL,
      device_id TEXT NOT NULL,
      device_name TEXT NOT NULL,
      type TEXT NOT NULL,
      severity TEXT NOT NULL,
      title TEXT NOT NULL,
      message TEXT NOT NULL,
      is_read INTEGER NOT NULL DEFAULT 0,
      occurred_at_ms INTEGER NOT NULL,
      FOREIGN KEY (parent_id) REFERENCES users(id) ON DELETE CASCADE,
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_safety_alerts_parent_time
      ON safety_alerts(parent_id, occurred_at_ms DESC);

    CREATE TABLE IF NOT EXISTS push_tokens (
      token TEXT PRIMARY KEY,
      user_id TEXT NOT NULL,
      session_id TEXT,
      platform TEXT NOT NULL DEFAULT 'android',
      updated_at_ms INTEGER NOT NULL,
      FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_push_tokens_user
      ON push_tokens(user_id);

    CREATE TABLE IF NOT EXISTS device_usage_reports (
      id TEXT PRIMARY KEY,
      device_id TEXT NOT NULL,
      report_date TEXT NOT NULL,
      total_screen_time_ms INTEGER NOT NULL DEFAULT 0,
      entries_json TEXT NOT NULL DEFAULT '[]',
      updated_at_ms INTEGER NOT NULL,
      UNIQUE(device_id, report_date),
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_usage_reports_device_date
      ON device_usage_reports(device_id, report_date DESC);

    CREATE TABLE IF NOT EXISTS co_parent_links (
      id TEXT PRIMARY KEY,
      owner_parent_id TEXT NOT NULL,
      co_parent_id TEXT NOT NULL,
      device_id TEXT NOT NULL,
      status TEXT NOT NULL DEFAULT 'active',
      created_at_ms INTEGER NOT NULL,
      UNIQUE(co_parent_id, device_id),
      FOREIGN KEY (owner_parent_id) REFERENCES users(id) ON DELETE CASCADE,
      FOREIGN KEY (co_parent_id) REFERENCES users(id) ON DELETE CASCADE,
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_coparent_links_co
      ON co_parent_links(co_parent_id, status);

    CREATE INDEX IF NOT EXISTS idx_coparent_links_device
      ON co_parent_links(device_id, status);

    CREATE TABLE IF NOT EXISTS co_parent_invites (
      code TEXT PRIMARY KEY,
      owner_parent_id TEXT NOT NULL,
      device_id TEXT NOT NULL,
      expires_at_ms INTEGER NOT NULL,
      claimed INTEGER NOT NULL DEFAULT 0,
      created_at_ms INTEGER NOT NULL,
      FOREIGN KEY (owner_parent_id) REFERENCES users(id) ON DELETE CASCADE,
      FOREIGN KEY (device_id) REFERENCES devices(id) ON DELETE CASCADE
    );
  `);

  // Idempotent schema migrations for existing VPS databases (zero data loss)
  addColumnIfMissing(db, 'users', 'canonical_email TEXT');
  addColumnIfMissing(db, 'users', 'email_verified INTEGER NOT NULL DEFAULT 1');
  addColumnIfMissing(db, 'users', 'email_verified_at_ms INTEGER');
  addColumnIfMissing(db, 'users', 'token_version INTEGER NOT NULL DEFAULT 0');
  addColumnIfMissing(db, 'users', 'failed_login_count INTEGER NOT NULL DEFAULT 0');
  addColumnIfMissing(db, 'users', 'locked_until_ms INTEGER NOT NULL DEFAULT 0');
  addColumnIfMissing(db, 'users', 'signup_device_hash TEXT');
  addColumnIfMissing(db, 'users', "role TEXT NOT NULL DEFAULT 'parent'");

  addColumnIfMissing(db, 'refresh_tokens', 'session_id TEXT');
  addColumnIfMissing(db, 'refresh_tokens', "device_label TEXT NOT NULL DEFAULT 'Astha Nest Device'");
  addColumnIfMissing(db, 'refresh_tokens', 'user_agent TEXT');
  addColumnIfMissing(db, 'refresh_tokens', 'last_used_at_ms INTEGER NOT NULL DEFAULT 0');

  addColumnIfMissing(db, 'devices', 'is_locked INTEGER NOT NULL DEFAULT 0');
  addColumnIfMissing(db, 'devices', 'lock_message TEXT');
  addColumnIfMissing(db, 'devices', 'lock_callback_number TEXT');
  addColumnIfMissing(db, 'devices', 'locked_at_ms INTEGER NOT NULL DEFAULT 0');
  addColumnIfMissing(db, 'devices', 'device_owner_active INTEGER NOT NULL DEFAULT 0');
  addColumnIfMissing(db, 'devices', 'usage_access_granted INTEGER NOT NULL DEFAULT 0');

  // Backfill canonical_email and trial_claims for legacy accounts
  const unmigrated = db.prepare('SELECT id, email, created_at_ms, canonical_email FROM users WHERE canonical_email IS NULL OR canonical_email = ""').all();
  const updateCanonical = db.prepare('UPDATE users SET canonical_email = ? WHERE id = ?');
  const insertClaim = db.prepare(`
    INSERT OR IGNORE INTO trial_claims (id, claim_type, claim_hash, user_id, created_at_ms)
    VALUES (?, 'email', ?, ?, ?)
  `);
  for (const row of unmigrated) {
    const canon = canonicalizeEmail(row.email);
    updateCanonical.run(canon, row.id);
    insertClaim.run(`legacy-email-${row.id}`, sha256Hex(`email:${canon}`), row.id, row.created_at_ms || Date.now());
  }

  return db;
}

export function buildSafeZoneDto(row) {
  return {
    id: row.id,
    deviceId: row.device_id,
    name: row.name,
    latitude: row.latitude,
    longitude: row.longitude,
    radiusMeters: row.radius_meters,
    isActive: Boolean(row.is_active),
    lastState: row.last_state || null,
    createdAtMs: row.created_at_ms,
    updatedAtMs: row.updated_at_ms,
  };
}

export function isUserEntitled(userRow, nowMs = Date.now()) {
  if (!userRow) return false;
  if (config.requireEmailVerification && !userRow.email_verified) return false;
  return userRow.license_expires_at_ms > nowMs;
}

export function buildLicenseDto(userRow, nowMs = Date.now()) {
  const isExpired = userRow.license_expires_at_ms <= nowMs;
  const hasPaidKey = Boolean(userRow.masked_license_key);
  let status = 'UNKNOWN';
  if (config.requireEmailVerification && !userRow.email_verified) {
    status = 'UNKNOWN';
  } else if (isExpired) {
    status = 'EXPIRED';
  } else if (hasPaidKey) {
    status = 'LICENSE_ACTIVE';
  } else {
    status = 'TRIAL_ACTIVE';
  }
  return {
    status,
    planName: userRow.license_plan_name,
    trialStartedAtMs: userRow.trial_started_at_ms,
    expiresAtMs: userRow.license_expires_at_ms,
    maxDevices: userRow.max_devices,
    maskedKey: userRow.masked_license_key || null,
    serverTimeMs: nowMs,
  };
}

export function buildAlertDto(row) {
  return {
    id: row.id,
    deviceId: row.device_id,
    deviceName: row.device_name,
    type: row.type,
    severity: row.severity,
    title: row.title,
    message: row.message,
    isRead: Boolean(row.is_read),
    occurredAtMs: row.occurred_at_ms,
  };
}

export function buildDeviceDto(row, accessRole = 'owner') {
  const role = accessRole === 'co_parent' ? 'co_parent' : 'owner';
  return {
    id: row.id,
    name: row.name,
    model: row.model,
    androidVersion: row.android_version,
    isOnline: Boolean(row.is_online),
    batteryPercent: row.battery_percent,
    isCharging: Boolean(row.is_charging),
    signalQuality: row.signal_quality,
    lastSeenAtMs: row.last_seen_at_ms,
    antiUninstallEnabled: Boolean(row.anti_uninstall_enabled),
    deviceAdminActive: Boolean(row.device_admin_active),
    deviceOwnerActive: Boolean(row.device_owner_active),
    usageAccessGranted: Boolean(row.usage_access_granted),
    isLocked: Boolean(row.is_locked),
    lockMessage: row.lock_message || null,
    lockCallbackNumber: row.lock_callback_number || null,
    lockedAtMs: row.locked_at_ms || 0,
    pinConfigured: Boolean(row.pin_hash),
    pinUpdatedAtMs: row.pin_updated_at_ms,
    latitude: row.latitude ?? null,
    longitude: row.longitude ?? null,
    accuracyMeters: row.accuracy_meters ?? null,
    speedMps: row.speed_mps ?? null,
    addressLabel: row.address_label ?? null,
    locationUpdatedAtMs: row.location_updated_at_ms,
    locationIntervalSec: row.location_interval_sec,
    accessRole: role,
    isOwner: role === 'owner',
  };
}
