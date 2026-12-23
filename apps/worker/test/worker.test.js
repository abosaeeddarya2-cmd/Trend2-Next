import test from 'node:test';
import assert from 'node:assert/strict';
import { createHandler, processDeliveryMessage, enqueueQualifiedAlert } from '../src/index.js';
import { StoreProfileRepository } from '../../../packages/core/src/settings.js';
import { BUILTIN_STORES } from '../../../packages/core/src/catalog.js';
import { advanceAlertCycle, createSentAlertCycle } from '../../../packages/core/src/alert-cycles.js';
import { D1StoreRepository } from '../src/repository.js';

class FakeRepository extends StoreProfileRepository {
  constructor() { super(BUILTIN_STORES); this.links = new Map(); this.pairCodes = new Map(); this.devices = new Map(); this.telegramUpdates = new Map(); this.outbox = new Map(); this.linkCursors = new Map(); this.deviceCommands = new Map(); this.deviceScanStatuses = new Map(); this.backgroundCommands = new Map(); this.backgroundStatuses = new Map(); this.backgroundCommandSequence = 0; }
  async createTemporaryBackupDownload(owner, fileName, content) {
    const downloadId = '12345678-1234-4234-8234-123456789012'; const token = 'a'.repeat(64);
    this.backupDownloads ??= new Map(); this.backupDownloads.set(downloadId, { owner, fileName, content, token });
    return { ok: true, downloadId, token, fileName, expiresAt: new Date(Date.now() + 600000).toISOString() };
  }
  async getTemporaryBackupDownload(id, token) {
    const item = this.backupDownloads?.get(id);
    return item && item.token === token ? { fileName: item.fileName, content: item.content } : null;
  }
  async getDeviceLinkCursor(deviceId, storeId) {
    const links=(this.links.get(storeId)??[]).filter(x=>x.enabled);
    const c=this.linkCursors.get(deviceId+'|'+storeId);
    const i=c?links.findIndex(x=>x.linkId===c.lastLinkId):-1;
    return {ok:true,storeId,position:i<0?0:i+1,total:links.length,cycleCount:c?.cycleCount??0};
  }
  async advanceDeviceLinkCursor(deviceId, storeId, currentUrl = null) {
    const links=(this.links.get(storeId)??[]).filter(x=>x.enabled);
    if(!this.get(storeId)) return {ok:false,error:'STORE_NOT_FOUND'};
    if(!links.length) return {ok:false,error:'NO_ENABLED_LINKS'};
    const key=deviceId+'|'+storeId,c=this.linkCursors.get(key);
    const searchKey=(value)=>{
      try { const url=new URL(value); const query=[...url.searchParams.entries()]
        .filter(([k])=>!['pi','page','pageno','utm_source','utm_medium','utm_campaign'].includes(k.toLowerCase()))
        .sort(([ak,av],[bk,bv])=>ak.localeCompare(bk)||av.localeCompare(bv)).map(([k,v])=>k+'='+v).join('&');
        return url.origin.toLowerCase()+url.pathname+'?'+query;
      } catch { return ''; }
    };
    const fromPage=typeof currentUrl==='string'?links.findIndex(x=>searchKey(x.url)===searchKey(currentUrl)&&searchKey(currentUrl)!==''):-1;
    const saved=c?links.findIndex(x=>x.linkId===c.lastLinkId):-1;
    const i=fromPage>=0?fromPage:saved,n=i<0?0:(i+1)%links.length,wrapped=i>=0&&n===0;
    const cycleCount=(c?.cycleCount??0)+(wrapped?1:0),link=links[n];
    this.linkCursors.set(key,{lastLinkId:link.linkId,cycleCount});
    return {ok:true,storeId,linkId:link.linkId,url:link.url,label:link.label,position:n+1,total:links.length,cycleCount,wrapped};
  }
  async enqueueDeviceScanCommand(owner, action, storeId='trendyol') {
    if(!['scan_start','scan_pause','scan_resume','scan_stop','link_next'].includes(action)) return {ok:false,error:'DEVICE_COMMAND_ACTION_INVALID'};
    const store=this.get(storeId);
    if(!store) return {ok:false,error:'STORE_NOT_FOUND'};
    if(action!=='link_next' && storeId!=='trendyol') return {ok:false,error:'ANDROID_SCANNER_TRENDYOL_ONLY'};
    if(action==='scan_start' && store.settings?.enabled!==true) return {ok:false,error:'STORE_MONITOR_DISABLED'};
    if(action==='link_next' && !(this.links.get(storeId)??[]).some(x=>x.enabled)) return {ok:false,error:'NO_ENABLED_LINKS'};
    const device=[...this.devices.values()].find(x=>x.ownerTelegramId===String(owner)&&x.status==='active');
    if(!device) return {ok:false,error:'DEVICE_NOT_ONLINE'};
    if([...this.deviceCommands.values()].some(x=>x.deviceId===device.deviceId&&['pending','claimed'].includes(x.status))) return {ok:false,error:'DEVICE_COMMAND_PENDING'};
    const command={commandId:'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',deviceId:device.deviceId,storeId,action,status:'pending',expiresAt:new Date(Date.now()+90000).toISOString()};
    this.deviceCommands.set(command.commandId,command);
    return {ok:true,count:1,commands:[command]};
  }
  async claimDeviceScanCommand(deviceId) {
    const c=[...this.deviceCommands.values()].find(x=>x.deviceId===deviceId&&x.status==='pending');
    if(!c)return null;c.status='claimed';return {command_id:c.commandId,store_id:c.storeId,action:c.action,expires_at:c.expiresAt};
  }
  async acknowledgeDeviceScanCommand(deviceId,id,status,details={}) {
    const c=this.deviceCommands.get(id);
    if(!c||c.deviceId!==deviceId||!['claimed','accepted'].includes(c.status))return {ok:false,error:'DEVICE_COMMAND_NOT_CLAIMED_OR_EXPIRED'};
    if(!['accepted','completed','rejected','failed'].includes(status))return {ok:false,error:'DEVICE_COMMAND_STATUS_INVALID'};
    c.status=status;c.details=details;return {ok:true,command:c};
  }
  async updateDeviceScanStatus(deviceId,owner,input) {
    if(input.storeId!=='trendyol'||!['idle','starting','running','paused','completed','stopped','rejected','failed'].includes(input.state))return {ok:false,error:'DEVICE_SCAN_STATUS_INVALID'};
    for (const key of ['scanned','stored','qualified','steps']) {
      const value=Number(input[key]??0);
      if(!Number.isSafeInteger(value)||value<0||value>100000)return {ok:false,error:'DEVICE_SCAN_METRIC_INVALID',field:key};
    }
    const diagnostics = input.diagnostics ?? {};
    for (const key of ['extracted','serverStored','cardNotFound','priceNotFound','otherRejected','discountUnknown','duplicateAnchors','uploadFailed']) {
      const value = Number(diagnostics[key] ?? 0);
      if (!Number.isSafeInteger(value) || value < 0 || value > 100000) return { ok:false,error:'DEVICE_SCAN_DIAGNOSTIC_INVALID',field:key };
    }
    if(input.pageUrl) {
      try { const url=new URL(input.pageUrl); if(url.protocol!=='https:'||!['www.trendyol.com','trendyol.com'].includes(url.hostname.toLowerCase())) return {ok:false,error:'DEVICE_SCAN_PAGE_INVALID'}; }
      catch { return {ok:false,error:'DEVICE_SCAN_PAGE_INVALID'}; }
    }
    const row={device_id:deviceId,device_name:this.devices.get(deviceId)?.deviceName??'Android',owner_telegram_id:String(owner),...input,updated_at:new Date().toISOString()};
    this.deviceScanStatuses.set(deviceId,row);return {ok:true};
  }
  async listDeviceScanStatuses(owner) { return [...this.deviceScanStatuses.values()].filter(x=>x.owner_telegram_id===String(owner)); }
  async enqueueDeviceBackgroundCommand(owner, action, intervalMinutes = null) {
    if (!['enable','disable','run_now','set_interval'].includes(action)) return { ok:false,error:'BACKGROUND_COMMAND_INVALID' };
    if (action === 'set_interval' && ![15,30,60].includes(Number(intervalMinutes))) return { ok:false,error:'BACKGROUND_INTERVAL_INVALID' };
    const device = [...this.devices.values()].find(x => x.ownerTelegramId === String(owner) && x.status !== 'revoked');
    if (!device) return { ok:false,error:'DEVICE_NOT_PAIRED' };
    const pending = [...this.backgroundCommands.values()].filter(x => x.deviceId === device.deviceId && ['pending','claimed'].includes(x.status) && Date.parse(x.expiresAt) > Date.now()).length;
    if (pending >= 20) return { ok:false,error:'BACKGROUND_COMMAND_BACKLOG_FULL' };
    const commandId = 'cccccccc-cccc-4ccc-8ccc-' + String(++this.backgroundCommandSequence).padStart(12,'0');
    const expiresAt = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000).toISOString();
    const command = { commandId,deviceId:device.deviceId,ownerTelegramId:String(owner),deviceName:device.deviceName,
      action,intervalMinutes:action === 'set_interval' ? Number(intervalMinutes) : null,status:'pending',expiresAt };
    this.backgroundCommands.set(commandId,command);
    return { ok:true,commandId,deviceId:device.deviceId,deviceName:device.deviceName,expiresAt };
  }
  async claimDeviceBackgroundCommand(deviceId) {
    const command = [...this.backgroundCommands.values()].find(x => x.deviceId === deviceId && x.status === 'pending' && Date.parse(x.expiresAt) > Date.now());
    if (!command) return null;
    command.status = 'claimed'; command.claimedAt = new Date().toISOString();
    return { command_id:command.commandId,action:command.action,interval_minutes:command.intervalMinutes,expires_at:command.expiresAt };
  }
  async acknowledgeDeviceBackgroundCommand(deviceId, commandId, status, details = {}) {
    if (!['completed','rejected','failed'].includes(status)) return { ok:false,error:'BACKGROUND_COMMAND_STATUS_INVALID' };
    const command = this.backgroundCommands.get(commandId);
    if (!command || command.deviceId !== deviceId || command.status !== 'claimed') return { ok:false,error:'BACKGROUND_COMMAND_NOT_CLAIMED_OR_EXPIRED' };
    command.status=status; command.finishedAt=new Date().toISOString(); command.details=details;
    return { ok:true,command };
  }
  async updateDeviceBackgroundStatus(deviceId, owner, input) {
    if (!['disabled','scheduled','waiting_for_approved_source','running','completed','failed'].includes(input?.state)) return { ok:false,error:'BACKGROUND_STATE_INVALID' };
    if (![15,30,60].includes(Number(input?.intervalMinutes ?? 30))) return { ok:false,error:'BACKGROUND_INTERVAL_INVALID' };
    const device=this.devices.get(deviceId);
    if (!device || device.ownerTelegramId !== String(owner)) return { ok:false,error:'DEVICE_NOT_FOUND' };
    const row={device_id:deviceId,device_name:device.deviceName,owner_telegram_id:String(owner),background_enabled:input.enabled===true?1:0,
      background_interval_minutes:Number(input.intervalMinutes??30),background_state:input.state,
      background_last_error:input.lastError??null,last_seen_at:new Date().toISOString()};
    this.backgroundStatuses.set(deviceId,row);
    return { ok:true,status:row };
  }
  async listDeviceBackgroundStatuses(owner) { return [...this.backgroundStatuses.values()].filter(x=>x.owner_telegram_id===String(owner)); }
  async createBackupSnapshot(actorId) { return { format: 'trend2-next-backup', schemaVersion: 1, createdAt: new Date().toISOString(), owner: String(actorId), stores: [], links: [], listings: [], observations: [], events: [], excluded: ['device tokens','delivery outbox'] }; }
  async restoreBackupSnapshot(snapshot) {
    if (!snapshot || snapshot.format !== 'trend2-next-backup' || snapshot.schemaVersion !== 1) return { ok: false, error: 'BACKUP_FORMAT_OR_LIMIT_INVALID' };
    return { ok: true, restored: { stores: snapshot.stores?.length ?? 0, links: snapshot.links?.length ?? 0, listings: snapshot.listings?.length ?? 0, observations: snapshot.observations?.length ?? 0 }, scanningEnabled: false };
  }
  async dashboardSummary() { return { stores: 5, scanReadyStores: 0, links: 2, enabledLinks: 1, listings: 0, observations: 0, confirmedObservations: 0, outbox: {}, events: 0, scannerConfigured: false, androidVisiblePageScanner: true, scannerStatus: 'ANDROID_VISIBLE_PAGE_ONLY', generatedAt: new Date().toISOString() }; }
  async listListings({ storeId = null } = {}) { return storeId ? [] : []; }
  async getPriceHistoryForListings(listingKeys, sinceIso) {
    const since = Date.parse(sinceIso);
    return (this.priceHistory ?? []).filter((item) => listingKeys.includes(item.listingKey) && item.observedAt >= since).map((item) => structuredClone(item));
  }
    async persistScannedObservations(rows) { this.scannedRows = [...(this.scannedRows ?? []), ...structuredClone(rows)]; return { ok: true, listings: rows.length, observationsInserted: rows.length }; }
  async reserveVisibleScanBatch({ sessionId, batchId, deviceId, storeId, pageUrl, productCount, payloadHash, createdAt }) {
    this.scanSessions ??= new Map(); this.scanBatchIds ??= new Map();
    const batchKey = sessionId + '|' + batchId;
    if (this.scanBatchIds.has(batchKey)) {
      const existing = this.scanBatchIds.get(batchKey);
      if (existing.deviceId !== deviceId || existing.storeId !== storeId || existing.pageUrl !== pageUrl || existing.productCount !== productCount || existing.payloadHash !== payloadHash) return { ok: false, error: 'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT' };
      return existing.state === 'completed' ? { ok: true, duplicate: true } : { ok: true, duplicate: false, retry: true };
    }
    const current = this.scanSessions.get(sessionId) ?? { deviceId, storeId, pageUrl, productCount: 0, batchCount: 0, startedAt: Date.parse(createdAt) };
    if (current.deviceId !== deviceId || current.storeId !== storeId || current.pageUrl !== pageUrl ||
        Date.parse(createdAt) - current.startedAt > 660000) {
      return { ok: false, error: 'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT' };
    }
    current.productCount += productCount; current.batchCount += 1;
    this.scanSessions.set(sessionId, current); this.scanBatchIds.set(batchKey, { deviceId, storeId, pageUrl, productCount, payloadHash, state: 'reserved' });
    return { ok: true, duplicate: false, productCount: current.productCount, batchCount: current.batchCount };
  }
  async markVisibleScanBatchCompleted({ sessionId, batchId, deviceId, payloadHash }) {
    const batch = this.scanBatchIds?.get(sessionId + '|' + batchId);
    if (!batch || batch.deviceId !== deviceId || batch.payloadHash !== payloadHash) return { ok:false, error:'SCAN_BATCH_COMPLETION_CONFLICT' };
    batch.state = 'completed'; return { ok:true };
  }
  async listEvents({ actorId = null } = {}) { return this.events?.filter((event) => actorId == null || event.actorId === String(actorId)) ?? []; }
  async recordEvent(event) { this.events ??= []; this.events.push({ ...event, actorId: event.actorId == null ? null : String(event.actorId) }); return true; }
  async createPairCode(ownerTelegramId) { const code = 'ABCDEFGHJKLMNP'; this.pairCodes.set(code, String(ownerTelegramId)); return { code, expiresAt: new Date(Date.now() + 300000).toISOString() }; }
  async redeemPairCode(code, deviceName) { const owner = this.pairCodes.get(code); if (!owner) return { ok: false, error: 'PAIR_CODE_EXPIRED_OR_INVALID' }; this.pairCodes.delete(code); const token = 'a'.repeat(64); const device = { deviceId: '12345678-1234-1234-1234-123456789012', deviceName, ownerTelegramId: owner }; this.devices.set(device.deviceId, device); return { ok: true, device, token }; }
  async enqueueOutbox({ eventId, idempotencyKey, payload }) {
    if ([...this.outbox.values()].some((x) => x.idempotencyKey === idempotencyKey)) return { ok: true, duplicate: true };
    this.outbox.set(eventId, { state: 'pending', idempotencyKey, payload: structuredClone(payload) }); return { ok: true, duplicate: false };
  }
  async claimOutboxEvent(eventId, workerId) {
    const item = this.outbox.get(eventId);
    if (!item || !['pending', 'retry'].includes(item.state)) return { ok: false, error: 'OUTBOX_NOT_CLAIMABLE' };
    item.state = 'claimed'; item.workerId = workerId;
    return { ok: true, record: { event_id: eventId, payload: structuredClone(item.payload) } };
  }
  async transitionOutbox({ eventId, workerId, nextState, receipt = null, error = null, nextAttemptAt = null }) {
    const item = this.outbox.get(eventId);
    if (!item || item.state !== 'claimed' || item.workerId !== workerId) return { ok: false, error: 'OUTBOX_LEASE_LOST' };
    item.state = nextState; item.receipt = receipt; item.error = error; item.nextAttemptAt = nextAttemptAt;
    return { ok: true };
  }
  async claimTelegramUpdate(updateId, chatId) { if (this.telegramUpdates.has(updateId)) return false; this.telegramUpdates.set(updateId, { status: 'processing', chatId }); return true; }
  async finishTelegramUpdate(updateId, update) { const item = this.telegramUpdates.get(updateId); if (item) Object.assign(item, update); }
  async listDevices(owner) {
    return [...this.devices.values()].filter((d) => d.ownerTelegramId === String(owner)).map((d) => ({
      device_id: d.deviceId, device_name: d.deviceName, status: d.status ?? 'active',
      preferences_revision: d.preferencesRevision ?? 0,
      preferences: { panelExpanded: true, activePanelTab: 'control', panelWidthDp: 320, panelHeightDp: 560, panelUiScalePercent: 85, keepScreenOn: false, desktopMode: false,
        websiteNightMode: false, pageZoomPercent: 100, cardScalePercent: 100, resetPanelPositionAt: 0,
        ...(d.preferences ?? {}) }
    }));
  }
  async getDevicePreferences(id) {
    const d = this.devices.get(id);
    if (!d || (d.status && d.status !== 'active')) return null;
    return { deviceId: id, revision: d.preferencesRevision ?? 0,
      preferences: { panelExpanded: true, activePanelTab: 'control', panelWidthDp: 320, panelHeightDp: 560, panelUiScalePercent: 85, keepScreenOn: false, desktopMode: false,
        websiteNightMode: false, pageZoomPercent: 100, cardScalePercent: 100, resetPanelPositionAt: 0,
        ...(d.preferences ?? {}) }, updatedAt: d.preferencesUpdatedAt ?? null };
  }
  async updateDevicePreferences(id, patch, expectedRevision) {
    const d = this.devices.get(id);
    if (!d || (d.status && d.status !== 'active')) return { ok: false, status: 404, error: 'DEVICE_NOT_FOUND' };
    const current = await this.getDevicePreferences(id);
    if (current.revision !== expectedRevision) return { ok: false, status: 409, error: 'DEVICE_PREFERENCES_CONFLICT', currentRevision: current.revision };
    const prefs = { ...current.preferences, ...patch };
    if (!['control','links','offers','monitor','more','backup','stores'].includes(prefs.activePanelTab) ||
        !Number.isInteger(prefs.panelWidthDp) || prefs.panelWidthDp < 190 || prefs.panelWidthDp > 420 ||
        !Number.isInteger(prefs.panelHeightDp) || prefs.panelHeightDp < 220 || prefs.panelHeightDp > 900 ||
        !Number.isInteger(prefs.panelUiScalePercent) || prefs.panelUiScalePercent < 65 || prefs.panelUiScalePercent > 100 ||
        !Number.isInteger(prefs.pageZoomPercent) || prefs.pageZoomPercent < 50 || prefs.pageZoomPercent > 200 ||
        !Number.isInteger(prefs.cardScalePercent) || prefs.cardScalePercent < 80 || prefs.cardScalePercent > 140 ||
        ['panelExpanded','keepScreenOn','desktopMode','websiteNightMode'].some((key) => typeof prefs[key] !== 'boolean') ||
        !Number.isSafeInteger(prefs.resetPanelPositionAt) || prefs.resetPanelPositionAt < 0) {
      return { ok: false, status: 400, error: 'DEVICE_PREFERENCE_RANGE_INVALID' };
    }
    d.preferences = prefs; d.preferencesRevision = current.revision + 1; d.preferencesUpdatedAt = new Date().toISOString();
    return { ok: true, devicePreferences: await this.getDevicePreferences(id) };
  }
  async getDevicePreferencesForOwner(owner, id) {
    const d = this.devices.get(id);
    return !d || d.ownerTelegramId !== String(owner) ? null : this.getDevicePreferences(id);
  }
  async updateDevicePreferencesForOwner(owner, id, patch, revision) {
    const d = this.devices.get(id);
    if (!d || d.ownerTelegramId !== String(owner)) return { ok: false, status: 404, error: 'DEVICE_NOT_FOUND' };
    return this.updateDevicePreferences(id, patch, revision);
  }
  async revokeDevice(owner, id) { const d = this.devices.get(id); if (!d || d.ownerTelegramId !== String(owner)) return false; this.devices.delete(id); return true; }
  async getLinks(storeId) { return structuredClone(this.links.get(storeId) ?? []); }
  async addLink({ storeId, url, label }) {
    const store = this.get(storeId); if (!store) return { ok: false, error: 'STORE_NOT_FOUND' };
    const parsed = new URL(url);
    if (parsed.protocol !== 'https:' || !store.origins.some((origin) => new URL(origin).hostname === parsed.hostname)) return { ok: false, error: 'URL_STORE_MISMATCH' };
    const list = this.links.get(storeId) ?? [];
    if (list.some((x) => x.url === url)) return { ok: false, error: 'DUPLICATE_LINK' };
    const link = { linkId: `link_${list.length + 1}`, storeId, url, label: label || parsed.pathname, enabled: true, sortOrder: list.length, state: store.readiness };
    this.links.set(storeId, [...list, link]); return { ok: true, link };
  }
  async setLinkEnabled(id, enabled) {
    if (typeof enabled !== 'boolean') return { ok: false, error: 'BOOLEAN_ENABLED_REQUIRED' };
    for (const [storeId, list] of this.links) {
      const item = list.find((x) => x.linkId === id);
      if (item) { item.enabled = enabled; this.links.set(storeId, list); return { ok: true }; }
    }
    return { ok: false, error: 'LINK_NOT_FOUND' };
  }
  async deleteLink(id) {
    for (const [storeId, list] of this.links) {
      const next = list.filter((x) => x.linkId !== id);
      if (next.length !== list.length) { this.links.set(storeId, next); return true; }
    }
    return false;
  }
  async reorderLinks(storeId, ids) {
    const list = this.links.get(storeId) ?? [];
    if (!Array.isArray(ids) || ids.length !== list.length || new Set(ids).size !== ids.length || ids.some((id) => !list.some((x) => x.linkId === id))) return { ok: false, error: 'ORDER_MISMATCH' };
    const ordered = ids.map((id, i) => ({ ...list.find((x) => x.linkId === id), sortOrder: i }));
    this.links.set(storeId, ordered); return { ok: true, links: structuredClone(ordered) };
  }
}

