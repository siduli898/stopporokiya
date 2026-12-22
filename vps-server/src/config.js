import 'dotenv/config';
import crypto from 'node:crypto';
import path from 'node:path';

function requireSecret(envName) {
  const val = (process.env[envName] || '').trim();
  if (val.length >= 16) return val;
  if (process.env.NODE_ENV === 'production') {
    console.warn(`[config] ${envName} not set or too short; using ephemeral random secret for this process.`);
  }
  return crypto.randomBytes(32).toString('hex');
}

export const config = {
  port: Number(process.env.PORT || 3000),
  host: process.env.HOST || '127.0.0.1',
  nodeEnv: process.env.NODE_ENV || 'development',
  publicDomain: (process.env.PUBLIC_DOMAIN || 'ivps72.allserverdns.com').trim(),
  publicIp: (process.env.PUBLIC_IP || '141.229.76.79').trim(),
  databasePath: path.resolve(process.env.DATABASE_PATH || './data/nirapod.db'),
  jwtSecret: requireSecret('JWT_SECRET'),
  refreshSecret: requireSecret('REFRESH_SECRET'),
  turnSecret: requireSecret('TURN_SECRET'),
  corsAllowedOrigins: (process.env.CORS_ALLOWED_ORIGINS || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean),
  accessTokenTtlSec: Number(process.env.ACCESS_TOKEN_TTL_SEC || 3600),
  refreshTokenTtlDays: Number(process.env.REFRESH_TOKEN_TTL_DAYS || 30),
  trialDurationHours: Number(process.env.TRIAL_DURATION_HOURS || 72),
  trialMaxDevices: Number(process.env.TRIAL_MAX_DEVICES || 2),
  locationRetentionDays: Number(process.env.LOCATION_RETENTION_DAYS || 14),
};
