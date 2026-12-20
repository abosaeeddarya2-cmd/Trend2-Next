import test from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { verifyTelegramInitData } from '../src/auth.js';

async function hmac(keyBytes, message) {
  const key = await crypto.subtle.importKey('raw', keyBytes, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return new Uint8Array(await crypto.subtle.sign('HMAC', key, new TextEncoder().encode(message)));
}
const hex = (bytes) => [...bytes].map((x) => x.toString(16).padStart(2, '0')).join('');
async function makeInitData(token, user, now) {
  const values = new URLSearchParams({ auth_date: String(now), query_id: 'AAEAAAE', user: JSON.stringify(user) });
  const check = [...values.entries()].sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0).map(([k, v]) => `${k}=${v}`).join('\n');
  const secret = await hmac(new TextEncoder().encode('WebAppData'), token);
  values.set('hash', hex(await hmac(secret, check)));
  return values.toString();
}

test('Telegram initData verifies the documented WebAppData HMAC and owner allowlist', async () => {
  const now = 1_800_000_000;
  const token = '123456:ABC-test-token';
  const initData = await makeInitData(token, { id: 101, first_name: 'Owner' }, now);
  const knownSecret = createHmac('sha256', 'WebAppData').update(token).digest('hex');
  assert.equal(knownSecret, '6b652628ca06d523f015cdfa7f0bdb9283cf96dbaad101ab2c1b819b3538c144');
  const result = await verifyTelegramInitData(initData, token, '101,202', now);
  assert.equal(result.ok, true);
  assert.equal(result.userId, '101');
});

test('Telegram initData rejects signature tampering, expired timestamps and non-owners', async () => {
  const now = 1_800_000_000;
  const token = '123456:ABC-test-token';
  const valid = await makeInitData(token, { id: 101 }, now);
  const tampered = valid.replace('query_id=AAEAAAE', 'query_id=changed');
  assert.equal((await verifyTelegramInitData(tampered, token, '101', now)).reason, 'SIGNATURE_INVALID');
  const old = await makeInitData(token, { id: 101 }, now - 86_401);
  assert.equal((await verifyTelegramInitData(old, token, '101', now)).reason, 'AUTH_DATE_INVALID_OR_EXPIRED');
  assert.equal((await verifyTelegramInitData(valid, token, '202', now)).reason, 'USER_NOT_ALLOWED');
});