function setup() {
  const repository = new FakeRepository();
  const handler = createHandler({ repository, authorize: async (request) => {
    const auth = request.headers.get('x-test-auth');
    if (auth === 'ok') return { ok: true, userId: '100', actorType: 'owner' };
    if (auth === 'device') return { ok: true, userId: '100', actorType: 'device', deviceId: '12345678-1234-1234-1234-123456789012' };
    return { ok: false, reason: 'TEST_AUTH_REQUIRED' };
  } });
  const call = (path, options = {}) => handler(new Request(`https://worker.example${path}`, { ...options, headers: { 'x-test-auth': 'ok', ...(options.headers ?? {}) } }), {});
  const callDevice = (path, options = {}) => handler(new Request(`https://worker.example${path}`, { ...options, headers: { 'x-test-auth': 'device', ...(options.headers ?? {}) } }), {});
  return { repository, handler, call, callDevice };
}

test('Telegram Mini App owner can queue manual scan control to paired Android device', async () => {
  const {repository,call}=setup();
  const deviceId='12345678-1234-1234-1234-123456789012';
  repository.devices.set(deviceId,{deviceId,deviceName:'Test Android',ownerTelegramId:'100',status:'active'});
  const originalGet=repository.get.bind(repository);
  repository.get=(id)=>{const profile=originalGet(id);if(profile&&id==='trendyol')profile.settings.enabled=true;return profile;};
  const start=await call('/api/v1/device-scan/commands',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({action:'scan_start',storeId:'trendyol'})});
  assert.equal(start.status,202); assert.equal((await start.json()).status,'QUEUED_TO_DEVICE');
  const duplicate=await call('/api/v1/device-scan/commands',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({action:'scan_pause',storeId:'trendyol'})});
  assert.equal(duplicate.status,409);
});

