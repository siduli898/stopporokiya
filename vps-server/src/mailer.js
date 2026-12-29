import nodemailer from 'nodemailer';
import { config } from './config.js';

let cachedTransporter = null;

export function isSmtpConfigured() {
  return Boolean(config.smtp.host && config.smtp.user && config.smtp.pass);
}

function getTransporter() {
  if (cachedTransporter) return cachedTransporter;
  cachedTransporter = nodemailer.createTransport({
    host: config.smtp.host,
    port: config.smtp.port,
    secure: config.smtp.secure,
    requireTLS: !config.smtp.secure,
    auth: {
      user: config.smtp.user,
      pass: config.smtp.pass,
    },
    tls: {
      minVersion: 'TLSv1.2',
    },
    connectionTimeout: 10_000,
    greetingTimeout: 10_000,
    socketTimeout: 15_000,
  });
  return cachedTransporter;
}

export async function sendOtpEmail({ to, name, code, purpose, ttlMinutes, logger }) {
  const isReset = purpose === 'reset_password';
  const subject = isReset
    ? 'Astha Nest — Your password reset code'
    : 'Astha Nest — Verify your email address';
  const heading = isReset ? 'Reset your password' : 'Verify your email';
  const bodyLine = isReset
    ? 'Use the 6-digit code below inside Astha Nest to set a new password.'
    : 'Use the 6-digit code below inside Astha Nest to verify your email and unlock your account.';

  if (!isSmtpConfigured()) {
    if (logger) {
      logger.warn(
        { to, purpose, hint: 'Set SMTP_HOST, SMTP_USER, SMTP_PASS in .env or use npm run user:reset-code / user:verify-email' },
        'SMTP not configured; email OTP could not be dispatched automatically.',
      );
    }
    return { sent: false, reason: 'smtp_unconfigured' };
  }

  const text = `Hi ${name || 'there'},\n\n${bodyLine}\n\nCode: ${code}\n\nThis code expires in ${ttlMinutes} minutes. If you did not request this, you can safely ignore this email.\n\n— Astha Nest`;
  const html = `
    <div style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; background:#F3F5F8; padding:24px;">
      <div style="max-width:460px; margin:0 auto; background:#FFFFFF; border-radius:18px; padding:28px; border:1px solid #D8E0E9;">
        <h2 style="margin:0 0 8px; color:#1B2733; font-size:20px;">${heading}</h2>
        <p style="margin:0 0 20px; color:#586777; font-size:14px; line-height:1.5;">${bodyLine}</p>
        <div style="background:#E3EBF3; color:#192B3D; border-radius:12px; padding:16px; text-align:center; font-size:28px; font-weight:700; letter-spacing:8px;">
          ${code}
        </div>
        <p style="margin:18px 0 0; color:#586777; font-size:12px;">Expires in ${ttlMinutes} minutes. If you did not request this, you can ignore this email.</p>
      </div>
    </div>
  `;

  try {
    await getTransporter().sendMail({
      from: config.smtp.from,
      to,
      subject,
      text,
      html,
    });
    return { sent: true };
  } catch (err) {
    if (logger) logger.error({ err, to, purpose }, 'Failed to send OTP email');
    return { sent: false, reason: 'smtp_error' };
  }
}
