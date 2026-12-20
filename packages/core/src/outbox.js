const TRANSITIONS = Object.freeze({
  pending: new Set(['claimed', 'cancelled']),
  claimed: new Set(['sent', 'retry', 'uncertain', 'dead_letter']),
  retry: new Set(['claimed', 'cancelled', 'dead_letter']),
  uncertain: new Set(['sent', 'dead_letter']),
  sent: new Set(), dead_letter: new Set(), cancelled: new Set(),
});

export class DurableOutboxModel {
  #records = new Map();
  enqueue({ idempotencyKey, payload, now = Date.now() }) {
    if (typeof idempotencyKey !== 'string' || !idempotencyKey) throw new Error('idempotencyKey required');
    const existing = [...this.#records.values()].find((r) => r.idempotencyKey === idempotencyKey);
    if (existing) return { created: false, record: structuredClone(existing) };
    const id = `evt_${this.#records.size + 1}`;
    const record = { id, idempotencyKey, payload: structuredClone(payload), state: 'pending', attempts: 0, createdAt: now, updatedAt: now, lease: null };
    this.#records.set(id, record);
    return { created: true, record: structuredClone(record) };
  }
  claimBatch(limit, leaseId, now = Date.now(), leaseMs = 30_000) {
    if (!Number.isInteger(limit) || limit < 1 || limit > 100 || !leaseId) throw new Error('invalid claim arguments');
    const eligible = [...this.#records.values()].filter((r) => ['pending', 'retry'].includes(r.state));
    const batch = eligible.slice(0, limit);
    for (const record of batch) {
      record.state = 'claimed'; record.attempts += 1; record.updatedAt = now;
      record.lease = { id: leaseId, expiresAt: now + leaseMs };
    }
    return batch.map((r) => structuredClone(r));
  }
  transition(id, nextState, { leaseId, now = Date.now(), receipt = null, error = null } = {}) {
    const record = this.#records.get(id);
    if (!record) return { ok: false, error: 'NOT_FOUND' };
    if (!TRANSITIONS[record.state]?.has(nextState)) return { ok: false, error: 'INVALID_TRANSITION', state: record.state, nextState };
    if (record.state === 'claimed' && record.lease?.id !== leaseId) return { ok: false, error: 'LEASE_MISMATCH' };
    if (record.state === 'claimed' && record.lease?.expiresAt < now) return { ok: false, error: 'LEASE_EXPIRED' };
    if (nextState === 'sent' && !receipt) return { ok: false, error: 'RECEIPT_REQUIRED' };
    if (nextState === 'uncertain' && !error) return { ok: false, error: 'UNCERTAINTY_REASON_REQUIRED' };
    record.state = nextState; record.updatedAt = now; record.lease = null;
    if (receipt) record.receipt = receipt;
    if (error) record.lastError = error;
    return { ok: true, record: structuredClone(record) };
  }
  manualRetry(id, now = Date.now()) {
    const record = this.#records.get(id);
    if (!record) return { ok: false, error: 'NOT_FOUND' };
    if (!['dead_letter', 'retry'].includes(record.state)) return { ok: false, error: 'MANUAL_RETRY_NOT_ALLOWED', state: record.state };
    record.state = 'retry'; record.updatedAt = now;
    return { ok: true, record: structuredClone(record) };
  }
  list() { return [...this.#records.values()].map((r) => structuredClone(r)); }
}