test('Mini App command endpoint blocks unapproved retailer scanning and requires paired device', async () => {
  const {repository,call}=setup();
  const originalGet=repository.get.bind(repository);
  repository.get=(id)=>{const profile=originalGet(id);if(profile&&id==='trendyol')profile.settings.enabled=true;return profile;};
  const unsupported=await call('/api/v1/device-scan/commands',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({action:'scan_start',storeId:'amazon_tr'})});
  assert.equal(unsupported.status,400);
  const noDevice=await call('/api/v1/device-scan/commands',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({action:'scan_start',storeId:'trendyol'})});
  assert.equal(noDevice.status,409);
});

test('device link cursor persists and wraps after the last enabled saved link', async () => {
  const {repository,callDevice}=setup();
  repository.links.set('trendyol',[
    {linkId:'link-1',url:'https://www.trendyol.com/sr?q=one',label:'one',enabled:true},
    {linkId:'link-2',url:'https://www.trendyol.com/sr?q=two',label:'two',enabled:true}
  ]);
  const advance=async(currentUrl)=>callDevice('/api/v1/device/link-cursor/advance',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({storeId:'trendyol',currentUrl})});
  // Match the currently open saved URL while ignoring Trendyol page-number noise, then move on.
  assert.equal((await (await advance('https://www.trendyol.com/sr?q=one&pi=2')).json()).cursor.position,2);
  const wrapped=(await (await advance('https://www.trendyol.com/sr?q=two&pi=1')).json()).cursor;
  assert.equal(wrapped.position,1);assert.equal(wrapped.cycleCount,1);assert.equal(wrapped.wrapped,true);
  assert.equal((await (await callDevice('/api/v1/device/link-cursor?storeId=trendyol')).json()).cursor.cycleCount,1);
});

test('paired device can claim and acknowledge Telegram-directed scan commands', async () => {
  const {repository,callDevice}=setup(),deviceId='12345678-1234-1234-1234-123456789012';
  repository.deviceCommands.set('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',{commandId:'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',deviceId,storeId:'trendyol',action:'scan_pause',status:'pending',expiresAt:new Date(Date.now()+90000).toISOString()});
  const claimed=await callDevice('/api/v1/device/scan/commands');
  assert.equal((await claimed.json()).command.action,'scan_pause');
  const ack=await callDevice('/api/v1/device/scan/commands/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa/ack',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({status:'accepted',details:{visible:true}})});
  assert.equal(ack.status,200);assert.equal(repository.deviceCommands.get('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa').status,'accepted');
});

test('phone background command inbox accepts 15, 30 and 60 minutes and preserves commands for seven days', async () => {
  const { repository, callDevice, call } = setup();
  const deviceId = '12345678-1234-1234-1234-123456789012';
  repository.devices.set(deviceId, { deviceId, deviceName:'Android test', ownerTelegramId:'100', status:'active' });

  for (const minutes of [15,30,60]) {
    const queued = await repository.enqueueDeviceBackgroundCommand('100','set_interval',minutes);
    assert.equal(queued.ok,true);
    const commandResponse = await callDevice('/api/v1/device/background/commands');
    assert.equal(commandResponse.status,200);
    const command = (await commandResponse.json()).command;
    assert.equal(command.action,'set_interval');
    assert.equal(command.interval_minutes,minutes);
    assert.ok(Date.parse(command.expires_at) - Date.now() > 6 * 24 * 60 * 60 * 1000);
    const ack = await callDevice('/api/v1/device/background/commands/' + command.command_id + '/ack', {
      method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({status:'completed',details:{message:'interval saved'}})
    });
    assert.equal(ack.status,200);
  }
  assert.equal((await repository.enqueueDeviceBackgroundCommand('100','set_interval',45)).error,'BACKGROUND_INTERVAL_INVALID');
  assert.equal((await repository.enqueueDeviceBackgroundCommand('999','enable')).error,'DEVICE_NOT_PAIRED');

  const enabled = await repository.enqueueDeviceBackgroundCommand('100','enable');
  assert.equal(enabled.ok,true);
  const status = await callDevice('/api/v1/device/background/status', {
    method:'POST',headers:{'content-type':'application/json'},
    body:JSON.stringify({enabled:false,intervalMinutes:30,state:'waiting_for_approved_source',lastError:'BACKGROUND_SOURCE_NOT_CONFIGURED'})
  });
  assert.equal(status.status,200);
  const ownerStatus = await call('/api/v1/background/status');
  assert.equal(ownerStatus.status,200);
  const row = (await ownerStatus.json()).statuses[0];
  assert.equal(row.background_interval_minutes,30);
  assert.equal(row.background_state,'waiting_for_approved_source');
});

test('Telegram background commands enqueue durable actions without changing visible scan commands', async () => {
  const { handler, repository } = setup();
  const deviceId = '12345678-1234-1234-1234-123456789012';
  repository.devices.set(deviceId,{deviceId,deviceName:'Android test',ownerTelegramId:'100',status:'active'});
  const originalFetch = globalThis.fetch;
  const replies = [];
  globalThis.fetch = async (_url,init) => {
    replies.push(JSON.parse(init.body));
    return new Response(JSON.stringify({ok:true,result:{message_id:300+replies.length}}),{status:200});
  };
  try {
    const sendCommand = async (updateId,text) => handler(new Request('https://worker.example/telegram/webhook',{
      method:'POST',
      headers:{'content-type':'application/json','x-telegram-bot-api-secret-token':'right'},
      body:JSON.stringify({update_id:updateId,message:{from:{id:100},chat:{id:200},text}})
    }),{TELEGRAM_WEBHOOK_SECRET:'right',TELEGRAM_BOT_TOKEN:'123:token',OWNER_TELEGRAM_IDS:'100'});
    assert.equal((await sendCommand(880,'/bg_interval 15')).status,200);
    assert.equal((await sendCommand(881,'/bg_on')).status,200);
    assert.equal(replies.length,2);
    assert.match(replies[0].text,/تم حفظ أمر/);
    assert.match(replies[1].text,/لن يبدأ جمع المنتجات حتى يتوفر مصدر خلفي مسموح به/);
    const pending=[...repository.backgroundCommands.values()].filter(x=>x.status==='pending');
    assert.equal(pending.length,2);
    assert.deepEqual(pending.map(x=>x.action),['set_interval','enable']);
    assert.ok(pending.every(x=>Date.parse(x.expiresAt)-Date.now()>6*24*60*60*1000));
  } finally { globalThis.fetch = originalFetch; }
});

test('device scan status validation rejects negative counters and is owner-readable', async () => {
  const {call,callDevice}=setup();
  const base={storeId:'trendyol',state:'running',scanned:24,stored:14,qualified:3,steps:2,pageUrl:'https://www.trendyol.com/sr',
    diagnostics:{extracted:18,serverStored:12,cardNotFound:2,priceNotFound:3,otherRejected:1,discountUnknown:4,duplicateAnchors:5,uploadFailed:0}};
  assert.equal((await callDevice('/api/v1/device/scan/status',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(base)})).status,200);
  const statusResponse=await call('/api/v1/scan/status');
  const statuses=await statusResponse.json();
  assert.equal(statusResponse.status,200);
  assert.equal(statuses.statuses[0].diagnostics.extracted,18);
  assert.equal(statuses.statuses[0].diagnostics.serverStored,12);
  assert.equal(statuses.statuses[0].diagnostics.priceNotFound,3);
  const invalid=await callDevice('/api/v1/device/scan/status',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({...base,scanned:-1})});
  assert.equal(invalid.status,400);
  const invalidDiagnostic=await callDevice('/api/v1/device/scan/status',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({...base,diagnostics:{...base.diagnostics,uploadFailed:-1}})});
  assert.equal(invalidDiagnostic.status,400);
});

test('health endpoint reports missing database and integrations without hiding diagnostics', async () => {
  const { handler } = setup();
  const response = await handler(new Request('https://worker.example/health'), {});
  const body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.status, 'degraded');
  assert.equal(body.databaseConfigured, false);
  assert.equal(body.telegramConfigured, false);
  assert.equal(body.miniAppConfigured, false);
  assert.equal(body.scannerConfigured, false);
  assert.equal(body.scannerStatus, 'ANDROID_VISIBLE_PAGE_ONLY');
  assert.equal(body.androidVisiblePageScanner, true);
  assert.equal(body.capabilities.androidVisiblePageScanner, true);
  assert.equal(body.capabilities.searchLinks, false);
  assert.equal(body.capabilities.scannerRunner, false);
});

test('health endpoint reports D1, Telegram and Mini App configuration independently', async () => {
  const { handler } = setup();
  const response = await handler(new Request('https://worker.example/health'), {
    DB: {}, TELEGRAM_BOT_TOKEN: '123:token', OWNER_TELEGRAM_IDS: '100',
    MINI_APP_URL: 'https://mini.example/app'
  });
  const body = await response.json();
  assert.equal(body.status, 'ok');
  assert.equal(body.databaseConfigured, true);
  assert.equal(body.telegramConfigured, true);
  assert.equal(body.miniAppConfigured, true);
  assert.equal(body.capabilities.devicePairing, true);
  assert.equal(body.capabilities.imageWorker, false);
});

test('API rejects unauthenticated calls', async () => {
  const { handler } = setup();
  const response = await handler(new Request('https://worker.example/api/v1/stores'), {});
  assert.equal(response.status, 401);
});

test('store catalog endpoint lists all five independent stores', async () => {
  const { call } = setup();
  const response = await call('/api/v1/stores');
  const body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.stores.length, 5);
  assert.ok(body.stores.every((x) => x.settings && x.settingsSchema));
});

test('personal ingest counts observation statements correctly when owner-state writes are interleaved', async () => {
  const db = {
    prepare(sql) {
      return { sql, bind(...values) { return { sql, values }; } };
    },
    async batch(statements) {
      assert.equal(statements.length, 6, 'two rows each enqueue listing, price observation and owner-state writes');
      return statements.map((statement) => ({ meta: { changes: statement.sql.startsWith('INSERT OR IGNORE INTO price_observations') ? 1 : 0 } }));
    },
  };
  const repository = new D1StoreRepository(db);
  const buildRow = (listingId) => ({ listingKey: `listing-${listingId}`, storeId: 'trendyol', listingId,
    sellerKey: 'seller', variantKey: 'default', condition: 'NEW', currency: 'TRY', priceBasis: 'STANDARD_BUY_NOW',
    title: 'Product', productUrl: `https://www.trendyol.com/item-p-${listingId}`, imageUrl: null,
    observedAt: new Date().toISOString(), parserVersion: 'test', evidenceHash: `hash-${listingId}`,
    observationId: `obs-${listingId}`, currentPriceMinor: 10000, confirmed: true, evidence: {} });
  const result = await repository.persistScannedObservations([buildRow('one'), buildRow('two')], 'owner-1');
  assert.equal(result.ok, true);
  assert.equal(result.observationsInserted, 2);
});

