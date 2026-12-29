import 'dotenv/config';
import crypto from 'node:crypto';
import path from 'node:path';

function requireSecret(envName) {
  const val = (process.env[envName] || '').trim();
  if (val.length >= 16) return val;
  if (process.env.NODE_ENV === 'production') {
    console.warn(`[config] WARNING: ${envName} not set or too short (<16 chars). Using ephemeral process secret — set ${envName} in .env for persistent sessions.`);
  }
  return crypto.randomBytes(32).toString('hex');
}

export const config = {
  port: Number(process.env.PORT || 3000),
  host: process.env.HOST || '127.0.0.1',
  nodeEnv: process.env.NODE_ENV || 'development',
  publicDomain: (process.env.PUBLIC_DOMAIN || '141.229.76.79.nip.io').trim(),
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
  minPasswordLength: Math.max(8, Number(process.env.MIN_PASSWORD_LENGTH || 8)),
  emailOtpTtlMinutes: Math.max(5, Number(process.env.EMAIL_OTP_TTL_MINUTES || 15)),
  requireEmailVerification: (process.env.REQUIRE_EMAIL_VERIFICATION || 'true').toLowerCase() !== 'false',
  updateAllowedHosts: (process.env.UPDATE_ALLOWED_HOSTS || process.env.PUBLIC_DOMAIN || '141.229.76.79.nip.io')
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean),
  smtp: (() => {
    const port = Number(process.env.SMTP_PORT || 587);
    const secureEnv = (process.env.SMTP_SECURE || '').trim().toLowerCase();
    const secure = secureEnv ? secureEnv === 'true' : port === 465;
    const host = (process.env.SMTP_HOST || '').trim();
    const user = (process.env.SMTP_USER || '').trim();
    const rawPass = (process.env.SMTP_PASS || '').trim();
    const pass = host.toLowerCase() === 'smtp.gmail.com' ? rawPass.replace(/\s+/g, '') : rawPass;
    return {
      host,
      port,
      secure,
      user,
      pass,
      from: (process.env.SMTP_FROM || user || 'no-reply@astha.app').trim(),
    };
  })(),
  fcmServiceAccountPath: (process.env.FCM_SERVICE_ACCOUNT_PATH || '').trim(),
  birdProvisioningApkUrl: (process.env.BIRD_PROVISIONING_APK_URL || '').trim(),
  birdProvisioningSha256Checksum: (process.env.BIRD_PROVISIONING_SHA256_CHECKSUM || '').trim(),
  requireDeviceOwnerPairing: (process.env.REQUIRE_DEVICE_OWNER_PAIRING || 'false').toLowerCase() === 'true',
};
