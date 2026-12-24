#!/usr/bin/env node
import crypto from 'node:crypto';
import { openDatabase } from '../db.js';
import { config } from '../config.js';
import { generateEmailOtpDigits, sha256Hex } from '../security.js';

function parseArgs(argv) {
  const args = { _: [] };
  for (const part of argv) {
    if (part.startsWith('--')) {
      const eq = part.indexOf('=');
      if (eq !== -1) args[part.slice(2, eq)] = part.slice(eq + 1);
      else args[part.slice(2)] = 'true';
    } else {
      args._.push(part);
    }
  }
  return args;
}

const args = parseArgs(process.argv.slice(2));
const command = args._[0] || 'list';
const db = openDatabase();

function findUser(emailArg) {
  const email = String(emailArg || '').trim().toLowerCase();
  if (!email) {
    console.error('Missing --email=user@example.com');
    process.exit(1);
  }
  const row = db.prepare('SELECT * FROM users WHERE email = ?').get(email);
  if (!row) {
    console.error(`No Astha Nest account found for ${email}`);
    process.exit(1);
  }
  return row;
}

if (command === 'list') {
  const rows = db.prepare(`
    SELECT u.id, u.name, u.email, u.email_verified, u.license_plan_name, u.license_expires_at_ms,
           (SELECT COUNT(*) FROM devices d WHERE d.parent_id = u.id) AS device_count,
           (SELECT COUNT(*) FROM refresh_tokens r WHERE r.user_id = u.id AND r.revoked = 0 AND r.expires_at_ms > ?) AS session_count
    FROM users u
    ORDER BY u.created_at_ms DESC
    LIMIT 100
  `).all(Date.now());

  if (rows.length === 0) {
    console.log('\nNo Astha Nest users found.\n');
  } else {
    console.log('\nEMAIL                        | VERIFIED | PLAN              | BIRDS | SESSIONS | EXPIRES');
    console.log('-----------------------------+----------+-------------------+-------+----------+------------------');
    for (const r of rows) {
      const exp = new Date(r.license_expires_at_ms).toISOString().slice(0, 10);
      console.log(
        `${r.email.slice(0, 28).padEnd(28)} | ${(r.email_verified ? 'YES' : 'NO').padEnd(8)} | ${r.license_plan_name.slice(0, 17).padEnd(17)} | ${String(r.device_count).padStart(5)} | ${String(r.session_count).padStart(8)} | ${exp}`,
      );
    }
    console.log('');
  }
} else if (command === 'inspect') {
  const user = findUser(args.email);
  const devices = db.prepare('SELECT id, name, model, is_online, battery_percent FROM devices WHERE parent_id = ?').all(user.id);
  const sessions = db.prepare('SELECT session_id, device_label, last_used_at_ms, expires_at_ms FROM refresh_tokens WHERE user_id = ? AND revoked = 0 AND expires_at_ms > ?').all(user.id, Date.now());
  console.log('\nAstha Nest User:', {
    id: user.id,
    name: user.name,
    email: user.email,
    canonicalEmail: user.canonical_email,
    emailVerified: Boolean(user.email_verified),
    plan: user.license_plan_name,
    expiresAt: new Date(user.license_expires_at_ms).toISOString(),
    maxDevices: user.max_devices,
    failedLoginCount: user.failed_login_count,
    lockedUntil: user.locked_until_ms > Date.now() ? new Date(user.locked_until_ms).toISOString() : null,
    birdDevices: devices,
    activeSessions: sessions,
  });
  console.log('');
} else if (command === 'verify-email') {
  const user = findUser(args.email);
  const nowMs = Date.now();
  const grantTrial = args.trial !== 'false';
  let newExpires = user.license_expires_at_ms;
  if (grantTrial && !user.email_verified && newExpires <= nowMs && !user.masked_license_key) {
    newExpires = nowMs + config.trialDurationHours * 3_600_000;
  }
  db.prepare(`
    UPDATE users
    SET email_verified = 1, email_verified_at_ms = ?, license_expires_at_ms = ?
    WHERE id = ?
  `).run(nowMs, newExpires, user.id);
  console.log(`Verified ${user.email}. Expires: ${new Date(newExpires).toISOString()}`);
} else if (command === 'reset-code') {
  const user = findUser(args.email);
  const nowMs = Date.now();
  const code = generateEmailOtpDigits();
  const expiresAtMs = nowMs + config.emailOtpTtlMinutes * 60_000;
  db.prepare("UPDATE email_otps SET used = 1 WHERE user_id = ? AND purpose = 'reset_password' AND used = 0").run(user.id);
  db.prepare(`
    INSERT INTO email_otps (id, user_id, email, purpose, code_hash, attempts, expires_at_ms, used, created_at_ms)
    VALUES (?, ?, ?, 'reset_password', ?, 0, ?, 0, ?)
  `).run(crypto.randomUUID(), user.id, user.email, sha256Hex(`reset_password:${user.id}:${code}`), expiresAtMs, nowMs);
  console.log(`\nOne-time password reset code for ${user.email}: ${code}`);
  console.log(`Valid until: ${new Date(expiresAtMs).toISOString()} (${config.emailOtpTtlMinutes} minutes)\n`);
} else if (command === 'revoke-sessions') {
  const user = findUser(args.email);
  db.prepare('UPDATE refresh_tokens SET revoked = 1 WHERE user_id = ?').run(user.id);
  db.prepare('UPDATE users SET token_version = token_version + 1, failed_login_count = 0, locked_until_ms = 0 WHERE id = ?').run(user.id);
  console.log(`Revoked all active sessions and cleared lockout for ${user.email}.`);
} else if (command === 'extend-plan') {
  const user = findUser(args.email);
  const days = Math.max(1, Number(args.days || 7));
  const nowMs = Date.now();
  const baseMs = Math.max(nowMs, user.license_expires_at_ms);
  const nextExp = baseMs + days * 86_400_000;
  db.prepare('UPDATE users SET license_expires_at_ms = ? WHERE id = ?').run(nextExp, user.id);
  console.log(`Extended ${user.email} by ${days} day(s). New expiry: ${new Date(nextExp).toISOString()}`);
} else if (command === 'delete') {
  const user = findUser(args.email);
  db.prepare('DELETE FROM users WHERE id = ?').run(user.id);
  console.log(`Deleted account ${user.email} (trial claim hashes retained to prevent free-trial abuse).`);
} else {
  console.log('Commands: list, inspect, verify-email, reset-code, revoke-sessions, extend-plan, delete');
  process.exit(1);
}