test('personal archive always disables notifications and restore keeps them disabled until opted in', async () => {
  let row = { status: 'active', is_favorite: 0, alerts_enabled: 1 };
  const updates = [];
  const db = {
    prepare(sql) {
      return { bind(...args) {
        return {
          async first() { return sql.startsWith('SELECT status,is_favorite,alerts_enabled') ? { ...row } : null; },
          async run() {
            updates.push({ sql, args });
            if (sql.startsWith('UPDATE personal_listing_state')) {
              row = { status: args[0], is_favorite: args[1], alerts_enabled: args[2] };
            }
            return { meta: { changes: 1 } };
          },
        };
      } };
    },
  };
  const repository = new D1StoreRepository(db);
  const archived = await repository.updatePersonalListing('owner-1', 'listing-1', { status: 'archived', alertsEnabled: true });
  assert.equal(archived.status, 'archived');
  assert.equal(archived.alertsEnabled, false);
  assert.equal(updates.at(-1).args[2], 0);
  const restored = await repository.updatePersonalListing('owner-1', 'listing-1', { status: 'active' });
  assert.equal(restored.status, 'active');
  assert.equal(restored.alertsEnabled, false);
  assert.equal(updates.at(-1).args[2], 0);
});

test('personal products API forwards a normalized discovery cutoff only when requested', async () => {
  const { repository, call } = setup();
  let capturedOptions = null;
  repository.listPersonalListings = async (_owner, options) => {
    capturedOptions = options;
    return [];
  };

  const response = await call(
    '/api/v1/my-products?storeId=trendyol&status=active&limit=50&discoveredAfter=2026-12-21T21%3A00%3A00%2B03%3A00'
  );
  assert.equal(response.status, 200);
  assert.equal(capturedOptions.discoveredAfter, '2026-12-21T18:00:00.000Z');
  assert.equal(capturedOptions.storeId, 'trendyol');
  assert.equal(capturedOptions.status, 'active');

  await call('/api/v1/my-products?status=active&limit=20');
  assert.deepEqual(capturedOptions, {
    storeId: null, status: 'active', favorite: null, limit: '20',
  });

  const invalid = await call('/api/v1/my-products?discoveredAfter=not-a-date');
  assert.equal(invalid.status, 400);
  assert.equal((await invalid.json()).error, 'PERSONAL_LISTING_DISCOVERY_DATE_INVALID');
});

test('personal product library keeps owner state and price history when a product is archived', async () => {
  const { repository, call } = setup();
  let capturedOwner = '';
  repository.listPersonalListings = async (owner, options) => {
    capturedOwner = owner;
    assert.deepEqual(options, { storeId: 'trendyol', status: 'archived', favorite: null, limit: '50' });
    return [{ listingKey: 'storeId=trendyol&listingId=123', status: 'archived', favorite: true,
      latestPriceMinor: 9000, previousPriceMinor: 10000, firstSeenAt: '2026-12-20T10:00:00.000Z' }];
  };
  repository.getPersonalPriceHistory = async (owner, key, options) => {
    assert.equal(owner, '100'); assert.equal(key, 'storeId=trendyol&listingId=123');
    assert.deepEqual(options, { days: '180', limit: '500' });
    return [{ observedAt: '2026-12-21T10:00:00.000Z', priceMinor: 9000, confirmed: true }];
  };
  repository.updatePersonalListing = async (owner, key, patch) => {
    assert.equal(owner, '100'); assert.equal(key, 'storeId=trendyol&listingId=123');
    assert.deepEqual(patch, { status: 'archived' });
    return { ok: true, status: 'archived', favorite: true, alertsEnabled: false };
  };

  const listingResponse = await call('/api/v1/my-products?storeId=trendyol&status=archived&limit=50');
  assert.equal(listingResponse.status, 200);
  const listingBody = await listingResponse.json();
  assert.equal(capturedOwner, '100');
  assert.equal(listingBody.listings[0].status, 'archived');
  assert.equal(listingBody.listings[0].previousPriceMinor, 10000);

  const key = encodeURIComponent('storeId=trendyol&listingId=123');
  const historyResponse = await call(`/api/v1/my-products/${key}/history?days=180&limit=500`);
  assert.equal(historyResponse.status, 200);
  assert.equal((await historyResponse.json()).history.length, 1);

  const updateResponse = await call(`/api/v1/my-products/${key}`, {
    method: 'PATCH', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ status: 'archived' }),
  });
  assert.equal(updateResponse.status, 200);
  assert.equal((await updateResponse.json()).status, 'archived');
});

test('personal product and history APIs preserve cursor pagination metadata', async () => {
  const { repository, call } = setup();
  const listingCursor = 'next-listing-cursor';
  const historyCursor = 'next-history-cursor';
  repository.listPersonalListings = async (owner, options) => {
    assert.equal(owner, '100');
    assert.deepEqual(options, {
      storeId: null, status: 'all', favorite: null, limit: '1', cursor: 'listing-cursor-in',
    });
    const rows = [{ listingKey: 'offer-1' }];
    Object.defineProperty(rows, 'nextCursor', { value: listingCursor, enumerable: false });
    return rows;
  };
  const listingResponse = await call('/api/v1/my-products?status=all&limit=1&cursor=listing-cursor-in');
  assert.equal(listingResponse.status, 200);
  const listingBody = await listingResponse.json();
  assert.equal(listingBody.listings.length, 1);
  assert.equal(listingBody.nextCursor, listingCursor);

  repository.getPersonalPriceHistory = async (owner, key, options) => {
    assert.equal(owner, '100');
    assert.equal(key, 'storeId=trendyol&listingId=1');
    assert.deepEqual(options, { days: '90', limit: '1', cursor: 'history-cursor-in' });
    const rows = [{ observationId: 'obs-1', priceMinor: 9000 }];
    Object.defineProperty(rows, 'nextCursor', { value: historyCursor, enumerable: false });
    return rows;
  };
  const historyResponse = await call(
    '/api/v1/my-products/' + encodeURIComponent('storeId=trendyol&listingId=1') +
      '/history?days=90&limit=1&cursor=history-cursor-in'
  );
  assert.equal(historyResponse.status, 200);
  const historyBody = await historyResponse.json();
  assert.equal(historyBody.history.length, 1);
  assert.equal(historyBody.nextCursor, historyCursor);
});

test('personal product API returns a clear client error for malformed pagination cursors', async () => {
  const { repository, call } = setup();
  repository.listPersonalListings = async () => { throw new Error('PERSONAL_LISTING_CURSOR_INVALID'); };
  const listing = await call('/api/v1/my-products?status=all&cursor=bad');
  assert.equal(listing.status, 400);
  assert.equal((await listing.json()).error, 'PERSONAL_LISTING_CURSOR_INVALID');

  repository.getPersonalPriceHistory = async () => { throw new Error('PERSONAL_HISTORY_CURSOR_INVALID'); };
  const history = await call('/api/v1/my-products/offer-1/history?cursor=bad');
  assert.equal(history.status, 400);
  assert.equal((await history.json()).error, 'PERSONAL_HISTORY_CURSOR_INVALID');
});

test('personal product API validates the favorite filter and can disable one product alert', async () => {
  const { repository, call } = setup();
  repository.listPersonalListings = async (owner, options) => {
    assert.equal(owner, '100');
    assert.equal(options.favorite, true);
    return [];
  };
  let patchSeen = null;
  repository.updatePersonalListing = async (owner, key, patch) => {
    assert.equal(owner, '100');
    assert.equal(key, 'listing-one');
    patchSeen = patch;
    return { ok: true, status: 'active', favorite: false, alertsEnabled: false };
  };
  const invalidFilter = await call('/api/v1/my-products?favorite=yes');
  assert.equal(invalidFilter.status, 400);
  const filtered = await call('/api/v1/my-products?favorite=true');
  assert.equal(filtered.status, 200);
  const response = await call('/api/v1/my-products/listing-one', {
    method: 'PATCH', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ alertsEnabled: false }),
  });
  assert.equal(response.status, 200);
  assert.deepEqual(patchSeen, { alertsEnabled: false });
  assert.equal((await response.json()).alertsEnabled, false);
});

test('personal product API rejects invalid state and does not expose another owner\'s library', async () => {
  const { repository, call } = setup();
  repository.listPersonalListings = async (owner) => { assert.equal(owner, '100'); return []; };
  repository.updatePersonalListing = async () => ({ ok: false, error: 'PERSONAL_LISTING_NOT_FOUND' });
  const listingResponse = await call('/api/v1/my-products?status=deleted');
  assert.equal(listingResponse.status, 400);
  const key = encodeURIComponent('storeId=trendyol&listingId=404');
  const response = await call(`/api/v1/my-products/${key}`, {
    method: 'PATCH', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ status: 'archived' }),
  });
  assert.equal(response.status, 404);
});

test('dashboard summary, listings and event log are available only to authenticated owners', async () => {
  const { call, handler, repository } = setup();
  const unauthorized = await handler(new Request('https://worker.example/api/v1/dashboard/summary'), {});
  assert.equal(unauthorized.status, 401);
  const summary = await call('/api/v1/dashboard/summary');
  const data = await summary.json();
  assert.equal(summary.status, 200);
  assert.equal(data.summary.scannerConfigured, false);
  assert.equal(data.summary.listings, 0);
  const listings = await call('/api/v1/listings?storeId=trendyol&limit=10');
  assert.deepEqual((await listings.json()).listings, []);
  await repository.recordEvent({ actorId: '100', component: 'test', eventType: 'owner.visible', details: { count: 1 } });
  await repository.recordEvent({ actorId: '200', component: 'test', eventType: 'other.hidden', details: {} });
  const events = await call('/api/v1/events?limit=20');
  const rows = (await events.json()).events;
  assert.equal(rows.length, 1);
  assert.equal(rows[0].eventType, 'owner.visible');
});

test('backup export is authenticated and backup restore is validated and never enables scanning', async () => {
  const { call, handler, repository } = setup();
  const unauthenticated = await handler(new Request('https://worker.example/api/v1/backup/export'), {});
  assert.equal(unauthenticated.status, 401);
  const exported = await call('/api/v1/backup/export');
  const data = await exported.json();
  assert.equal(data.backup.format, 'trend2-next-backup');
  assert.ok(data.backup.excluded.includes('device tokens'));
  const invalid = await call('/api/v1/backup/restore', { method: 'POST', body: JSON.stringify({ backup: { format: 'wrong', schemaVersion: 1 } }) });
  assert.equal(invalid.status, 400);
  const restored = await call('/api/v1/backup/restore', { method: 'POST', body: JSON.stringify({ backup: data.backup }) });
  assert.equal(restored.status, 200);
  assert.equal((await restored.json()).scanningEnabled, false);
  assert.equal(repository.events.at(-1).eventType, 'backup.restored');
});

