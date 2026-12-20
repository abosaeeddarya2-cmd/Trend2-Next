/** Deterministic lease model. Production uses the same ownership/fencing contract in D1. */
export class ScanLeaseRegistry {
  #leases = new Map();
  acquire({ storeId, linkId, ownerId, now = Date.now(), ttlMs = 30_000 }) {
    if (![storeId, linkId, ownerId].every((value) => typeof value === 'string' && value.length > 0)) throw new Error('LEASE_KEYS_REQUIRED');
    if (!Number.isInteger(ttlMs) || ttlMs < 5_000 || ttlMs > 10 * 60_000) throw new Error('LEASE_TTL_INVALID');
    const key = `${storeId}\u0000${linkId}`;
    const current = this.#leases.get(key);
    if (current && current.expiresAt > now && current.ownerId !== ownerId) return { ok: false, error: 'LEASE_HELD', expiresAt: current.expiresAt };
    const generation = current ? (current.ownerId === ownerId && current.expiresAt > now ? current.fencingToken : current.fencingToken + 1) : 1;
    const lease = { storeId, linkId, ownerId, fencingToken: generation, expiresAt: now + ttlMs, updatedAt: now };
    this.#leases.set(key, lease);
    return { ok: true, lease: structuredClone(lease) };
  }
  renew({ storeId, linkId, ownerId, fencingToken, now = Date.now(), ttlMs = 30_000 }) {
    const key = `${storeId}\u0000${linkId}`;
    const current = this.#leases.get(key);
    if (!current || current.ownerId !== ownerId || current.fencingToken !== fencingToken || current.expiresAt <= now) return { ok: false, error: 'LEASE_LOST' };
    if (!Number.isInteger(ttlMs) || ttlMs < 5_000 || ttlMs > 10 * 60_000) return { ok: false, error: 'LEASE_TTL_INVALID' };
    current.expiresAt = now + ttlMs; current.updatedAt = now;
    return { ok: true, lease: structuredClone(current) };
  }
  release({ storeId, linkId, ownerId, fencingToken }) {
    const key = `${storeId}\u0000${linkId}`;
    const current = this.#leases.get(key);
    if (!current || current.ownerId !== ownerId || current.fencingToken !== fencingToken) return { ok: false, error: 'LEASE_LOST' };
    this.#leases.delete(key);
    return { ok: true };
  }
  isCurrent({ storeId, linkId, ownerId, fencingToken, now = Date.now() }) {
    const current = this.#leases.get(`${storeId}\u0000${linkId}`);
    return Boolean(current && current.ownerId === ownerId && current.fencingToken === fencingToken && current.expiresAt > now);
  }
}
