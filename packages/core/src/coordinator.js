export class ScanCoordinator {
  constructor({ links, mode = 'once', cursor = 0, allowedStoreIds = [] }) {
    if (!['once', 'continuous'].includes(mode)) throw new Error('mode must be once or continuous');
    this.links = links.filter((x) => x.enabled && allowedStoreIds.includes(x.storeId));
    this.mode = mode; this.cursor = cursor; this.state = 'idle'; this.current = null;
  }
  next() {
    if (this.state === 'running') return { status: 'BLOCKED', reason: 'CURRENT_LINK_NOT_FINISHED' };
    if (!this.links.length) return { status: 'DONE', reason: 'NO_ELIGIBLE_LINKS' };
    if (this.cursor >= this.links.length) {
      if (this.mode === 'once') { this.state = 'completed'; return { status: 'DONE', reason: 'ONCE_CYCLE_COMPLETE' }; }
      this.cursor = 0;
    }
    this.current = this.links[this.cursor]; this.state = 'running';
    return { status: 'STARTED', cursor: this.cursor, link: this.current };
  }
  finish({ success, durable = true, reason = null } = {}) {
    if (this.state !== 'running' || !this.current) return { status: 'ERROR', reason: 'NO_ACTIVE_LINK' };
    if (!durable) return { status: 'BLOCKED', reason: 'CURRENT_LINK_NOT_DURABLE' };
    const finished = this.current; this.current = null; this.state = success ? 'idle' : 'paused';
    if (success) this.cursor += 1;
    return { status: success ? 'FINISHED' : 'PAUSED', link: finished, cursor: this.cursor, reason };
  }
  snapshot() { return { mode: this.mode, cursor: this.cursor, state: this.state, currentLinkId: this.current?.id ?? null }; }
}