test('paired-device UI preferences are owner-scoped, versioned and range-validated', async () => {
  const { repository, call, callDevice, handler } = setup();
  const deviceId = '12345678-1234-1234-1234-123456789012';
  repository.devices.set(deviceId, { deviceId, ownerTelegramId: '100', deviceName: 'Android', status: 'active' });

  const initial = await call('/api/v1/devices/' + deviceId + '/preferences');
  assert.equal(initial.status, 200);
  const first = (await initial.json()).devicePreferences;
  assert.equal(first.revision, 0);
  assert.equal(first.preferences.panelWidthDp, 320);
  assert.equal(first.preferences.panelHeightDp, 560);
  assert.equal(first.preferences.panelUiScalePercent, 85);

  const saved = await call('/api/v1/devices/' + deviceId + '/preferences', {
    method: 'PUT',
    body: JSON.stringify({ expectedRevision: 0, preferences: { desktopMode: true, activePanelTab: 'monitor', panelWidthDp: 190, panelHeightDp: 820, panelUiScalePercent: 72, pageZoomPercent: 125 } })
  });
  assert.equal(saved.status, 200);
  const savedBody = await saved.json();
  assert.equal(savedBody.devicePreferences.revision, 1);
  assert.equal(savedBody.devicePreferences.preferences.desktopMode, true);
  assert.equal(savedBody.devicePreferences.preferences.activePanelTab, 'monitor');
  assert.equal(savedBody.devicePreferences.preferences.panelWidthDp, 190);
  assert.equal(savedBody.devicePreferences.preferences.panelHeightDp, 820);
  assert.equal(savedBody.devicePreferences.preferences.panelUiScalePercent, 72);

  const deviceRead = await callDevice('/api/v1/device/preferences');
  assert.equal(deviceRead.status, 200);
  const deviceReadBody = await deviceRead.json();
  assert.equal(deviceReadBody.devicePreferences.preferences.panelWidthDp, 190);
  assert.equal(deviceReadBody.devicePreferences.preferences.panelHeightDp, 820);
  assert.equal(deviceReadBody.devicePreferences.preferences.panelUiScalePercent, 72);

  const deviceWrite = await callDevice('/api/v1/device/preferences', {
    method: 'PUT',
    body: JSON.stringify({ expectedRevision: 1, preferences: { panelExpanded: false, resetPanelPositionAt: 123456789 } })
  });
  assert.equal(deviceWrite.status, 200);
  assert.equal((await deviceWrite.json()).devicePreferences.revision, 2);

  const stale = await call('/api/v1/devices/' + deviceId + '/preferences', {
    method: 'PUT', body: JSON.stringify({ expectedRevision: 1, preferences: { desktopMode: false } })
  });
  assert.equal(stale.status, 409);

  const invalid = await call('/api/v1/devices/' + deviceId + '/preferences', {
    method: 'PUT', body: JSON.stringify({ expectedRevision: 2, preferences: { panelWidthDp: 999 } })
  });
  assert.equal(invalid.status, 400);
  const tooNarrow = await call('/api/v1/devices/' + deviceId + '/preferences', {
    method: 'PUT', body: JSON.stringify({ expectedRevision: 2, preferences: { panelWidthDp: 180 } })
  });
  assert.equal(tooNarrow.status, 400);
  const tooTall = await call('/api/v1/devices/' + deviceId + '/preferences', {
    method: 'PUT', body: JSON.stringify({ expectedRevision: 2, preferences: { panelHeightDp: 901 } })
  });
  assert.equal(tooTall.status, 400);

  const invalidScale = await call('/api/v1/devices/' + deviceId + '/preferences', {
    method: 'PUT', body: JSON.stringify({ expectedRevision: 2, preferences: { panelUiScalePercent: 64 } })
  });
  assert.equal(invalidScale.status, 400);

  const invalidTab = await call('/api/v1/devices/' + deviceId + '/preferences', {
    method: 'PUT', body: JSON.stringify({ expectedRevision: 2, preferences: { activePanelTab: 'unknown' } })
  });
  assert.equal(invalidTab.status, 400);

  const wrongOwner = await call('/api/v1/devices/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/preferences');
  assert.equal(wrongOwner.status, 404);
  const ownerOnDeviceRoute = await call('/api/v1/device/preferences');
  assert.equal(ownerOnDeviceRoute.status, 403);
  const unauthenticated = await handler(new Request('https://worker.example/api/v1/device/preferences'), {});
  assert.equal(unauthenticated.status, 401);
});

test('settings API requires expected version and rejects stale writes', async () => {
  const { call } = setup();
  const missing = await call('/api/v1/stores/trendyol/settings', { method: 'PUT', body: JSON.stringify({ settings: { speedLevel: 8 } }) });
  assert.equal(missing.status, 428);
  const first = await call('/api/v1/stores/trendyol/settings', { method: 'PUT', headers: { 'if-match': '1' }, body: JSON.stringify({ settings: { speedLevel: 8 }, expectedVersion: 1 }) });
  assert.equal(first.status, 200);
  assert.equal((await first.json()).profile.settings.speedLevel, 8);
  const stale = await call('/api/v1/stores/trendyol/settings', { method: 'PUT', headers: { 'if-match': '1' }, body: JSON.stringify({ settings: { speedLevel: 9 }, expectedVersion: 1 }) });
  assert.equal(stale.status, 409);
});

test('custom store can be added and is explicitly browse-only', async () => {
  const { call } = setup();
  const response = await call('/api/v1/stores', { method: 'POST', body: JSON.stringify({ id: 'custom_shop', name: 'Custom Shop', origins: ['https://shop.custom.example'] }) });
  const body = await response.json();
  assert.equal(response.status, 201);
  assert.equal(body.profile.readiness, 'BROWSE_ONLY');
  assert.equal(body.profile.settings.enabled, false);
});

test('store config archive and restore are reversible but do not re-enable scanning', async () => {
  const { call } = setup();
  const archived = await call('/api/v1/stores/amazon_tr', { method: 'DELETE' });
  assert.equal(archived.status, 200);
  assert.equal((await call('/api/v1/stores/amazon_tr')).status, 404);
  const restored = await call('/api/v1/stores/amazon_tr/restore', { method: 'POST', body: '{}' });
  assert.equal(restored.status, 200);
  assert.equal((await restored.json()).status, 'RESTORED_DISABLED');
});

test('links are isolated per store and reject cross-store domains', async () => {
  const { call } = setup();
  const bad = await call('/api/v1/stores/trendyol/links', { method: 'POST', body: JSON.stringify({ url: 'https://www.amazon.com.tr/dp/B123', label: 'wrong store' }) });
  assert.equal(bad.status, 400);
  const good = await call('/api/v1/stores/trendyol/links', { method: 'POST', body: JSON.stringify({ url: 'https://www.trendyol.com/sr?q=phone', label: 'Phones' }) });
  assert.equal(good.status, 201);
  const body = await good.json();
  assert.equal(body.link.storeId, 'trendyol');
  const list = await call('/api/v1/stores/trendyol/links');
  assert.equal((await list.json()).links.length, 1);
  assert.equal((await call('/api/v1/stores/amazon_tr/links')).status, 200);
  assert.equal((await (await call('/api/v1/stores/amazon_tr/links')).json()).links.length, 0);
});

test('per-store link settings can be enabled and disabled without changing another store', async () => {
  const { call } = setup();
  const created = await call('/api/v1/stores/trendyol/links', { method: 'POST', body: JSON.stringify({ url: 'https://www.trendyol.com/sr?q=test', label: 'Test' }) });
  const linkId = (await created.json()).link.linkId;
  const disabled = await call(`/api/v1/links/${linkId}`, { method: 'PATCH', body: JSON.stringify({ enabled: false }) });
  assert.equal(disabled.status, 200);
  assert.equal((await (await call('/api/v1/stores/trendyol/links')).json()).links[0].enabled, false);
  const invalid = await call(`/api/v1/links/${linkId}`, { method: 'PATCH', body: JSON.stringify({ enabled: 'yes' }) });
  assert.equal(invalid.status, 404);
});

test('scan command is blocked unless store is actually SCAN_READY and enabled', async () => {
  const { call } = setup();
  const result = await call('/api/v1/commands', { method: 'POST', body: JSON.stringify({ action: 'scan_start', storeId: 'trendyol' }) });
  assert.equal(result.status, 409);
  assert.equal((await result.json()).error, 'STORE_NOT_SCAN_READY');
});

test('encrypted backup download uses a token-protected HTTPS attachment URL', async () => {
  const repository = new FakeRepository();
  const handler = createHandler({ repository, authorize: async () => ({ ok: true, userId: '100' }) });
  const envelope = { format: 'trend2-next-encrypted-backup', version: 1, kdf: 'PBKDF2-SHA256', iterations: 310000,
    cipher: 'AES-256-GCM', salt: 'AAAAAAAAAAAAAAAAAAAAAA==', iv: 'AAAAAAAAAAAAAAAA', ciphertext: 'AAAAAAAAAAAAAAAAAAAAAA==' };
  const prepared = await handler(new Request('https://worker.example/api/v1/backup/downloads', {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ envelope })
  }), {});
  assert.equal(prepared.status, 201);
  const metadata = await prepared.json();
  assert.equal(metadata.url.startsWith('https://worker.example/api/v1/backup/downloads/'), true);
  const file = await handler(new Request(metadata.url), {});
  assert.equal(file.status, 200);
  assert.equal(file.headers.get('content-type'), 'application/vnd.trend2.backup');
  assert.equal(file.headers.get('content-disposition'), 'attachment; filename="' + metadata.fileName + '"');
  assert.equal(file.headers.get('access-control-allow-origin'), 'https://web.telegram.org');
  assert.equal(await file.text(), JSON.stringify(envelope));
  const invalid = await handler(new Request(metadata.url.replace(/a{64}$/,'b'.repeat(64))), {});
  assert.equal(invalid.status, 404);
});

test('even approved scan command is rejected until a dedicated runner is implemented', async () => {
  const { repository } = setup();
  const baseGet = repository.get.bind(repository);
  repository.get = (id) => {
    const profile = baseGet(id);
    if (profile && id === 'trendyol') {
      profile.readiness = 'SCAN_READY';
      profile.settings.enabled = true;
    }
    return profile;
  };
  let queueMessages = 0;
  const handler = createHandler({ repository, authorize: async () => ({ ok: true, userId: '100' }) });
  const response = await handler(new Request('https://worker.example/api/v1/commands', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ action: 'scan_start', storeId: 'trendyol' }) }), { SCAN_QUEUE: { send: async () => { queueMessages += 1; } } });
  assert.equal(response.status, 503);
  assert.equal((await response.json()).error, 'SCAN_RUNNER_NOT_IMPLEMENTED');
  assert.equal(queueMessages, 0, 'scan commands must never enter the Telegram delivery queue');
});

test('pair code is created only by an authenticated owner and redeemed once', async () => {
  const { call, handler } = setup();
  const created = await call('/api/v1/devices/pair-codes', { method: 'POST', body: '{}' });
  assert.equal(created.status, 201);
  const { code } = await created.json();
  const enroll = await handler(new Request('https://worker.example/api/v1/devices/enroll', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ code, deviceName: 'Android test' }) }), {});
  assert.equal(enroll.status, 201);
  const body = await enroll.json(); assert.equal(body.token.length, 64);
  const replay = await handler(new Request('https://worker.example/api/v1/devices/enroll', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ code, deviceName: 'Replay' }) }), {});
  assert.equal(replay.status, 400);
});


test('Telegram webhook validates secret and only replies to allowlisted owner', async () => {
  const { handler, repository } = setup();
  const payload = { update_id: 777, message: { from: { id: 100 }, chat: { id: 200 }, text: '/start' } };
  const invalid = await handler(new Request('https://worker.example/telegram/webhook', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(payload) }), { TELEGRAM_WEBHOOK_SECRET: 'right' });
  assert.equal(invalid.status, 401);
  const originalFetch = globalThis.fetch; let calls = 0; let sentBody;
  globalThis.fetch = async (_url, init) => { calls += 1; sentBody = JSON.parse(init.body); return new Response(JSON.stringify({ ok: true, result: { message_id: 99 } }), { status: 200 }); };
  try {
    const response = await handler(new Request('https://worker.example/telegram/webhook', { method: 'POST', headers: { 'content-type': 'application/json', 'x-telegram-bot-api-secret-token': 'right' }, body: JSON.stringify(payload) }), {
      TELEGRAM_WEBHOOK_SECRET: 'right', TELEGRAM_BOT_TOKEN: '123:token', OWNER_TELEGRAM_IDS: '100', MINI_APP_URL: 'https://mini.example/app'
    });
    assert.equal(response.status, 200);
    assert.equal(calls, 1);
    assert.equal(sentBody.chat_id, 200);
    assert.equal(sentBody.reply_markup.inline_keyboard[0][0].web_app.url, 'https://mini.example/app');
    assert.equal(repository.telegramUpdates.get(777).status, 'sent');
    const duplicate = await handler(new Request('https://worker.example/telegram/webhook', { method: 'POST', headers: { 'content-type': 'application/json', 'x-telegram-bot-api-secret-token': 'right' }, body: JSON.stringify(payload) }), {
      TELEGRAM_WEBHOOK_SECRET: 'right', TELEGRAM_BOT_TOKEN: '123:token', OWNER_TELEGRAM_IDS: '100', MINI_APP_URL: 'https://mini.example/app'
    });
    assert.equal((await duplicate.json()).duplicate, true);
    assert.equal(calls, 1);
  } finally { globalThis.fetch = originalFetch; }
});

