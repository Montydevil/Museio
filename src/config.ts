import crypto from 'node:crypto';

const secret = process.env.SECRET_KEY ?? '';
if (!secret) console.warn('SECRET_KEY not set: using a random key, manifest URLs will break on restart');

export const config = {
  port: Number(process.env.PORT ?? 3000),
  baseUrl: (process.env.BASE_URL ?? '').replace(/\/$/, ''),
  secretKey: secret || crypto.randomBytes(32).toString('hex'),
  mbContact: process.env.MB_CONTACT ?? 'unknown@example.com',
};
