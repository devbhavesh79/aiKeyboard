import { createHash, timingSafeEqual } from 'crypto';
import type { NextFunction, Request, Response } from 'express';

const MIN_LENGTH = 8;
const hash = (s: string) => createHash('sha256').update(s).digest();

/**
 * Protects the AI quota when the server is on the internet.
 * - ACCESS_CODE set: every request must carry it in the X-Access-Code header (percent-encoded).
 * - On a public host without a good code: refuse everything, so it can never be left open by accident.
 * - At home without a code: open, as before.
 */
export function accessGuard(req: Request, res: Response, next: NextFunction) {
  const code = (process.env.ACCESS_CODE || '').trim();
  const isPublicHost = Boolean(process.env.RENDER || process.env.PUBLIC_SERVER);
  const refuse = (status: number, errorCode: string, message: string) => res.status(status).json({ success: false, error: { code: errorCode, message } });

  if (!code && !isPublicHost) return next();
  if (code.length < MIN_LENGTH) {
    return refuse(503, 'ACCESS_CODE_NOT_SET', `The server is locked. Set ACCESS_CODE (at least ${MIN_LENGTH} characters) in its environment settings.`);
  }
  let given = String(req.headers['x-access-code'] || '').trim();
  try { given = decodeURIComponent(given); } catch { /* not encoded */ }
  if (timingSafeEqual(hash(given), hash(code))) return next();
  return refuse(401, 'WRONG_ACCESS_CODE', given ? 'The access code is wrong.' : 'This server needs an access code.');
}