test('Telegram webhook ignores non-owner updates without disclosing bot state', async () => {
  const { handler } = setup();
  const payload = { update_id: 778, message: { from: { id: 999 }, chat: { id: 999 }, text: '/status' } };
  const response = await handler(new Request('https://worker.example/telegram/webhook', { method: 'POST', headers: { 'content-type': 'application/json', 'x-telegram-bot-api-secret-token': 'right' }, body: JSON.stringify(payload) }), { TELEGRAM_WEBHOOK_SECRET: 'right', OWNER_TELEGRAM_IDS: '100' });
  assert.equal(response.status, 200);
  assert.equal((await response.json()).ignored, true);
});


test('delivery queue marks sent only after a Telegram message receipt', async () => {
  const { repository } = setup();
  repository.outbox.set('evt-send', { state: 'pending', payload: { chatId: '200', title: 'Phone', currentPrice: '100 TRY', discountPercent: 80, productUrl: 'https://shop.example/p/1' } });
  let acked = false; let retried = false; let requestBody;
  const message = { body: { eventId: 'evt-send' }, ack() { acked = true; }, retry() { retried = true; } };
  const result = await processDeliveryMessage(message, { TELEGRAM_BOT_TOKEN: '123:token' }, repository, async (_url, init) => {
    requestBody = JSON.parse(init.body);
    return new Response(JSON.stringify({ ok: true, result: { message_id: 314 } }), { status: 200 });
  });
  assert.equal(result.state, 'sent');
  assert.equal(repository.outbox.get('evt-send').state, 'sent');
  assert.equal(repository.outbox.get('evt-send').receipt.messageId, 314);
  assert.equal(requestBody.chat_id, '200');
  assert.equal(requestBody.reply_markup.inline_keyboard[0][0].url, 'https://shop.example/p/1');
  assert.equal(acked, true);
  assert.equal(retried, false);
});

test('delivery queue marks unknown network outcomes uncertain and never automatically resends', async () => {
  const { repository } = setup();
  repository.outbox.set('evt-uncertain', { state: 'pending', payload: { chatId: '200', text: 'alert' } });
  let acked = false; let retry = false;
  const message = { body: { eventId: 'evt-uncertain' }, ack() { acked = true; }, retry() { retry = true; } };
  const result = await processDeliveryMessage(message, { TELEGRAM_BOT_TOKEN: '123:token' }, repository, async () => { throw new Error('socket closed'); });
  assert.equal(result.state, 'uncertain');
  assert.equal(repository.outbox.get('evt-uncertain').state, 'uncertain');
  assert.equal(acked, true);
  assert.equal(retry, false);
  const duplicate = await processDeliveryMessage(message, { TELEGRAM_BOT_TOKEN: '123:token' }, repository, async () => { throw new Error('must not run'); });
  assert.equal(duplicate.error, 'OUTBOX_NOT_CLAIMABLE');
});

test('delivery queue obeys Telegram 429 retry_after and records retry scheduling', async () => {
  const { repository } = setup();
  repository.outbox.set('evt-429', { state: 'pending', payload: { chatId: '200', text: 'alert' } });
  let delay = 0;
  const message = { body: { eventId: 'evt-429' }, ack() {}, retry(options) { delay = options.delaySeconds; } };
  const result = await processDeliveryMessage(message, { TELEGRAM_BOT_TOKEN: '123:token' }, repository, async () =>
    new Response(JSON.stringify({ ok: false, parameters: { retry_after: 17 }, description: 'Too Many Requests' }), { status: 429 }));
  assert.equal(result.state, 'retry');
  assert.equal(delay, 17);
  assert.equal(repository.outbox.get('evt-429').state, 'retry');
  assert.ok(repository.outbox.get('evt-429').nextAttemptAt);
});


test('qualified alert is durably saved before its event ID is published to delivery queue', async () => {
  const { repository } = setup(); const published = [];
  const queue = { async send(message) { published.push(message); } };
  const alert = { eventId: 'evt-enqueue', idempotencyKey: 'store_listing_cycle_event', listingKey: 'listing-1', payload: { chatId: '200', text: 'price alert' } };
  const result = await enqueueQualifiedAlert(repository, queue, alert);
  assert.equal(result.persisted, true);
  assert.equal(result.queued, true);
  assert.equal(repository.outbox.get('evt-enqueue').state, 'pending');
  assert.deepEqual(published, [{ eventId: 'evt-enqueue' }]);
  const duplicate = await enqueueQualifiedAlert(repository, queue, alert);
  assert.equal(duplicate.duplicate, true);
  assert.equal(published.length, 1);
});

test('delivery queue defers duplicate while another live delivery lease is active', async () => {
  const { repository } = setup();
  repository.claimOutboxEvent = async () => ({ ok: false, error: 'OUTBOX_LEASE_ACTIVE', retryAfter: 13 });
  let delay = 0; let acked = false;
  const message = { body: { eventId: 'evt-active' }, retry(options) { delay = options.delaySeconds; }, ack() { acked = true; } };
  const result = await processDeliveryMessage(message, { TELEGRAM_BOT_TOKEN: '123:token' }, repository, async () => { throw new Error('must not send'); });
  assert.equal(result.state, 'deferred');
  assert.equal(delay, 13);
  assert.equal(acked, false);
});


test('API rejects custom store origin already registered to a built-in store', async () => {
  const { call } = setup();
  const response = await call('/api/v1/stores', { method: 'POST', body: JSON.stringify({ id: 'duplicate_shop', name: 'Duplicate Shop', origins: ['https://www.amazon.com.tr'] }) });
  assert.equal(response.status, 400);
  assert.equal((await response.json()).error, 'ORIGIN_ALREADY_REGISTERED');
});

test('Android update manifest is public, HTTPS-only, package-bound and integrity-pinned', async () => {
  const { handler } = setup();
  const missing = await handler(new Request('https://worker.example/app-updates/android/stable'), {});
  assert.equal(missing.status, 404);
  const env = {
    ANDROID_UPDATE_VERSION_CODE: '2',
    ANDROID_UPDATE_VERSION_NAME: '0.2.0',
    ANDROID_UPDATE_APK_URL: 'https://github.com/example/Trend2-Next/releases/download/v0.2.0/trend2-next.apk',
    ANDROID_UPDATE_SHA256: 'a'.repeat(64),
    ANDROID_UPDATE_PACKAGE_NAME: 'com.trend2.app',
    ANDROID_UPDATE_MIN_SUPPORTED_VERSION_CODE: '1',
    ANDROID_UPDATE_RELEASE_NOTES: 'Update flow and fixes',
  };
  const published = await handler(new Request('https://worker.example/app-updates/android/stable'), env);
  assert.equal(published.status, 200);
  assert.equal(published.headers.get('cache-control'), 'no-store');
  const manifest = await published.json();
  assert.equal(manifest.packageName, 'com.trend2.app');
  assert.equal(manifest.versionCode, 2);
  assert.equal(manifest.sha256, 'a'.repeat(64));
  assert.equal(manifest.mandatory, false);
  const invalid = await handler(new Request('https://worker.example/app-updates/android/stable'), { ...env, ANDROID_UPDATE_APK_URL: 'http://github.com/not-https.apk' });
  assert.equal(invalid.status, 503);
  assert.equal((await invalid.json()).error, 'UPDATE_MANIFEST_INVALID');
});


test('visible-page Trendyol scan ingestion rejects owner-only calls and unsafe page URLs', async () => {
  const { call, callDevice } = setup();
  const payload = { mode: 'visible_page_manual', pageVisible: true, sessionId: 'session-12345678', batchId: 'batch-12345678',
    pageUrl: 'https://www.trendyol.com/sr', items: [{ listingId: '123', productUrl: 'https://www.trendyol.com/item-p-123', title: 'Phone',
      currentPriceMinor: 10000, referencePriceMinor: 50000, advertisedDiscountPercent: 80, currency: 'TRY',
      sellerKey: 'unknown', variantKey: 'default', condition: 'NEW', priceBasis: 'STANDARD_BUY_NOW', observedAt: new Date().toISOString() }] };
  const owner = await call('/api/v1/scans/trendyol/batches', { method: 'POST', body: JSON.stringify(payload) });
  assert.equal(owner.status, 403);
  const unsafe = await callDevice('/api/v1/scans/trendyol/batches', { method: 'POST',
    body: JSON.stringify({ ...payload, pageUrl: 'https://evil.example/sr' }) });
  assert.equal(unsafe.status, 400);
  assert.equal((await unsafe.json()).error, 'TRENDYOL_PAGE_REQUIRED');
});

test('visible-page Trendyol batch is bounded, validated and persisted before delivery enqueue', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') {
      store.settings.enabled = true;
      // Images still belong in the personal library even when the optional scan-time gate is off.
      store.settings.imageAfterMatch = false;
    }
    return store;
  };
  const published = [];
  const env = { DELIVERY_QUEUE: { async send(message) { published.push(message); } } };
  const body = {
    mode: 'visible_page_manual', pageVisible: true, sessionId: 'session-abcdef12', batchId: 'batch-abcdef12',
    pageUrl: 'https://www.trendyol.com/sr?tag=test',
    items: [{
      listingId: '123456', productUrl: 'https://www.trendyol.com/sample-item-p-123456',
      title: 'Sample phone', currentPriceMinor: 10000, referencePriceMinor: 100000,
      advertisedDiscountPercent: 90, imageUrl: 'https://cdn.dsmcdn.com/products/sample-phone.jpg',
      currency: 'TRY', sellerKey: 'unknown', variantKey: 'default',
      condition: 'NEW', priceBasis: 'STANDARD_BUY_NOW', priceContextText: '10.000 TL',
      observedAt: new Date().toISOString()
    }]
  };
  const request = new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' }, body: JSON.stringify(body)
  });
  const response = await handler(request, env);
  const result = await response.json();
  assert.equal(response.status, 200);
  assert.equal(result.stored, 1);
  assert.equal(result.confirmed, 1);
  assert.equal(result.qualified, 1);
  assert.equal(result.enqueued, 1);
  assert.equal(repository.scannedRows.length, 1);
  assert.equal(repository.scannedRows[0].imageUrl, 'https://cdn.dsmcdn.com/products/sample-phone.jpg');
  assert.equal(repository.scannedRows[0].evidence.imageUrl, 'https://cdn.dsmcdn.com/products/sample-phone.jpg');
  assert.equal(repository.outbox.size, 1);
  assert.equal(published.length, 1);
  assert.equal(published[0].eventId, [...repository.outbox.keys()][0]);
  assert.match(repository.outbox.values().next().value.payload.text, /خصم مؤكد 90%/);
});

test('paired Android background Trendyol batches are accepted only with a supported interval', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') store.settings.enabled = true;
    return store;
  };
  const published = [];
  const env = { DELIVERY_QUEUE: { async send(message) { published.push(message); } } };
  const body = {
    mode: 'background_periodic', pageVisible: false, backgroundIntervalMinutes: 30,
    sessionId: 'background-session-123', batchId: 'background-batch-123',
    pageUrl: 'https://www.trendyol.com/sr?tag=background',
    items: [{
      listingId: '7654321', productUrl: 'https://www.trendyol.com/background-item-p-7654321',
      title: 'Background scan test item', currentPriceMinor: 10000, referencePriceMinor: 50000,
      advertisedDiscountPercent: 80, currency: 'TRY', sellerKey: 'unknown', variantKey: 'default',
      condition: 'NEW', priceBasis: 'STANDARD_BUY_NOW', priceContextText: '100 TL',
      observedAt: new Date().toISOString()
    }]
  };
  const valid = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' }, body: JSON.stringify(body)
  }), env);
  assert.equal(valid.status, 200);
  assert.equal((await valid.json()).stored, 1);
  assert.equal(repository.scannedRows.length, 1);
  assert.equal(published.length, 1);

  const invalid = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' },
    body: JSON.stringify({ ...body, batchId: 'background-batch-124', backgroundIntervalMinutes: 5 })
  }), env);
  assert.equal(invalid.status, 400);
  assert.equal((await invalid.json()).error, 'SUPPORTED_DEVICE_SCAN_MODE_REQUIRED');
});

