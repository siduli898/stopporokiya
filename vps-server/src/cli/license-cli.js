#!/usr/bin/env node
import crypto from 'node:crypto';
import { openDatabase } from '../db.js';
import { generateLicenseKeyString, maskLicenseKey, sha256Hex } from '../security.js';

function parseArgs(argv) {
  const args = { _: [] };
  for (const part of argv) {
    if (part.startsWith('--')) {
      const eq = part.indexOf('=');
      if (eq !== -1) {
        args[part.slice(2, eq)] = part.slice(eq + 1);
      } else {
        args[part.slice(2)] = 'true';
      }
    } else {
      args._.push(part);
    }
  }
  return args;
}

const args = parseArgs(process.argv.slice(2));
const command = args._[0] || 'list';
const db = openDatabase();

if (command === 'generate') {
  const plan = String(args.plan || 'Monthly Family').trim();
  const days = Math.max(1, Number(args.days || 30));
  const devices = Math.max(1, Number(args.devices || 2));
  const count = Math.max(1, Math.min(200, Number(args.count || 1)));
  const nowMs = Date.now();

  const insert = db.prepare(`
    INSERT INTO license_keys (id, key_hash, masked_key, plan_name, duration_days, max_devices, revoked, created_at_ms)
    VALUES (?, ?, ?, ?, ?, ?, 0, ?)
  `);

  console.log(`\nGenerated ${count} Nirapod license key(s) — ${plan} (${days}d, up to ${devices} devices):\n`);
  const generated = [];
  const tx = db.transaction(() => {
    for (let i = 0; i < count; i += 1) {
      const rawKey = generateLicenseKeyString();
      const masked = maskLicenseKey(rawKey);
      insert.run(crypto.randomUUID(), sha256Hex(rawKey), masked, plan, days, devices, nowMs);
      generated.push({ rawKey, masked });
    }
  });
  tx();

  generated.forEach((entry, idx) => {
    console.log(`  ${String(idx + 1).padStart(2, ' ')}. ${entry.rawKey}   (${entry.masked})`);
  });
  console.log('\nSave these plaintext keys now — only SHA-256 hashes are stored in SQLite.\n');
} else if (command === 'list') {
  const rows = db.prepare(`
    SELECT masked_key, plan_name, duration_days, max_devices, redeemed_by_user_id, redeemed_at_ms, revoked, created_at_ms
    FROM license_keys
    ORDER BY created_at_ms DESC
    LIMIT 100
  `).all();

  if (rows.length === 0) {
    console.log('\nNo license keys found yet. Run: npm run license:generate -- --plan="Annual Family" --days=365 --devices=3 --count=5\n');
  } else {
    console.log('\nKEY                   | PLAN              | DAYS | DEV | STATUS');
    console.log('----------------------+-------------------+------+-----+----------------');
    for (const r of rows) {
      const status = r.revoked
        ? 'REVOKED'
        : r.redeemed_by_user_id
          ? 'REDEEMED'
          : 'AVAILABLE';
      console.log(
        `${r.masked_key.padEnd(21)} | ${r.plan_name.slice(0, 17).padEnd(17)} | ${String(r.duration_days).padStart(4)} | ${String(r.max_devices).padStart(3)} | ${status}`,
      );
    }
    console.log('');
  }
} else if (command === 'revoke') {
  const key = String(args.key || '').trim().toUpperCase();
  if (!key) {
    console.error('Usage: npm run license:revoke -- --key=NRPD-XXXX-XXXX-XXXX');
    process.exit(1);
  }
  const info = db.prepare('UPDATE license_keys SET revoked = 1 WHERE key_hash = ?').run(sha256Hex(key));
  if (info.changes === 0) {
    console.log('No matching key found.');
  } else {
    console.log(`Revoked key ${maskLicenseKey(key)}.`);
  }
} else {
  console.log('Commands: generate, list, revoke');
  process.exit(1);
}
