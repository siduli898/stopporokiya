import Database from 'better-sqlite3';
import fs from 'node:fs';
import path from 'node:path';
import { config } from './config.js';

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
  `);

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

export function buildLicenseDto(userRow, nowMs = Date.now()) {
  const isExpired = userRow.license_expires_at_ms <= nowMs;
  const hasPaidKey = Boolean(userRow.masked_license_key);
  let status = 'UNKNOWN';
  if (isExpired) {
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

export function buildDeviceDto(row) {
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
    pinConfigured: Boolean(row.pin_hash),
    pinUpdatedAtMs: row.pin_updated_at_ms,
    latitude: row.latitude ?? null,
    longitude: row.longitude ?? null,
    accuracyMeters: row.accuracy_meters ?? null,
    speedMps: row.speed_mps ?? null,
    addressLabel: row.address_label ?? null,
    locationUpdatedAtMs: row.location_updated_at_ms,
    locationIntervalSec: row.location_interval_sec,
  };
}