test('visible-page Trendyol ingestion accepts and alerts a verified 100 percent badge', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') {
      store.settings.enabled = true;
      store.settings.minimumDiscountPercent = 100;
    }
    return store;
  };
  const published = [];
  const env = { DELIVERY_QUEUE: { async send(message) { published.push(message); } } };
  const body = {
    mode: 'visible_page_manual', pageVisible: true, sessionId: 'session-100badge-12', batchId: 'batch-100badge-12',
    pageUrl: 'https://www.trendyol.com/sr',
    items: [{
      listingId: '100123', productUrl: 'https://www.trendyol.com/sample-item-p-100123',
      title: 'Sample item with fully discounted badge', currentPriceMinor: 1, referencePriceMinor: 10000,
      advertisedDiscountPercent: 100, currency: 'TRY', sellerKey: 'unknown', variantKey: 'default',
      condition: 'NEW', priceBasis: 'STANDARD_BUY_NOW', priceContextText: '0.01 TL',
      observedAt: new Date().toISOString()
    }]
  };
  const response = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' }, body: JSON.stringify(body)
  }), env);
  const result = await response.json();
  assert.equal(response.status, 200);
  assert.equal(result.stored, 1);
  assert.equal(result.qualified, 1);
  assert.equal(result.enqueued, 1);
  assert.equal(result.rejected.length, 0);
  assert.match(repository.outbox.values().next().value.payload.text, /خصم مؤكد 100%/);
});


test('Telegram alerts are sent once per product cycle and require a confirmed rise then fall to repeat', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') {
      store.settings.monitorMode = 'advertised_discount';
      store.settings.minimumDiscountPercent = 5;
      store.settings.notificationsEnabled = true;
      store.settings.discountEvidence = 'price_pair_and_badge';
      store.settings.badgeTolerancePercent = 1;
    }
    return store;
  };
  const cycles = new Map();
  const history = [];
  const mapKey = (owner, listing) => String(owner) + '|' + listing;
  repository.persistScannedObservations = async (rows, owner) => {
    repository.scannedRows = [...(repository.scannedRows ?? []), ...structuredClone(rows)];
    rows.forEach((row) => { repository.personalStates ??= new Map(); repository.personalStates.set(mapKey(owner, row.listingKey), { status: 'active', alertsEnabled: true }); });
    return { ok: true, listings: rows.length, observationsInserted: rows.length };
  };
  repository.observeAlertCycle = async (args) => {
    const key = mapKey(args.ownerTelegramId, args.listingKey);
    const decision = advanceAlertCycle(cycles.get(key) ?? null, args.priceMinor, args.qualifying, { observedAt: args.observedAt });
    if (decision.action === 'armed' || (decision.action === 'ignore' && decision.nextState)) cycles.set(key, decision.nextState);
    return { ...decision, cycleNumber: decision.cycleNumber ?? cycles.get(key)?.cycleNumber ?? 1 };
  };
  repository.commitAlertCycle = async (args) => {
    cycles.set(mapKey(args.ownerTelegramId, args.listingKey), createSentAlertCycle(args.priceMinor, args.cycleNumber, args.observedAt));
    history.push({ ...args });
    return { ok: true, cycleNumber: args.cycleNumber };
  };
  const published = [];
  const env = { DELIVERY_QUEUE: { async send(message) { published.push(message); } } };
  const prices = [
    { current: 10000, reference: 20000 }, // first qualifying message
    { current: 9000, reference: 18000 },  // lower again: no re-send without a rise
    { current: 10300, reference: 20600 }, // confirmed rise arms cycle 2, but does not send
    { current: 10000, reference: 20000 }, // falls from new peak: send cycle 2 once
    { current: 9900, reference: 19800 },  // continued fall: still no third message
  ];
  for (let index = 0; index < prices.length; index += 1) {
    const point = prices[index];
    const observedAt = new Date(Date.now() + index * 1000).toISOString();
    const payload = {
      mode: 'visible_page_manual', pageVisible: true,
      sessionId: `session-cycle-${String(index).padStart(2, '0')}`,
      batchId: `batch-cycle-${String(index).padStart(2, '0')}`,
      pageUrl: 'https://www.trendyol.com/sr',
      items: [{ listingId: '123', productUrl: 'https://www.trendyol.com/sample-item-p-123', title: 'Cycle sample',
        currentPriceMinor: point.current, referencePriceMinor: point.reference, advertisedDiscountPercent: 50,
        currency: 'TRY', sellerKey: 'seller-cycle', variantKey: 'default', condition: 'NEW',
        priceBasis: 'STANDARD_BUY_NOW', priceContextText: `${point.current / 100} TL`, observedAt }],
    };
    const response = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
      method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' }, body: JSON.stringify(payload),
    }), env);
    assert.equal(response.status, 200);
    const responseBody = await response.json();
    assert.equal(responseBody.qualified, 1, `price step ${index}: ${JSON.stringify(responseBody)}`);
  }
  assert.equal(repository.outbox.size, 2);
  assert.equal(published.length, 2);
  assert.equal(history.length, 2);
  assert.deepEqual(history.map((item) => item.cycleNumber), [1, 2]);
  const sentPayloads = [...repository.outbox.values()].map((item) => item.payload);
  assert.equal(sentPayloads[0].alertCycleNumber, 1);
  assert.equal(sentPayloads[1].alertCycleNumber, 2);
  assert.match(sentPayloads[1].text, /عودة انخفاض السعر/);
});

test('visible manual scan accepts one matching Trendyol product-detail item only', async () => {
  const { repository, handler } = setup();
  const pageUrl = 'https://www.trendyol.com/fiens/cizgili-ip-tul-perde-p-1205987790?boutiqueId=61&merchantId=675777';
  const body = {
    mode: 'visible_page_manual', pageVisible: true,
    sessionId: 'session-product-detail-1205987790',
    batchId: 'batch-product-detail-01',
    pageUrl,
    items: [{
      listingId: '1205987790',
      productUrl: pageUrl,
      title: 'Çizgili İp Tül Perde',
      currentPriceMinor: 129990,
      referencePriceMinor: 649950,
      advertisedDiscountPercent: 80,
      currency: 'TRY',
      sellerKey: '675777',
      variantKey: 'default',
      condition: 'NEW',
      priceBasis: 'STANDARD_BUY_NOW',
      priceContextText: '1.299,90 TL 6.499,50 TL',
      observedAt: new Date().toISOString(),
    }],
  };
  const response = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' }, body: JSON.stringify(body),
  }), { DELIVERY_QUEUE: { async send() {} } });
  const result = await response.json();
  assert.equal(response.status, 200);
  assert.equal(result.stored, 1);
  assert.equal(repository.scannedRows[0].listingId, '1205987790');
  assert.equal(repository.scannedRows[0].sellerKey, '675777');

  const mismatch = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' },
    body: JSON.stringify({ ...body, sessionId: 'session-product-detail-invalid', batchId: 'batch-product-detail-invalid',
      items: [{ ...body.items[0], listingId: '1205987791', productUrl: 'https://www.trendyol.com/other-p-1205987791' }] }),
  }), {});
  assert.equal(mismatch.status, 400);
  assert.equal((await mismatch.json()).error, 'PRODUCT_DETAIL_PAGE_REQUIRES_EXACTLY_ITS_OWN_PRODUCT');

  const many = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' },
    body: JSON.stringify({ ...body, sessionId: 'session-product-detail-many', batchId: 'batch-product-detail-many',
      items: [body.items[0], { ...body.items[0], listingId: '1205987791' }] }),
  }), {});
  assert.equal(many.status, 400);
  assert.equal((await many.json()).error, 'PRODUCT_DETAIL_PAGE_REQUIRES_EXACTLY_ITS_OWN_PRODUCT');
});

test('visible manual Trendyol scan ignores scheduled enablement, normalizes legacy 700 threshold, and sanitizes shipping title', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') {
      store.settings.minimumDiscountPercent = 700;
      store.settings.notificationsEnabled = true;
    }
    return store;
  };
  const body = {
    mode:'visible_page_manual', pageVisible:true, sessionId:'session-manual-700', batchId:'batch-manual-700',
    pageUrl:'https://www.trendyol.com/sr',
    items:[{
      listingId:'700123', productUrl:'https://www.trendyol.com/ornek-urun-p-700123',
      title:'Bugün Kargoda 1299,90 TL 6499,50 TL', currentPriceMinor:20000, referencePriceMinor:100000,
      advertisedDiscountPercent:80, currency:'TRY', sellerKey:'unknown', variantKey:'default',
      condition:'NEW', priceBasis:'STANDARD_BUY_NOW', priceContextText:'200 TL',
      observedAt:new Date().toISOString()
    }]
  };
  const response = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method:'POST', headers:{'x-test-auth':'device','content-type':'application/json'}, body:JSON.stringify(body)
  }), { DELIVERY_QUEUE: { async send() {} } });
  const result = await response.json();
  assert.equal(response.status,200);
  assert.equal(result.stored,1);
  assert.equal(result.qualified,1);
  assert.equal(result.enqueued + result.queuePending,1);
  assert.equal(repository.outbox.size,1);
  assert.equal(repository.scannedRows[0].title,'ornek urun');
  assert.equal(repository.outbox.values().next().value.payload.title,'ornek urun');
});

test('visible-page Trendyol batch never qualifies coupon context or missing reference price', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') store.settings.enabled = true;
    return store;
  };
  const body = {
    mode: 'visible_page_manual', pageVisible: true, sessionId: 'session-abcdef12', batchId: 'batch-abcdef13',
    pageUrl: 'https://www.trendyol.com/sr',
    items: [
      { listingId: '200', productUrl: 'https://www.trendyol.com/a-p-200', title: 'Coupon price', currentPriceMinor: 10000,
        referencePriceMinor: 100000, advertisedDiscountPercent: 90, currency: 'TRY', sellerKey: 'unknown', variantKey: 'default',
        condition: 'NEW', priceBasis: 'STANDARD_BUY_NOW', priceContextText: 'kupon price 100 TL', observedAt: new Date().toISOString() },
      { listingId: '201', productUrl: 'https://www.trendyol.com/b-p-201', title: 'No reference price', currentPriceMinor: 10000,
        referencePriceMinor: null, advertisedDiscountPercent: 90, currency: 'TRY', sellerKey: 'unknown', variantKey: 'default',
        condition: 'NEW', priceBasis: 'STANDARD_BUY_NOW', priceContextText: '100 TL', observedAt: new Date().toISOString() }
    ]
  };
  const response = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' }, body: JSON.stringify(body)
  }), {});
  const result = await response.json();
  assert.equal(response.status, 200);
  assert.equal(result.stored, 1);
  assert.equal(result.qualified, 0);
  assert.equal(result.enqueued, 0);
  assert.equal(result.rejected.length, 1);
  assert.equal(repository.outbox.size, 0);
});

