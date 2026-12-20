const encoder = new TextEncoder();
const MAX_AUTH_AGE_SECONDS = 24 * 60 * 60;

async function hmacSha256(keyBytes, message) {
  const key = await crypto.subtle.importKey('raw', keyBytes, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return new Uint8Array(await crypto.subtle.sign('HMAC', key, encoder.encode(message)));
}
function hex(bytes) { return [...bytes].map((b) => b.toString(16).padStart(2, '0')).join(''); }
function safeEqualHex(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export async function verifyTelegramInitData(initData, botToken, ownerIds, nowSeconds = Math.floor(Date.now() / 1000)) {
  if (!initData || !botToken) return { ok: false, reason: 'MISSING_AUTH_DATA' };
  const params = new URLSearchParams(initData);
  const receivedHash = params.get('hash');
  if (!receivedHash) return { ok: false, reason: 'HASH_MISSING' };
  const authDate = Number(params.get('auth_date'));
  if (!Number.isInteger(authDate) || authDate > nowSeconds + 60 || nowSeconds - authDate > MAX_AUTH_AGE_SECONDS) return { ok: false, reason: 'AUTH_DATE_INVALID_OR_EXPIRED' };
  const dataCheckString = [...params.entries()]
    .filter(([key]) => key !== 'hash')
    .sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))
    .map(([key, value]) => `${key}=${value}`)
    .join('\n');
  // Telegram Mini Apps: HMAC key is the literal WebAppData; message is the bot token.
  const secretKey = await hmacSha256(encoder.encode('WebAppData'), botToken);
  const expectedHash = hex(await hmacSha256(secretKey, dataCheckString));
  if (!safeEqualHex(expectedHash, receivedHash.toLowerCase())) return { ok: false, reason: 'SIGNATURE_INVALID' };
  let user;
  try { user = JSON.parse(params.get('user') ?? 'null'); } catch { return { ok: false, reason: 'USER_INVALID' }; }
  const userId = user?.id == null ? '' : String(user.id);
  const allowed = new Set(String(ownerIds ?? '').split(',').map((x) => x.trim()).filter(Boolean));
  if (!userId || !allowed.has(userId)) return { ok: false, reason: 'USER_NOT_ALLOWED' };
  return { ok: true, userId, user, authDate };
}