test('visible-page Trendyol batch keeps ten-item requests bounded but allows manual scans while schedule is disabled', async () => {
  const { repository, handler } = setup();
  const base = { mode: 'visible_page_manual', pageVisible: true, sessionId: 'session-abcdef12', batchId: 'batch-abcdef12',
    pageUrl: 'https://www.trendyol.com/sr', items: Array.from({length:11}, (_,i) => ({ listingId:String(300+i) })) };
  const tooMany = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth':'device', 'content-type':'application/json' }, body: JSON.stringify(base)
  }), {});
  assert.equal(tooMany.status, 400);
  assert.equal((await tooMany.json()).error, 'SCAN_BATCH_SIZE_INVALID');
  const manualWhileScheduleDisabled = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth':'device', 'content-type':'application/json' },
    body: JSON.stringify({ ...base, items: [{
      listingId:'301', productUrl:'https://www.trendyol.com/manual-item-p-301', title:'Manual visible product',
      currentPriceMinor:20000, referencePriceMinor:100000, advertisedDiscountPercent:80, currency:'TRY',
      sellerKey:'unknown', variantKey:'default', condition:'NEW', priceBasis:'STANDARD_BUY_NOW',
      priceContextText:'200 TL', observedAt:new Date().toISOString()
    }] })
  }), {});
  assert.equal(manualWhileScheduleDisabled.status, 200);
  assert.equal((await manualWhileScheduleDisabled.json()).stored, 1);
});


test('visible Trendyol scan session accepts more than 100 products and ten batches', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') store.settings.enabled = true;
    return store;
  };
  const items = Array.from({ length: 10 }, (_, index) => ({ listingId: 'x' + index }));
  for (let batch = 0; batch < 12; batch++) {
    const response = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
      method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' },
      body: JSON.stringify({ mode:'visible_page_manual', pageVisible:true, sessionId:'session-unbounded-123',
        batchId:'batch-unbounded-' + String(batch).padStart(2,'0'), pageUrl:'https://www.trendyol.com/sr', items })
    }), {});
    assert.equal(response.status, 200);
  }
  const session = repository.scanSessions.get('session-unbounded-123');
  assert.equal(session.productCount, 120);
  assert.equal(session.batchCount, 12);

  const replay = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' },
    body: JSON.stringify({ mode:'visible_page_manual', pageVisible:true, sessionId:'session-unbounded-123',
      batchId:'batch-unbounded-11', pageUrl:'https://www.trendyol.com/sr', items })
  }), {});
  assert.equal(replay.status, 200);
  assert.equal((await replay.json()).duplicateBatch, true);
  assert.equal(session.productCount, 120);
  assert.equal(session.batchCount, 12);

  const beyond = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' },
    body: JSON.stringify({ mode:'visible_page_manual', pageVisible:true, sessionId:'session-unbounded-123',
      batchId:'batch-unbounded-12', pageUrl:'https://www.trendyol.com/sr', items:[{listingId:'after-120'}] })
  }), {});
  assert.equal(beyond.status, 200);
  assert.equal(session.productCount, 121);
  assert.equal(session.batchCount, 13);
});

test('visible Trendyol scan batch retries with same batch ID do not consume budget twice', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') store.settings.enabled = true;
    return store;
  };
  const payload = { mode:'visible_page_manual', pageVisible:true, sessionId:'session-replay-123',
    batchId:'batch-replay-123', pageUrl:'https://www.trendyol.com/sr', items:[{listingId:'invalid'}] };
  const request = () => new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method:'POST', headers:{'x-test-auth':'device','content-type':'application/json'}, body:JSON.stringify(payload)
  });
  const first = await handler(request(), {});
  const duplicate = await handler(request(), {});
  assert.equal(first.status, 200);
  assert.equal(duplicate.status, 200);
  assert.equal((await duplicate.json()).duplicateBatch, true);
  assert.equal(repository.scanSessions.get(payload.sessionId).productCount, 1);
});


test('visible Trendyol scan rejects non-HTTPS origins', async () => {
  const { callDevice } = setup();
  const response = await callDevice('/api/v1/scans/trendyol/batches', {
    method: 'POST', body: JSON.stringify({
      mode:'visible_page_manual', pageVisible:true, sessionId:'session-https-123',
      batchId:'batch-https-123', pageUrl:'http://www.trendyol.com/sr',
      items:[{ listingId:'1' }]
    })
  });
  assert.equal(response.status, 400);
  assert.equal((await response.json()).error, 'TRENDYOL_PAGE_REQUIRED');
});


test('visible Trendyol batch can retry after persistence failure without consuming session budget again', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') store.settings.enabled = true;
    return store;
  };
  const originalPersist = repository.persistScannedObservations.bind(repository);
  let shouldFail = true;
  repository.persistScannedObservations = async (rows) => {
    if (shouldFail) { shouldFail = false; return { ok:false, error:'SIMULATED_D1_WRITE_FAILURE' }; }
    return originalPersist(rows);
  };
  const payload = { mode:'visible_page_manual', pageVisible:true, sessionId:'session-retry-123',
    batchId:'batch-retry-123', pageUrl:'https://www.trendyol.com/sr',
    items:[{ listingId:'98765', productUrl:'https://www.trendyol.com/item-p-98765', title:'Retry phone',
      currentPriceMinor:10000, referencePriceMinor:100000, advertisedDiscountPercent:90, currency:'TRY',
      sellerKey:'unknown', variantKey:'default', condition:'NEW', priceBasis:'STANDARD_BUY_NOW',
      priceContextText:'100 TL', observedAt:new Date().toISOString() }] };
  const request = () => new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method:'POST', headers:{'x-test-auth':'device','content-type':'application/json'}, body:JSON.stringify(payload)
  });
  const first = await handler(request(), {});
  assert.equal(first.status,500);
  assert.equal(repository.scanSessions.get(payload.sessionId).productCount,1);
  const retry = await handler(request(), {});
  const result = await retry.json();
  assert.equal(retry.status,200);
  assert.equal(result.stored,1);
  assert.equal(repository.scanSessions.get(payload.sessionId).productCount,1);
  assert.equal(repository.scanBatchIds.get(payload.sessionId+'|'+payload.batchId).state,'completed');
});

test('visible Trendyol batch ID cannot be reused with different content', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') store.settings.enabled = true;
    return store;
  };
  const base = { mode:'visible_page_manual', pageVisible:true, sessionId:'session-hash-123',
    batchId:'batch-hash-123', pageUrl:'https://www.trendyol.com/sr', items:[{ listingId:'invalid' }] };
  const make = (payload) => new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method:'POST',headers:{'x-test-auth':'device','content-type':'application/json'},body:JSON.stringify(payload)
  });
  assert.equal((await handler(make(base),{})).status,200);
  const altered = { ...base, items:[{ listingId:'changed' }] };
  const conflict = await handler(make(altered),{});
  assert.equal(conflict.status,429);
  assert.equal((await conflict.json()).error,'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT');
});


test('visible Trendyol scan emits a price-history drop alert only for identical offer identity', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') {
      store.settings.enabled = true;
      store.settings.monitorMode = 'price_history_drop';
      store.settings.historyDays = 90;
      store.settings.baselinePolicy = 'highest_confirmed_in_window';
      store.settings.minimumDropPercent = 10;
      store.settings.minimumDropAmountMinor = 1000;
    }
    return store;
  };
  repository.priceHistory = [
    { listingKey:'storeId=trendyol&listingId=555&sellerKey=seller-a&variantKey=blue&condition=NEW&currency=TRY&priceBasis=STANDARD_BUY_NOW', storeId:'trendyol', listingId:'555', sellerKey:'seller-a', variantKey:'blue',
      condition:'NEW', currency:'TRY', priceBasis:'STANDARD_BUY_NOW', priceMinor:100000, observedAt:Date.now()-86400000, confirmed:true },
    { listingKey:'storeId=trendyol&listingId=555&sellerKey=seller-b&variantKey=blue&condition=NEW&currency=TRY&priceBasis=STANDARD_BUY_NOW', storeId:'trendyol', listingId:'555', sellerKey:'seller-b', variantKey:'blue',
      condition:'NEW', currency:'TRY', priceBasis:'STANDARD_BUY_NOW', priceMinor:200000, observedAt:Date.now()-86400000, confirmed:true }
  ];
  const published=[];
  const body={mode:'visible_page_manual',pageVisible:true,sessionId:'session-drop-123',batchId:'batch-drop-123',
    pageUrl:'https://www.trendyol.com/sr',
    items:[{listingId:'555',productUrl:'https://www.trendyol.com/item-p-555',title:'Price drop phone',
      currentPriceMinor:80000,referencePriceMinor:null,advertisedDiscountPercent:null,currency:'TRY',
      sellerKey:'seller-a',variantKey:'blue',condition:'NEW',priceBasis:'STANDARD_BUY_NOW',
      priceContextText:'800 TL',observedAt:new Date().toISOString()}]};
  const response=await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches',{
    method:'POST',headers:{'x-test-auth':'device','content-type':'application/json'},body:JSON.stringify(body)
  }),{DELIVERY_QUEUE:{async send(message){published.push(message);}}});
  const result=await response.json();
  assert.equal(response.status,200);
  assert.equal(result.qualified,1);
  assert.equal(result.enqueued,1);
  assert.match(repository.outbox.values().next().value.payload.text,/هبوط سعر مؤكد 20%/);
  assert.equal(repository.outbox.values().next().value.payload.alertType,'PRICE_DROP');
});

test('visible Trendyol price-history alert is not emitted without comparable confirmed history', async () => {
  const { repository, handler } = setup();
  const originalGet=repository.get.bind(repository);
  repository.get=(id)=>{const store=originalGet(id);if(store&&id==='trendyol'){store.settings.enabled=true;store.settings.monitorMode='price_history_drop';}return store;};
  repository.priceHistory=[];
  const payload={mode:'visible_page_manual',pageVisible:true,sessionId:'session-drop-empty',batchId:'batch-drop-empty',
    pageUrl:'https://www.trendyol.com/sr',items:[{listingId:'556',productUrl:'https://www.trendyol.com/item-p-556',title:'No history phone',
      currentPriceMinor:10000,referencePriceMinor:null,advertisedDiscountPercent:null,currency:'TRY',sellerKey:'seller-a',
      variantKey:'blue',condition:'NEW',priceBasis:'STANDARD_BUY_NOW',priceContextText:'100 TL',observedAt:new Date().toISOString()}]};
  const response=await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches',{
    method:'POST',headers:{'x-test-auth':'device','content-type':'application/json'},body:JSON.stringify(payload)
  }),{});
  const result=await response.json();
  assert.equal(response.status,200);
  assert.equal(result.qualified,0);
  assert.equal(result.enqueued,0);
  assert.equal(repository.outbox.size,0);
});


test('visible-page Trendyol batch records why no product was saved', async () => {
  const { repository, handler } = setup();
  const originalGet = repository.get.bind(repository);
  repository.get = (id) => {
    const store = originalGet(id);
    if (store && id === 'trendyol') store.settings.enabled = true;
    return store;
  };
  const body = {
    mode: 'visible_page_manual', pageVisible: true, sessionId: 'session-diagnostic1', batchId: 'batch-diagnostic1',
    pageUrl: 'https://www.trendyol.com/sr', extractedCount: 1,
    parseDiagnostics: { cardNotFound: 2, priceNotFound: 3, otherRejected: 1, discountUnknown: 4 },
    items: [{
      listingId: '991', productUrl: 'https://www.trendyol.com/example-p-991', title: 'Invalid price product',
      currentPriceMinor: 0, referencePriceMinor: null, advertisedDiscountPercent: null,
      currency: 'TRY', sellerKey: 'unknown', variantKey: 'default', condition: 'NEW',
      priceBasis: 'STANDARD_BUY_NOW', priceContextText: '', observedAt: new Date().toISOString()
    }]
  };
  const response = await handler(new Request('https://worker.example/api/v1/scans/trendyol/batches', {
    method: 'POST', headers: { 'x-test-auth': 'device', 'content-type': 'application/json' }, body: JSON.stringify(body)
  }), {});
  const result = await response.json();
  assert.equal(response.status, 200);
  assert.equal(result.stored, 0);
  assert.equal(result.rejected.length, 1);
  assert.equal(result.parseDiagnostics.priceNotFound, 3);
  const event = repository.events.find((row) => row.eventType === 'trendyol.visible_batch.no_products_saved');
  assert.ok(event);
  assert.equal(event.details.rejected[0].reason, 'CURRENT_PRICE_INVALID');
  assert.equal(event.details.parseDiagnostics.cardNotFound, 2);
});
