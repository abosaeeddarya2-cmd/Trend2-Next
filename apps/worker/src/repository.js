import { BUILTIN_STORES, defaultSettingsFor, settingsSchemaFor } from '../../../packages/core/src/catalog.js';
import { validateStoreSettings } from '../../../packages/core/src/settings.js';
import { advanceAlertCycle, createSentAlertCycle } from '../../../packages/core/src/alert-cycles.js';

function json(value) { return JSON.stringify(value); }
function parse(value, fallback) { try { return JSON.parse(value); } catch { return fallback; } }
const nowIso = () => new Date().toISOString();

function encodePersonalCursor(value) {
  const bytes = new TextEncoder().encode(JSON.stringify(value));
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
function decodePersonalCursor(value) {
  if (typeof value !== "string" || value.length < 1 || value.length > 4096 || !/^[A-Za-z0-9_-]+$/.test(value)) return null;
  try {
    const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
    const binary = atob(normalized + "=".repeat((4 - normalized.length % 4) % 4));
    const bytes = Uint8Array.from(binary, (character) => character.charCodeAt(0));
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch { return null; }
}

export const DEFAULT_DEVICE_PREFERENCES = Object.freeze({
  panelExpanded: true,
  activePanelTab: 'control',
  panelWidthDp: 320,
  panelHeightDp: 560,
  panelUiScalePercent: 85,
  keepScreenOn: false,
  desktopMode: false,
  websiteNightMode: false,
  pageZoomPercent: 100,
  cardScalePercent: 100,
  resetPanelPositionAt: 0,
});

function validateDevicePreferences(patch, current = DEFAULT_DEVICE_PREFERENCES) {
  if (!patch || typeof patch !== 'object' || Array.isArray(patch)) return { ok: false, error: 'DEVICE_PREFERENCES_OBJECT_REQUIRED' };
  const allowed = new Set(Object.keys(DEFAULT_DEVICE_PREFERENCES));
  if (Object.keys(patch).some((key) => !allowed.has(key))) return { ok: false, error: 'DEVICE_PREFERENCE_KEY_INVALID' };
  const value = { ...DEFAULT_DEVICE_PREFERENCES, ...current, ...patch };
  for (const key of ['panelExpanded','keepScreenOn','desktopMode','websiteNightMode']) {
    if (typeof value[key] !== 'boolean') return { ok: false, error: 'DEVICE_PREFERENCE_BOOLEAN_INVALID', field: key };
  }
  if (!['control','links','offers','monitor','more','backup','stores'].includes(value.activePanelTab)) {
    return { ok: false, error: 'DEVICE_PREFERENCE_TAB_INVALID', field: 'activePanelTab' };
  }
  const ranges = {
    panelWidthDp: [190, 420], panelHeightDp: [220, 900], panelUiScalePercent: [65, 100], pageZoomPercent: [50, 200], cardScalePercent: [80, 140],
  };
  for (const [key, [min, max]] of Object.entries(ranges)) {
    if (!Number.isFinite(value[key]) || !Number.isInteger(value[key]) || value[key] < min || value[key] > max) {
      return { ok: false, error: 'DEVICE_PREFERENCE_RANGE_INVALID', field: key, min, max };
    }
  }
  if (!Number.isSafeInteger(value.resetPanelPositionAt) || value.resetPanelPositionAt < 0) {
    return { ok: false, error: 'DEVICE_PREFERENCE_RESET_INVALID' };
  }
  return { ok: true, value };
}

export class D1StoreRepository {
  constructor(db) { this.db = db; }
  async seedBuiltins() {
    const now = nowIso();
    for (const store of BUILTIN_STORES) {
      await this.db.prepare(`INSERT OR IGNORE INTO store_profiles
        (store_id,name,origins_json,readiness,adapter_id,adapter_version,supported_modes_json,schema_json,settings_json,settings_version,archived,created_at,updated_at)
        VALUES (?,?,?,?,?,?,?,?,?,1,0,?,?)`)
        .bind(store.id, store.name, json(store.origins), store.readiness, store.adapterId, store.adapterVersion,
          json(store.supportedModes), json(store), json(defaultSettingsFor(store)), now, now).run();
    }
  }
  fromRow(row) {
    if (!row) return null;
    const schema = parse(row.schema_json, {});
    return {
      storeId: row.store_id, name: row.name, origins: parse(row.origins_json, []), readiness: row.readiness,
      adapterId: row.adapter_id, adapterVersion: row.adapter_version,
      supportedModes: parse(row.supported_modes_json, []), configurationModes: schema.configurationModes ?? ['advertised_discount', 'price_history_drop'], settings: parse(row.settings_json, {}),
      settingsVersion: row.settings_version, archived: Boolean(row.archived),
      settingsSchema: settingsSchemaFor(schema), routeRules: schema.routeRules ?? [],
      currency: schema.currency ?? 'TRY', country: schema.country ?? 'TR', description: schema.description ?? '',
    };
  }
  async get(storeId, includeArchived = false) {
    const row = await this.db.prepare('SELECT * FROM store_profiles WHERE store_id=? AND (?=1 OR archived=0)').bind(storeId, includeArchived ? 1 : 0).first();
    return this.fromRow(row);
  }
  async list(includeArchived = false) {
    const result = await this.db.prepare('SELECT * FROM store_profiles WHERE (?=1 OR archived=0) ORDER BY name').bind(includeArchived ? 1 : 0).all();
    return (result.results ?? []).map((row) => this.fromRow(row));
  }
  async updateSettings(storeId, patch, expectedVersion) {
    const profile = await this.get(storeId);
    if (!profile) return { ok: false, status: 404, error: 'STORE_NOT_FOUND' };
    if (expectedVersion !== profile.settingsVersion) return { ok: false, status: 409, error: 'VERSION_CONFLICT', currentVersion: profile.settingsVersion };
    const schema = parse((await this.db.prepare('SELECT schema_json FROM store_profiles WHERE store_id=?').bind(storeId).first())?.schema_json, {});
    const validated = validateStoreSettings(schema, { ...profile.settings, ...patch });
    if (!validated.ok) return { ok: false, status: 400, error: 'INVALID_SETTINGS', details: validated.errors };
    const now = nowIso();
    const update = await this.db.prepare(`UPDATE store_profiles SET settings_json=?, settings_version=settings_version+1, updated_at=?
      WHERE store_id=? AND settings_version=? AND archived=0`)
      .bind(json(validated.value), now, storeId, expectedVersion).run();
    if ((update.meta?.changes ?? 0) !== 1) {
      const latest = await this.get(storeId);
      return { ok: false, status: 409, error: 'VERSION_CONFLICT', currentVersion: latest?.settingsVersion ?? null };
    }
    return { ok: true, profile: await this.get(storeId) };
  }
  async archive(storeId) {
    const result = await this.db.prepare(`UPDATE store_profiles SET archived=1, settings_json=json_set(settings_json,'$.enabled',json('false')),
      settings_version=settings_version+1, updated_at=? WHERE store_id=? AND archived=0`).bind(nowIso(), storeId).run();
    return (result.meta?.changes ?? 0) === 1;
  }
  async restore(storeId) {
    const result = await this.db.prepare(`UPDATE store_profiles SET archived=0, settings_json=json_set(settings_json,'$.enabled',json('false')),
      settings_version=settings_version+1, updated_at=? WHERE store_id=? AND archived=1`).bind(nowIso(), storeId).run();
    return (result.meta?.changes ?? 0) === 1;
  }


  async createPairCode(ownerTelegramId) {
    const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    const bytes = crypto.getRandomValues(new Uint8Array(14));
    const code = [...bytes].map((b) => alphabet[b % alphabet.length]).join('');
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(code));
    const codeHash = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
    const now = new Date(); const expires = new Date(now.getTime() + 5 * 60_000);
    await this.db.prepare('INSERT INTO device_pair_codes(code_hash,owner_telegram_id,expires_at,created_at) VALUES(?,?,?,?)')
      .bind(codeHash, String(ownerTelegramId), expires.toISOString(), now.toISOString()).run();
    return { code, expiresAt: expires.toISOString() };
  }
  async redeemPairCode(code, deviceName) {
    if (typeof code !== 'string' || !/^[A-HJ-NP-Z2-9]{14}$/.test(code)) return { ok: false, error: 'PAIR_CODE_INVALID' };
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(code));
    const codeHash = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
    const record = await this.db.prepare('SELECT * FROM device_pair_codes WHERE code_hash=?').bind(codeHash).first();
    if (!record || record.used_at || new Date(record.expires_at).getTime() < Date.now() || record.attempts >= 5) return { ok: false, error: 'PAIR_CODE_EXPIRED_OR_INVALID' };
    const updated = await this.db.prepare('UPDATE device_pair_codes SET used_at=? WHERE code_hash=? AND used_at IS NULL AND attempts<5 AND expires_at>?')
      .bind(nowIso(), codeHash, nowIso()).run();
    if ((updated.meta?.changes ?? 0) !== 1) return { ok: false, error: 'PAIR_CODE_ALREADY_USED' };
    const raw = crypto.getRandomValues(new Uint8Array(32));
    const token = [...raw].map((b) => b.toString(16).padStart(2, '0')).join('');
    const tokenDigest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token));
    const tokenHash = [...new Uint8Array(tokenDigest)].map((b) => b.toString(16).padStart(2, '0')).join('');
    const deviceId = crypto.randomUUID();
    const expiresAt = new Date(Date.now() + 90 * 86400_000).toISOString();
    await this.db.prepare(`INSERT INTO devices(device_id,owner_telegram_id,device_name,token_hash,status,expires_at,created_at,last_seen_at)
      VALUES(?,?,?, ?,'active',?,?,?)`)
      .bind(deviceId, record.owner_telegram_id, String(deviceName ?? 'Android').slice(0, 80), tokenHash, expiresAt, nowIso(), nowIso()).run();
    return { ok: true, device: { deviceId, deviceName: String(deviceName ?? 'Android').slice(0, 80), expiresAt }, token };
  }
  async authenticateDevice(token) {
    if (typeof token !== 'string' || token.length < 32 || token.length > 256) return { ok: false, reason: 'DEVICE_TOKEN_INVALID' };
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token));
    const tokenHash = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
    const row = await this.db.prepare(`SELECT device_id,owner_telegram_id FROM devices
      WHERE token_hash=? AND status='active' AND expires_at>?`).bind(tokenHash, nowIso()).first();
    if (!row) return { ok: false, reason: 'DEVICE_SESSION_EXPIRED_OR_REVOKED' };
    await this.db.prepare('UPDATE devices SET last_seen_at=? WHERE device_id=?').bind(nowIso(), row.device_id).run();
    return { ok: true, userId: String(row.owner_telegram_id), deviceId: row.device_id, actorType: 'device' };
  }
  async listDevices(ownerTelegramId) {
    const result = await this.db.prepare(`SELECT d.device_id,d.device_name,d.status,d.expires_at,d.created_at,d.last_seen_at,
      p.revision AS preferences_revision,p.preferences_json,p.updated_at AS preferences_updated_at,
      s.state AS scan_state,s.scanned AS scan_scanned,s.stored AS scan_stored,s.qualified AS scan_qualified,
      s.last_error AS scan_last_error,s.updated_at AS scan_updated_at
      FROM devices d LEFT JOIN device_preferences p ON p.device_id=d.device_id
      LEFT JOIN device_scan_status s ON s.device_id=d.device_id
      WHERE d.owner_telegram_id=? ORDER BY d.created_at DESC`).bind(String(ownerTelegramId)).all();
    return (result.results ?? []).map((row) => ({
      device_id: row.device_id, device_name: row.device_name, status: row.status,
      expires_at: row.expires_at, created_at: row.created_at, last_seen_at: row.last_seen_at,
      preferences_revision: Number(row.preferences_revision ?? 0),
      preferences: { ...DEFAULT_DEVICE_PREFERENCES, ...parse(row.preferences_json, {}) },
      preferences_updated_at: row.preferences_updated_at ?? null,
      scan_state: row.scan_state ?? 'idle', scan_scanned: Number(row.scan_scanned ?? 0),
      scan_stored: Number(row.scan_stored ?? 0), scan_qualified: Number(row.scan_qualified ?? 0),
      scan_last_error: row.scan_last_error ?? null, scan_updated_at: row.scan_updated_at ?? null,
    }));
  }

  async enqueueDeviceScanCommand(ownerTelegramId, action, storeId = 'trendyol') {
    if (!['scan_start','scan_pause','scan_resume','scan_stop','link_next'].includes(action)) return { ok: false, error: 'DEVICE_COMMAND_ACTION_INVALID' };
    if (typeof storeId !== 'string' || !/^[a-z][a-z0-9_]{2,39}$/.test(storeId)) return { ok: false, error: 'INVALID_STORE_ID' };
    const store = await this.get(storeId);
    if (!store) return { ok: false, error: 'STORE_NOT_FOUND' };
    if (action !== 'link_next' && storeId !== 'trendyol') return { ok: false, error: 'ANDROID_SCANNER_TRENDYOL_ONLY' };
    if (action === 'scan_start' && store.settings?.enabled !== true) return { ok: false, error: 'STORE_MONITOR_DISABLED' };
    if (action === 'link_next') {
      const count = await this.db.prepare('SELECT COUNT(*) AS n FROM search_links WHERE store_id=? AND enabled=1').bind(storeId).first();
      if (Number(count?.n ?? 0) < 1) return { ok: false, error: 'NO_ENABLED_LINKS' };
    }
    const now = nowIso(), onlineAfter = new Date(Date.now() - 60_000).toISOString();
    const device = await this.db.prepare(`SELECT device_id,device_name FROM devices
      WHERE owner_telegram_id=? AND status='active' AND expires_at>? AND last_seen_at>=?
      ORDER BY last_seen_at DESC LIMIT 1`).bind(String(ownerTelegramId),now,onlineAfter).first();
    if (!device) return { ok: false, error: 'DEVICE_NOT_ONLINE' };
    await this.db.prepare(`UPDATE device_scan_commands SET status='expired',finished_at=?
      WHERE device_id=? AND status IN ('pending','claimed') AND expires_at<=?`).bind(now,device.device_id,now).run();
    const pending = await this.db.prepare(`SELECT command_id FROM device_scan_commands
      WHERE device_id=? AND status IN ('pending','claimed') AND expires_at>? LIMIT 1`).bind(device.device_id,now).first();
    if (pending) return { ok: false, error: 'DEVICE_COMMAND_PENDING' };
    const commandId = crypto.randomUUID(), expiresAt = new Date(Date.now() + 90_000).toISOString();
    await this.db.prepare(`INSERT INTO device_scan_commands
      (command_id,device_id,owner_telegram_id,store_id,action,status,created_at,expires_at)
      VALUES(?,?,?,?,?,'pending',?,?)`).bind(commandId,device.device_id,String(ownerTelegramId),storeId,action,now,expiresAt).run();
    return { ok: true, count: 1, commands: [{ commandId, deviceId: device.device_id, deviceName: device.device_name, expiresAt }] };
  }
  async claimDeviceScanCommand(deviceId) {
    const now = nowIso();
    await this.db.prepare(`UPDATE device_scan_commands SET status='expired',finished_at=?
      WHERE device_id=? AND status IN ('pending','claimed') AND expires_at<=?`).bind(now,deviceId,now).run();
    return await this.db.prepare(`UPDATE device_scan_commands SET status='claimed',claimed_at=?
      WHERE command_id=(SELECT command_id FROM device_scan_commands WHERE device_id=? AND status='pending' AND expires_at>?
        ORDER BY created_at ASC LIMIT 1) AND device_id=? AND status='pending'
      RETURNING command_id,store_id,action,expires_at`).bind(now,deviceId,now,deviceId).first();
  }
  async acknowledgeDeviceScanCommand(deviceId, commandId, status, details = {}) {
    if (!['accepted','completed','rejected','failed'].includes(status)) return { ok: false, error: 'DEVICE_COMMAND_STATUS_INVALID' };
    const safe = details && typeof details === 'object' && !Array.isArray(details) ? details : {};
    const now = nowIso();
    const row = await this.db.prepare(`UPDATE device_scan_commands SET status=?,finished_at=?,result_json=?
      WHERE command_id=? AND device_id=? AND status IN ('claimed','accepted') AND expires_at>?
      RETURNING command_id,store_id,action,status`).bind(status,status === 'accepted' ? null : now,JSON.stringify(safe).slice(0,1500),commandId,deviceId,now).first();
    return row ? { ok: true, command: row } : { ok: false, error: 'DEVICE_COMMAND_NOT_CLAIMED_OR_EXPIRED' };
  }
  async updateDeviceScanStatus(deviceId, ownerTelegramId, input) {
    const states = new Set(['idle','starting','running','paused','completed','stopped','rejected','failed']);
    if (!input || input.storeId !== 'trendyol' || !states.has(input.state)) return { ok: false, error: 'DEVICE_SCAN_STATUS_INVALID' };
    const metrics = {};
    for (const key of ['scanned','stored','qualified','steps']) {
      const value = Number(input[key] ?? 0);
      if (!Number.isSafeInteger(value) || value < 0 || value > 100000) return { ok: false, error: 'DEVICE_SCAN_METRIC_INVALID', field: key };
      metrics[key] = value;
    }
    let pageUrl = null;
    if (input.pageUrl) {
      try {
        const url = new URL(input.pageUrl);
        if (url.protocol !== 'https:' || !['www.trendyol.com','trendyol.com'].includes(url.hostname.toLowerCase())) return { ok: false, error: 'DEVICE_SCAN_PAGE_INVALID' };
        pageUrl = url.origin + url.pathname;
      } catch { return { ok: false, error: 'DEVICE_SCAN_PAGE_INVALID' }; }
    }
    const diagnostics = {};
    const sourceDiagnostics = input.diagnostics && typeof input.diagnostics === 'object' && !Array.isArray(input.diagnostics)
      ? input.diagnostics : {};
    for (const key of ['extracted','serverStored','cardNotFound','priceNotFound','otherRejected','discountUnknown','duplicateAnchors','uploadFailed']) {
      const value = Number(sourceDiagnostics[key] ?? 0);
      if (!Number.isSafeInteger(value) || value < 0 || value > 100000) return { ok: false, error: 'DEVICE_SCAN_DIAGNOSTIC_INVALID', field: key };
      diagnostics[key] = value;
    }
    const now = nowIso(), sessionId = typeof input.sessionId === 'string' ? input.sessionId.slice(0,80) : null;
    const lastError = typeof input.lastError === 'string' ? input.lastError.slice(0,180) : null;
    const row = await this.db.prepare(`INSERT INTO device_scan_status
      (device_id,owner_telegram_id,store_id,state,session_id,page_url,scanned,stored,qualified,steps,last_error,diagnostics_json,updated_at)
      SELECT ?,?,'trendyol',?,?,?,?,?,?,?,?,?,? WHERE EXISTS(
        SELECT 1 FROM devices WHERE device_id=? AND owner_telegram_id=? AND status='active' AND expires_at>?)
      ON CONFLICT(device_id) DO UPDATE SET owner_telegram_id=excluded.owner_telegram_id,
        store_id=excluded.store_id,state=excluded.state,session_id=excluded.session_id,page_url=excluded.page_url,
        scanned=excluded.scanned,stored=excluded.stored,qualified=excluded.qualified,steps=excluded.steps,
        last_error=excluded.last_error,diagnostics_json=excluded.diagnostics_json,updated_at=excluded.updated_at RETURNING device_id`)
      .bind(deviceId,String(ownerTelegramId),input.state,sessionId,pageUrl,metrics.scanned,metrics.stored,metrics.qualified,metrics.steps,lastError,JSON.stringify(diagnostics),now,deviceId,String(ownerTelegramId),now).first();
    return row ? { ok: true } : { ok: false, error: 'DEVICE_NOT_FOUND' };
  }
  async listDeviceScanStatuses(ownerTelegramId) {
    const result = await this.db.prepare(`SELECT s.device_id,d.device_name,d.status AS device_status,d.last_seen_at,
      s.store_id,s.state,s.session_id,s.page_url,s.scanned,s.stored,s.qualified,s.steps,s.last_error,s.diagnostics_json,s.updated_at
      FROM device_scan_status s JOIN devices d ON d.device_id=s.device_id
      WHERE s.owner_telegram_id=? ORDER BY s.updated_at DESC LIMIT 10`).bind(String(ownerTelegramId)).all();
    return (result.results ?? []).map(row => ({ ...row, diagnostics: parse(row.diagnostics_json, {}) }));
  }

  async enqueueDeviceBackgroundCommand(ownerTelegramId, action, intervalMinutes = null) {
    const allowed = new Set(['enable','disable','run_now','set_interval']);
    if (!allowed.has(action)) return { ok: false, error: 'BACKGROUND_COMMAND_INVALID' };
    if (action === 'set_interval') {
      const minutes = Number(intervalMinutes);
      if (![15,30,60].includes(minutes)) return { ok: false, error: 'BACKGROUND_INTERVAL_INVALID' };
      intervalMinutes = minutes;
    } else {
      intervalMinutes = null;
    }
    const now = nowIso();
    const device = await this.db.prepare(`SELECT device_id,device_name FROM devices
      WHERE owner_telegram_id=? AND status='active' AND expires_at>?
      ORDER BY COALESCE(last_seen_at,created_at) DESC LIMIT 1`)
      .bind(String(ownerTelegramId),now).first();
    if (!device) return { ok: false, error: 'DEVICE_NOT_PAIRED' };

    await this.db.prepare(`UPDATE device_background_commands SET status='expired',finished_at=?
      WHERE device_id=? AND status IN ('pending','claimed') AND expires_at<=?`)
      .bind(now,device.device_id,now).run();
    const backlog = await this.db.prepare(`SELECT COUNT(*) AS n FROM device_background_commands
      WHERE device_id=? AND status IN ('pending','claimed') AND expires_at>?`)
      .bind(device.device_id,now).first();
    if (Number(backlog?.n ?? 0) >= 20) return { ok: false, error: 'BACKGROUND_COMMAND_BACKLOG_FULL' };

    const commandId = crypto.randomUUID();
    // Background commands survive app closure and intermittent connectivity for seven days.
    const expiresAt = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000).toISOString();
    await this.db.prepare(`INSERT INTO device_background_commands
      (command_id,device_id,owner_telegram_id,action,interval_minutes,status,created_at,expires_at)
      VALUES(?,?,?,?,?,'pending',?,?)`)
      .bind(commandId,device.device_id,String(ownerTelegramId),action,intervalMinutes,now,expiresAt).run();
    return { ok: true, commandId, deviceId: device.device_id, deviceName: device.device_name, expiresAt };
  }

  async claimDeviceBackgroundCommand(deviceId) {
    const now = nowIso();
    const reclaimBefore = new Date(Date.now() - 10 * 60 * 1000).toISOString();
    await this.db.prepare(`UPDATE device_background_commands SET status='expired',finished_at=?
      WHERE device_id=? AND status IN ('pending','claimed') AND expires_at<=?`)
      .bind(now,deviceId,now).run();
    // A worker that died after claiming must not strand the command for its full seven-day expiry.
    // Requeued actions are idempotent; "run_now" is deduplicated by unique WorkManager work.
    await this.db.prepare(`UPDATE device_background_commands SET status='pending',claimed_at=NULL
      WHERE device_id=? AND status='claimed' AND claimed_at<=? AND expires_at>?`)
      .bind(deviceId,reclaimBefore,now).run();
    return await this.db.prepare(`UPDATE device_background_commands SET status='claimed',claimed_at=?
      WHERE command_id=(SELECT command_id FROM device_background_commands
        WHERE device_id=? AND status='pending' AND expires_at>?
        ORDER BY created_at ASC LIMIT 1)
        AND device_id=? AND status='pending'
      RETURNING command_id,action,interval_minutes,expires_at`)
      .bind(now,deviceId,now,deviceId).first();
  }

  async acknowledgeDeviceBackgroundCommand(deviceId, commandId, status, details = {}) {
    if (!['completed','rejected','failed'].includes(status)) {
      return { ok: false, error: 'BACKGROUND_COMMAND_STATUS_INVALID' };
    }
    const safe = details && typeof details === 'object' && !Array.isArray(details) ? details : {};
    const now = nowIso();
    const row = await this.db.prepare(`UPDATE device_background_commands
      SET status=?,finished_at=?,result_json=?
      WHERE command_id=? AND device_id=? AND status='claimed' AND expires_at>?
      RETURNING command_id,action,status`)
      .bind(status,now,JSON.stringify(safe).slice(0,1500),commandId,deviceId,now).first();
    return row ? { ok: true, command: row } : { ok: false, error: 'BACKGROUND_COMMAND_NOT_CLAIMED_OR_EXPIRED' };
  }

  async updateDeviceBackgroundStatus(deviceId, ownerTelegramId, input) {
    const states = new Set(['disabled','scheduled','waiting_for_approved_source','running','completed','failed']);
    const state = String(input?.state ?? '');
    const enabled = input?.enabled === true;
    const intervalMinutes = Number(input?.intervalMinutes ?? 30);
    if (!states.has(state)) return { ok: false, error: 'BACKGROUND_STATE_INVALID' };
    if (![15,30,60].includes(intervalMinutes)) return { ok: false, error: 'BACKGROUND_INTERVAL_INVALID' };
    const lastError = input?.lastError == null ? null : String(input.lastError).slice(0,180);
    const now = nowIso();
    const row = await this.db.prepare(`UPDATE devices SET
      background_enabled=?,background_interval_minutes=?,background_state=?,
      background_last_run_at=CASE WHEN ? IN ('running','completed','failed') THEN ? ELSE background_last_run_at END,
      background_last_error=?,last_seen_at=?
      WHERE device_id=? AND owner_telegram_id=? AND status='active' AND expires_at>?
      RETURNING device_id,device_name,background_enabled,background_interval_minutes,background_state,
        background_last_run_at,background_last_error,last_seen_at`)
      .bind(enabled ? 1 : 0,intervalMinutes,state,state,now,lastError,now,deviceId,String(ownerTelegramId),now).first();
    return row ? { ok: true, status: row } : { ok: false, error: 'DEVICE_NOT_FOUND' };
  }

  async listDeviceBackgroundStatuses(ownerTelegramId) {
    const result = await this.db.prepare(`SELECT device_id,device_name,status AS device_status,last_seen_at,
      background_enabled,background_interval_minutes,background_state,background_last_run_at,background_last_error
      FROM devices WHERE owner_telegram_id=? ORDER BY COALESCE(last_seen_at,created_at) DESC LIMIT 10`)
      .bind(String(ownerTelegramId)).all();
    return result.results ?? [];
  }

  async getDevicePreferences(deviceId) {
    const row = await this.db.prepare(`SELECT d.device_id,d.owner_telegram_id,d.status,d.expires_at,
      p.revision,p.preferences_json,p.updated_at
      FROM devices d LEFT JOIN device_preferences p ON p.device_id=d.device_id
      WHERE d.device_id=? AND d.status='active' AND d.expires_at>?`).bind(deviceId, nowIso()).first();
    if (!row) return null;
    return {
      deviceId: row.device_id,
      revision: Number(row.revision ?? 0),
      preferences: { ...DEFAULT_DEVICE_PREFERENCES, ...parse(row.preferences_json, {}) },
      updatedAt: row.updated_at ?? null,
    };
  }

  async updateDevicePreferences(deviceId, patch, expectedRevision) {
    if (!Number.isSafeInteger(expectedRevision) || expectedRevision < 0) return { ok: false, status: 428, error: 'DEVICE_PREFERENCES_REVISION_REQUIRED' };
    const current = await this.getDevicePreferences(deviceId);
    if (!current) return { ok: false, status: 404, error: 'DEVICE_NOT_FOUND' };
    if (current.revision !== expectedRevision) return { ok: false, status: 409, error: 'DEVICE_PREFERENCES_CONFLICT', currentRevision: current.revision };
    const validated = validateDevicePreferences(patch, current.preferences);
    if (!validated.ok) return { ...validated, status: 400 };
    const updatedAt = nowIso();
    let result;
    if (current.revision === 0) {
      result = await this.db.prepare(`INSERT INTO device_preferences(device_id,revision,preferences_json,updated_at)
        SELECT ?,1,?,? FROM devices WHERE device_id=? AND status='active' AND expires_at>?`).bind(
          deviceId, json(validated.value), updatedAt, deviceId, updatedAt
        ).run();
    } else {
      result = await this.db.prepare(`UPDATE device_preferences SET revision=revision+1,preferences_json=?,updated_at=?
        WHERE device_id=? AND revision=? AND EXISTS(
          SELECT 1 FROM devices WHERE device_id=? AND status='active' AND expires_at>?
        )`).bind(
          json(validated.value), updatedAt, deviceId, expectedRevision, deviceId, updatedAt
        ).run();
    }
    if ((result.meta?.changes ?? 0) !== 1) {
      const latest = await this.getDevicePreferences(deviceId);
      return { ok: false, status: 409, error: 'DEVICE_PREFERENCES_CONFLICT', currentRevision: latest?.revision ?? null };
    }
    return { ok: true, devicePreferences: await this.getDevicePreferences(deviceId) };
  }

  async getDevicePreferencesForOwner(ownerTelegramId, deviceId) {
    const owner = await this.db.prepare('SELECT owner_telegram_id FROM devices WHERE device_id=?').bind(deviceId).first();
    if (!owner || String(owner.owner_telegram_id) !== String(ownerTelegramId)) return null;
    return this.getDevicePreferences(deviceId);
  }

  async updateDevicePreferencesForOwner(ownerTelegramId, deviceId, patch, expectedRevision) {
    const owner = await this.db.prepare('SELECT owner_telegram_id FROM devices WHERE device_id=?').bind(deviceId).first();
    if (!owner || String(owner.owner_telegram_id) !== String(ownerTelegramId)) return { ok: false, status: 404, error: 'DEVICE_NOT_FOUND' };
    return this.updateDevicePreferences(deviceId, patch, expectedRevision);
  }
  async revokeDevice(ownerTelegramId, deviceId) {
    const result = await this.db.prepare(`UPDATE devices SET status='revoked' WHERE owner_telegram_id=? AND device_id=? AND status='active'`).bind(String(ownerTelegramId), deviceId).run();
    return (result.meta?.changes ?? 0) === 1;
  }

  async acquireScanLease({ storeId, linkId, ownerId, ttlSeconds = 30 }) {
    if (!Number.isInteger(ttlSeconds) || ttlSeconds < 5 || ttlSeconds > 600) return { ok: false, error: 'LEASE_TTL_INVALID' };
    const now = new Date(); const nowText = now.toISOString();
    const expires = new Date(now.getTime() + ttlSeconds * 1000).toISOString();
    const lease = await this.db.prepare(`INSERT INTO scan_leases(store_id,link_id,owner_id,fencing_token,expires_at,updated_at)
      VALUES(?,?,?,1,?,?)
      ON CONFLICT(store_id,link_id) DO UPDATE SET
        owner_id=excluded.owner_id,
        fencing_token=CASE WHEN scan_leases.expires_at<=excluded.updated_at THEN scan_leases.fencing_token+1 ELSE scan_leases.fencing_token END,
        expires_at=excluded.expires_at, updated_at=excluded.updated_at
      WHERE scan_leases.expires_at<=excluded.updated_at OR scan_leases.owner_id=excluded.owner_id
      RETURNING fencing_token,expires_at`).bind(storeId, linkId, ownerId, expires, nowText).first();
    return lease ? { ok: true, lease: { storeId, linkId, ownerId, fencingToken: lease.fencing_token, expiresAt: lease.expires_at } } : { ok: false, error: 'LEASE_HELD' };
  }
  async renewScanLease({ storeId, linkId, ownerId, fencingToken, ttlSeconds = 30 }) {
    if (!Number.isInteger(ttlSeconds) || ttlSeconds < 5 || ttlSeconds > 600) return { ok: false, error: 'LEASE_TTL_INVALID' };
    const now = new Date(); const nowText = now.toISOString();
    const expires = new Date(now.getTime() + ttlSeconds * 1000).toISOString();
    const result = await this.db.prepare(`UPDATE scan_leases SET expires_at=?,updated_at=?
      WHERE store_id=? AND link_id=? AND owner_id=? AND fencing_token=? AND expires_at>?
      RETURNING fencing_token,expires_at`).bind(expires, nowText, storeId, linkId, ownerId, fencingToken, nowText).first();
    return result ? { ok: true, lease: { storeId, linkId, ownerId, fencingToken: result.fencing_token, expiresAt: result.expires_at } } : { ok: false, error: 'LEASE_LOST' };
  }
  async releaseScanLease({ storeId, linkId, ownerId, fencingToken }) {
    const result = await this.db.prepare('DELETE FROM scan_leases WHERE store_id=? AND link_id=? AND owner_id=? AND fencing_token=?')
      .bind(storeId, linkId, ownerId, fencingToken).run();
    return { ok: (result.meta?.changes ?? 0) === 1, error: 'LEASE_LOST' };
  }
  async enqueueOutbox({ eventId, idempotencyKey, listingKey = null, payload }) {
    if (!eventId || !idempotencyKey || !payload || typeof payload !== 'object') return { ok: false, error: 'OUTBOX_FIELDS_REQUIRED' };
    const now = nowIso();
    const result = await this.db.prepare(`INSERT OR IGNORE INTO delivery_outbox(event_id,idempotency_key,listing_key,payload_json,state,created_at,updated_at)
      VALUES(?,?,?,?,'pending',?,?)`).bind(eventId, idempotencyKey, listingKey, json(payload), now, now).run();
    return { ok: (result.meta?.changes ?? 0) === 1, duplicate: (result.meta?.changes ?? 0) === 0 };
  }
  async claimOutboxEvent(eventId, workerId, leaseSeconds = 45) {
    if (!eventId || !workerId || !Number.isInteger(leaseSeconds) || leaseSeconds < 5 || leaseSeconds > 600) return { ok: false, error: 'OUTBOX_CLAIM_ARGUMENTS_INVALID' };
    const now = new Date(); const nowText = now.toISOString();
    const leaseExpires = new Date(now.getTime() + leaseSeconds * 1000).toISOString();
    await this.db.prepare(`UPDATE delivery_outbox SET state='uncertain',lease_id=NULL,lease_expires_at=NULL,last_error='CLAIM_LEASE_EXPIRED_RESULT_UNKNOWN',updated_at=?
      WHERE event_id=? AND state='claimed' AND lease_expires_at<=?`).bind(nowText, eventId, nowText).run();
    const row = await this.db.prepare(`UPDATE delivery_outbox SET state='claimed',lease_id=?,lease_expires_at=?,attempts=attempts+1,updated_at=?
      WHERE event_id=? AND state IN ('pending','retry') AND (next_attempt_at IS NULL OR next_attempt_at<=?)
      RETURNING event_id,idempotency_key,listing_key,payload_json,state,attempts,lease_id,lease_expires_at`)
      .bind(workerId, leaseExpires, nowText, eventId, nowText).first();
    if (row) return { ok: true, record: { ...row, payload: parse(row.payload_json, null) } };
    const current = await this.db.prepare('SELECT state,lease_expires_at,next_attempt_at FROM delivery_outbox WHERE event_id=?').bind(eventId).first();
    if (current?.state === 'claimed' && current.lease_expires_at) {
      const delay = Math.max(1, Math.ceil((new Date(current.lease_expires_at).getTime() - Date.now()) / 1000));
      if (delay > 0) return { ok: false, error: 'OUTBOX_LEASE_ACTIVE', retryAfter: delay };
    }
    if (current?.state === 'retry' && current.next_attempt_at) {
      const delay = Math.max(1, Math.ceil((new Date(current.next_attempt_at).getTime() - Date.now()) / 1000));
      if (delay > 0) return { ok: false, error: 'OUTBOX_RETRY_NOT_DUE', retryAfter: delay };
    }
    return { ok: false, error: 'OUTBOX_NOT_CLAIMABLE' };
  }
  async claimOutboxBatch({ workerId, limit = 5, leaseSeconds = 30 }) {
    if (!workerId || !Number.isInteger(limit) || limit < 1 || limit > 20 || !Number.isInteger(leaseSeconds) || leaseSeconds < 5 || leaseSeconds > 600) {
      return { ok: false, error: 'OUTBOX_CLAIM_ARGUMENTS_INVALID' };
    }
    const now = new Date(); const nowText = now.toISOString();
    const leaseExpires = new Date(now.getTime() + leaseSeconds * 1000).toISOString();
    // A timed-out send may already have reached Telegram. Expired claims become uncertain, never auto-resend.
    await this.db.prepare(`UPDATE delivery_outbox SET state='uncertain',lease_id=NULL,lease_expires_at=NULL,last_error='CLAIM_LEASE_EXPIRED_RESULT_UNKNOWN',updated_at=?
      WHERE state='claimed' AND lease_expires_at<=?`).bind(nowText, nowText).run();
    const result = await this.db.prepare(`WITH candidates AS (
        SELECT event_id FROM delivery_outbox WHERE state IN ('pending','retry') AND (next_attempt_at IS NULL OR next_attempt_at<=?)
        ORDER BY created_at ASC LIMIT ?
      )
      UPDATE delivery_outbox SET state='claimed',lease_id=?,lease_expires_at=?,attempts=attempts+1,updated_at=?
      WHERE event_id IN (SELECT event_id FROM candidates) AND state IN ('pending','retry')
      RETURNING event_id,idempotency_key,listing_key,payload_json,state,attempts,lease_id,lease_expires_at`)
      .bind(nowText, limit, workerId, leaseExpires, nowText).all();
    return { ok: true, records: (result.results ?? []).map((item) => ({ ...item, payload: parse(item.payload_json, null) })) };
  }
  async transitionOutbox({ eventId, workerId, nextState, receipt = null, error = null, nextAttemptAt = null }) {
    const allowed = new Set(['sent', 'retry', 'uncertain', 'dead_letter']);
    if (!allowed.has(nextState)) return { ok: false, error: 'OUTBOX_TRANSITION_INVALID' };
    if (nextState === 'sent' && !receipt?.messageId) return { ok: false, error: 'TELEGRAM_RECEIPT_REQUIRED' };
    if (['uncertain', 'retry', 'dead_letter'].includes(nextState) && !error) return { ok: false, error: 'ERROR_REASON_REQUIRED' };
    const now = nowIso();
    const result = await this.db.prepare(`UPDATE delivery_outbox SET state=?,telegram_message_id=?,last_error=?,next_attempt_at=?,lease_id=NULL,lease_expires_at=NULL,updated_at=?
      WHERE event_id=? AND state='claimed' AND lease_id=? AND lease_expires_at>?`)
      .bind(nextState, receipt?.messageId == null ? null : String(receipt.messageId), error, nextAttemptAt, now, eventId, workerId, now).run();
    return { ok: (result.meta?.changes ?? 0) === 1, error: 'OUTBOX_LEASE_LOST' };
  }

  async claimTelegramUpdate(updateId, chatId) {
    const now = nowIso();
    const result = await this.db.prepare(`INSERT OR IGNORE INTO telegram_updates(update_id,status,chat_id,created_at,updated_at)
      VALUES(?,'processing',?,?,?)`).bind(Number(updateId), String(chatId ?? ''), now, now).run();
    return (result.meta?.changes ?? 0) === 1;
  }
  async finishTelegramUpdate(updateId, { status, messageId = null, error = null }) {
    if (!['sent', 'uncertain', 'rejected'].includes(status)) throw new Error('INVALID_TELEGRAM_UPDATE_STATE');
    await this.db.prepare(`UPDATE telegram_updates SET status=?, message_id=?, last_error=?, updated_at=? WHERE update_id=? AND status='processing'`)
      .bind(status, messageId == null ? null : String(messageId), error, nowIso(), Number(updateId)).run();
  }

  async reserveVisibleScanBatch({ sessionId, batchId, deviceId, storeId, pageUrl, productCount, payloadHash, createdAt }) {
    if (!/^[A-Za-z0-9-]{8,80}$/.test(String(sessionId)) || !/^[A-Za-z0-9-]{8,100}$/.test(String(batchId)) ||
        !deviceId || !storeId || !pageUrl || !Number.isInteger(productCount) || productCount < 1 || productCount > 10) {
      return { ok: false, error: 'SCAN_SESSION_INPUT_INVALID' };
    }
    try {
      const results = await this.db.batch([
        this.db.prepare("DELETE FROM scan_sessions WHERE julianday(started_at) < julianday('now','-7 days')"),
        this.db.prepare('INSERT INTO scan_sessions(session_id,device_id,store_id,page_url,product_count,batch_count,started_at,updated_at) VALUES(?,?,?,?,0,0,?,?) ON CONFLICT(session_id) DO NOTHING')
          .bind(sessionId, deviceId, storeId, pageUrl, createdAt, createdAt),
        this.db.prepare('INSERT OR IGNORE INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,payload_hash,state,created_at) VALUES(?,?,?,?,?,?,?,\'reserved\',?)')
          .bind(sessionId, batchId, deviceId, storeId, pageUrl, productCount, payloadHash, createdAt),
      ]);
      const inserted = Number(results[2]?.meta?.changes ?? 0);
      if (inserted === 0) {
        const existing = await this.db.prepare('SELECT device_id,store_id,page_url,product_count,payload_hash,state FROM scan_session_batches WHERE session_id=? AND batch_id=?')
          .bind(sessionId,batchId).first();
        if (existing && existing.device_id === deviceId && existing.store_id === storeId && existing.page_url === pageUrl &&
            Number(existing.product_count) === productCount && existing.payload_hash === payloadHash) {
          if (existing.state === 'completed') return { ok: true, duplicate: true };
          return { ok: true, duplicate: false, retry: true };
        }
        return { ok: false, error: 'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT' };
      }
      const session = await this.db.prepare('SELECT product_count,batch_count FROM scan_sessions WHERE session_id=? AND device_id=?')
        .bind(sessionId,deviceId).first();
      if (!session) return { ok: false, error: 'SCAN_SESSION_NOT_FOUND' };
      return { ok: true, duplicate: false, productCount: Number(session.product_count), batchCount: Number(session.batch_count) };
    } catch (error) {
      if (String(error?.message ?? error).includes('SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT')) {
        return { ok: false, error: 'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT' };
      }
      throw error;
    }
  }
  async markVisibleScanBatchCompleted({ sessionId, batchId, deviceId, payloadHash }) {
    const result = await this.db.prepare("UPDATE scan_session_batches SET state='completed' WHERE session_id=? AND batch_id=? AND device_id=? AND payload_hash=? AND state='reserved'")
      .bind(sessionId,batchId,deviceId,payloadHash).run();
    if (Number(result?.meta?.changes ?? 0) > 0) return { ok: true };
    const existing = await this.db.prepare('SELECT state,payload_hash,device_id FROM scan_session_batches WHERE session_id=? AND batch_id=?')
      .bind(sessionId,batchId).first();
    return existing && existing.state === 'completed' && existing.payload_hash === payloadHash && existing.device_id === deviceId
      ? { ok: true, duplicate: true } : { ok: false, error: 'SCAN_BATCH_COMPLETION_CONFLICT' };
  }
  async getPriceHistoryForListings(listingKeys, sinceIso) {
    if (!Array.isArray(listingKeys) || listingKeys.length < 1 || listingKeys.length > 10) return [];
    const placeholders = listingKeys.map(() => '?').join(',');
    const result = await this.db.prepare(`
      WITH ranked AS (
        SELECT l.listing_key,l.store_id,l.listing_id,l.seller_key,l.variant_key,l.condition_key,l.currency,l.price_basis,
          p.price_minor,p.observed_at,p.confirmed,p.observation_id,
          ROW_NUMBER() OVER (PARTITION BY l.listing_key ORDER BY p.observed_at DESC,p.observation_id DESC) AS latest_rank,
          ROW_NUMBER() OVER (PARTITION BY l.listing_key ORDER BY p.price_minor DESC,p.observed_at DESC,p.observation_id DESC) AS highest_rank
        FROM price_observations p JOIN listings l ON l.listing_key=p.listing_key
        WHERE p.listing_key IN (${placeholders}) AND p.confirmed=1 AND p.observed_at>=?
      )
      SELECT * FROM ranked WHERE latest_rank=1 OR highest_rank=1
    `).bind(...listingKeys, sinceIso).all();
    return (result.results ?? []).map((row) => ({
      listingKey: row.listing_key, storeId: row.store_id, listingId: row.listing_id, sellerKey: row.seller_key,
      variantKey: row.variant_key, condition: row.condition_key, currency: row.currency, priceBasis: row.price_basis,
      priceMinor: Number(row.price_minor), observedAt: Date.parse(row.observed_at), confirmed: Boolean(row.confirmed),
    }));
  }
  async persistScannedObservations(rows, ownerTelegramId = null) {
    if (!Array.isArray(rows) || rows.length < 1 || rows.length > 10) return { ok: false, error: 'SCAN_BATCH_SIZE_INVALID' };
    const statements = [];
    const observationStatementIndexes = [];
    for (const row of rows) {
      statements.push(this.db.prepare('INSERT INTO listings(listing_key,store_id,listing_id,seller_key,variant_key,condition_key,currency,price_basis,title,canonical_url,image_url,first_seen_at,last_seen_at,parser_version,evidence_hash) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(listing_key) DO UPDATE SET title=excluded.title,canonical_url=excluded.canonical_url,image_url=COALESCE(excluded.image_url,listings.image_url),last_seen_at=MAX(listings.last_seen_at,excluded.last_seen_at),parser_version=excluded.parser_version,evidence_hash=excluded.evidence_hash')
        .bind(row.listingKey,row.storeId,row.listingId,row.sellerKey,row.variantKey,row.condition,row.currency,row.priceBasis,
          row.title,row.productUrl,row.imageUrl,row.observedAt,row.observedAt,row.parserVersion,row.evidenceHash));
      // Keep unchanged price snapshots sparse: record a repeated price at most once per six hours.
      // A changed price is still recorded immediately, preserving useful history while limiting D1 writes.
      observationStatementIndexes.push(statements.length);
      statements.push(this.db.prepare('INSERT OR IGNORE INTO price_observations(observation_id,listing_key,observed_at,price_minor,currency,price_basis,confirmed,evidence_json,parser_version) SELECT ?,?,?,?,?,?,?,?,? WHERE NOT EXISTS (SELECT 1 FROM price_observations WHERE listing_key=? AND price_minor=? AND currency=? AND price_basis=? AND julianday(observed_at)>=julianday(?)-0.25)')
        .bind(row.observationId,row.listingKey,row.observedAt,row.currentPriceMinor,row.currency,row.priceBasis,
          row.confirmed ? 1 : 0,json(row.evidence),row.parserVersion,
          row.listingKey,row.currentPriceMinor,row.currency,row.priceBasis,row.observedAt));
      if (ownerTelegramId != null) {
        statements.push(this.db.prepare(`INSERT OR IGNORE INTO personal_listing_state(owner_telegram_id,listing_key,status,is_favorite,alerts_enabled,created_at,updated_at)
          VALUES(?,?,'active',0,1,?,?)`).bind(String(ownerTelegramId), row.listingKey, row.observedAt, row.observedAt));
      }
    }
    const results = await this.db.batch(statements);
    const inserted = observationStatementIndexes.reduce((total, index) => total + Number(results[index]?.meta?.changes ?? 0), 0);
    return { ok: true, listings: rows.length, observationsInserted: inserted };
  }
  async getLinks(storeId) {
    const result = await this.db.prepare('SELECT * FROM search_links WHERE store_id=? ORDER BY sort_order ASC, created_at ASC').bind(storeId).all();
    return (result.results ?? []).map((r) => ({ linkId: r.link_id, storeId: r.store_id, url: r.url, label: r.label, enabled: Boolean(r.enabled), sortOrder: r.sort_order, pageType: r.page_type, state: r.state }));
  }
  async getDeviceLinkCursor(deviceId, storeId) {
    if (typeof storeId !== 'string' || !/^[a-z][a-z0-9_]{2,39}$/.test(storeId)) return { ok: false, error: 'INVALID_STORE_ID' };
    const list = await this.db.prepare('SELECT link_id FROM search_links WHERE store_id=? AND enabled=1 ORDER BY sort_order ASC,created_at ASC').bind(storeId).all();
    const links = list.results ?? [];
    const cursor = await this.db.prepare('SELECT last_link_id,cycle_count,updated_at FROM device_link_cursors WHERE device_id=? AND store_id=?').bind(deviceId,storeId).first();
    const index = cursor?.last_link_id ? links.findIndex((item) => item.link_id === cursor.last_link_id) : -1;
    return { ok: true, storeId, position: index < 0 ? 0 : index + 1, total: links.length,
      cycleCount: Number(cursor?.cycle_count ?? 0), lastLinkId: cursor?.last_link_id ?? null, updatedAt: cursor?.updated_at ?? null };
  }
  async advanceDeviceLinkCursor(deviceId, storeId, currentUrl = null) {
    if (!await this.get(storeId)) return { ok: false, error: 'STORE_NOT_FOUND' };
    const list = await this.db.prepare('SELECT link_id,url,label FROM search_links WHERE store_id=? AND enabled=1 ORDER BY sort_order ASC,created_at ASC').bind(storeId).all();
    const links = list.results ?? [];
    if (!links.length) return { ok: false, error: 'NO_ENABLED_LINKS' };
    const cursor = await this.db.prepare('SELECT last_link_id,cycle_count FROM device_link_cursors WHERE device_id=? AND store_id=?').bind(deviceId,storeId).first();
    const searchKey = (value) => {
      try {
        const url = new URL(value);
        const query = [...url.searchParams.entries()]
          .filter(([key]) => !['pi','page','pageno','utm_source','utm_medium','utm_campaign'].includes(key.toLowerCase()))
          .sort(([ak,av],[bk,bv]) => ak.localeCompare(bk) || av.localeCompare(bv))
          .map(([key,value]) => key + '=' + value).join('&');
        return url.origin.toLowerCase() + url.pathname + '?' + query;
      } catch { return ''; }
    };
    const pageCurrent = typeof currentUrl === 'string' && currentUrl.length <= 2048
      ? links.findIndex((item) => searchKey(item.url) === searchKey(currentUrl) && searchKey(currentUrl) !== '')
      : -1;
    const savedCurrent = cursor?.last_link_id ? links.findIndex((item) => item.link_id === cursor.last_link_id) : -1;
    const current = pageCurrent >= 0 ? pageCurrent : savedCurrent;
    const next = current < 0 ? 0 : (current + 1) % links.length;
    const wrapped = current >= 0 && next === 0;
    const cycleCount = Number(cursor?.cycle_count ?? 0) + (wrapped ? 1 : 0), link = links[next], now = nowIso();
    await this.db.prepare(`INSERT INTO device_link_cursors(device_id,store_id,last_link_id,cycle_count,updated_at)
      VALUES(?,?,?,?,?) ON CONFLICT(device_id,store_id) DO UPDATE SET
      last_link_id=excluded.last_link_id,cycle_count=excluded.cycle_count,updated_at=excluded.updated_at`)
      .bind(deviceId,storeId,link.link_id,cycleCount,now).run();
    return { ok: true, storeId, linkId: link.link_id, url: link.url, label: link.label, position: next + 1, total: links.length, cycleCount, wrapped };
  }
  async addLink({ storeId, url: rawUrl, label }) {
    const store = await this.get(storeId);
    if (!store) return { ok: false, error: 'STORE_NOT_FOUND' };
    if (typeof rawUrl !== 'string' || rawUrl.length > 2048) return { ok: false, error: 'INVALID_URL' };
    let url;
    try { url = new URL(rawUrl); } catch { return { ok: false, error: 'INVALID_URL' }; }
    if (url.protocol !== 'https:' || url.username || url.password || (url.port && url.port !== '443')) return { ok: false, error: 'UNSAFE_URL' };
    const originAllowed = store.origins.some((origin) => {
      try { return new URL(origin).hostname.toLowerCase() === url.hostname.toLowerCase(); } catch { return false; }
    });
    if (!originAllowed) return { ok: false, error: 'URL_STORE_MISMATCH' };
    const count = await this.db.prepare('SELECT COUNT(*) AS count FROM search_links WHERE store_id=?').bind(storeId).first();
    if ((count?.count ?? 0) >= store.settings.maxLinks) return { ok: false, error: 'MAX_LINKS_REACHED' };
    url.hash = '';
    const normalizedUrl = url.toString();
    const linkId = crypto.randomUUID(); const now = nowIso();
    const labelValue = typeof label === 'string' && label.trim() ? label.trim().slice(0, 100) : url.pathname;
    const state = store.readiness === 'SCAN_READY' ? 'ROUTE_REVIEW_REQUIRED' : store.readiness;
    try {
      await this.db.prepare(`INSERT INTO search_links(link_id,store_id,url,normalized_url,label,enabled,sort_order,page_type,state,created_at,updated_at)
        VALUES(?,?,?,?,?,1,?, 'unknown', ?, ?, ?)`)
        .bind(linkId, storeId, normalizedUrl, normalizedUrl, labelValue, count?.count ?? 0, state, now, now).run();
    } catch { return { ok: false, error: 'DUPLICATE_LINK' }; }
    return { ok: true, link: { linkId, storeId, url: normalizedUrl, label: labelValue, enabled: true, sortOrder: count?.count ?? 0, pageType: 'unknown', state } };
  }
  async setLinkEnabled(linkId, enabled) {
    if (typeof enabled !== 'boolean') return { ok: false, error: 'BOOLEAN_ENABLED_REQUIRED' };
    const result = await this.db.prepare('UPDATE search_links SET enabled=?, updated_at=? WHERE link_id=?')
      .bind(enabled ? 1 : 0, nowIso(), linkId).run();
    if ((result.meta?.changes ?? 0) !== 1) return { ok: false, error: 'LINK_NOT_FOUND' };
    return { ok: true };
  }
  async deleteLink(linkId) {
    const result = await this.db.prepare('DELETE FROM search_links WHERE link_id=?').bind(linkId).run();
    return (result.meta?.changes ?? 0) === 1;
  }
  async reorderLinks(storeId, linkIds) {
    if (!Array.isArray(linkIds) || linkIds.length > 500 || new Set(linkIds).size !== linkIds.length) return { ok: false, error: 'INVALID_ORDER' };
    const current = await this.getLinks(storeId);
    if (current.length !== linkIds.length || current.some((x) => !linkIds.includes(x.linkId))) return { ok: false, error: 'ORDER_MISMATCH' };
    const statements = linkIds.map((id, index) => this.db.prepare('UPDATE search_links SET sort_order=?, updated_at=? WHERE store_id=? AND link_id=?').bind(index, nowIso(), storeId, id));
    await this.db.batch(statements);
    return { ok: true, links: await this.getLinks(storeId) };
  }

  async addCustomProfile({ id, name, origins }) {
    if (typeof id !== 'string' || !/^[a-z][a-z0-9_]{2,39}$/.test(id)) return { ok: false, error: 'INVALID_STORE_ID' };
    if (typeof name !== 'string' || !name.trim() || name.length > 80) return { ok: false, error: 'INVALID_STORE_NAME' };
    if (!Array.isArray(origins) || origins.length < 1 || origins.length > 10) return { ok: false, error: 'INVALID_ORIGINS' };
    const normalized = [];
    for (const origin of origins) {
      let url;
      try { url = new URL(origin); } catch { return { ok: false, error: 'INVALID_ORIGIN' }; }
      if (url.protocol !== 'https:' || url.username || url.password || url.pathname !== '/' || url.search || url.hash || (url.port && url.port !== '443')) return { ok: false, error: 'INVALID_ORIGIN' };
      normalized.push(url.origin);
    }
    if (new Set(normalized).size !== normalized.length) return { ok: false, error: 'DUPLICATE_ORIGIN' };
    const exists = await this.get(id, true);
    if (exists) return { ok: false, error: 'STORE_ALREADY_EXISTS' };
    // Archived profiles keep ownership of their origins too. Otherwise a second
    // profile could claim the domain and make restoring the first ambiguous.
    const existingProfiles = await this.list(true);
    const occupied = new Set(existingProfiles.flatMap((profile) => profile.origins ?? []));
    if (normalized.some((origin) => occupied.has(origin))) return { ok: false, error: 'ORIGIN_ALREADY_REGISTERED' };
    const schema = { id, name: name.trim(), origins: normalized, readiness: 'BROWSE_ONLY', adapterId: null, adapterVersion: null, supportedModes: [], configurationModes: ['advertised_discount', 'price_history_drop'], defaultMode: 'price_history_drop', storeFields: [], routeRules: [], country: 'TR', currency: 'TRY' };
    const settings = defaultSettingsFor(schema);
    const now = nowIso();
    try {
      await this.db.prepare(`INSERT INTO store_profiles(store_id,name,origins_json,readiness,adapter_id,adapter_version,supported_modes_json,schema_json,settings_json,settings_version,archived,created_at,updated_at)
        VALUES(?,?,?,'BROWSE_ONLY',NULL,NULL,'[]',?,?,1,0,?,?)`)
        .bind(id, schema.name, json(normalized), json(schema), json(settings), now, now).run();
    } catch { return { ok: false, error: 'STORE_ALREADY_EXISTS' }; }
    return { ok: true, profile: await this.get(id) };
  }
  async dashboardSummary() {
    const queries = await Promise.all([
      this.db.prepare("SELECT COUNT(*) AS n FROM store_profiles WHERE archived=0").first(),
      this.db.prepare("SELECT COUNT(*) AS n FROM store_profiles WHERE archived=0 AND readiness='SCAN_READY'").first(),
      this.db.prepare("SELECT COUNT(*) AS n FROM search_links").first(),
      this.db.prepare("SELECT COUNT(*) AS n FROM search_links WHERE enabled=1").first(),
      this.db.prepare("SELECT COUNT(*) AS n FROM listings").first(),
      this.db.prepare("SELECT COUNT(*) AS n FROM price_observations").first(),
      this.db.prepare("SELECT COUNT(*) AS n FROM price_observations WHERE confirmed=1").first(),
      this.db.prepare("SELECT state,COUNT(*) AS n FROM delivery_outbox GROUP BY state").all(),
      this.db.prepare("SELECT COUNT(*) AS n FROM event_log").first(),
    ]);
    const outbox = Object.fromEntries((queries[7].results ?? []).map((x) => [x.state, Number(x.n ?? 0)]));
    return {
      stores: Number(queries[0]?.n ?? 0), scanReadyStores: Number(queries[1]?.n ?? 0),
      links: Number(queries[2]?.n ?? 0), enabledLinks: Number(queries[3]?.n ?? 0),
      listings: Number(queries[4]?.n ?? 0), observations: Number(queries[5]?.n ?? 0),
      confirmedObservations: Number(queries[6]?.n ?? 0), outbox,
      events: Number(queries[8]?.n ?? 0),
      scannerConfigured: false,
      scannerStatus: 'ANDROID_VISIBLE_PAGE_ONLY',
      androidVisiblePageScanner: true,
      generatedAt: nowIso(),
    };
  }

  async observeAlertCycle({ ownerTelegramId, listingKey, priceMinor, observedAt, qualifying, rearmRisePercent = 2, repeatDropPercent = 2 }) {
    if (!ownerTelegramId || !listingKey || !Number.isSafeInteger(priceMinor) || priceMinor <= 0) {
      return { action: 'ignore', reason: 'ALERT_CYCLE_ARGUMENTS_INVALID' };
    }
    const preference = await this.db.prepare(`SELECT alerts_enabled FROM personal_listing_state WHERE owner_telegram_id=? AND listing_key=?`)
      .bind(String(ownerTelegramId), listingKey).first();
    const canAlert = qualifying && Number(preference?.alerts_enabled ?? 1) === 1;
    const row = await this.db.prepare(`SELECT cycle_number,phase,last_sent_price_minor,peak_price_minor,last_sent_at,armed_at
      FROM listing_alert_cycles WHERE owner_telegram_id=? AND listing_key=?`).bind(String(ownerTelegramId), listingKey).first();
    if (!row && !qualifying) return { action: 'ignore', reason: 'NOT_QUALIFIED_YET', cycleNumber: 1 };
    const state = row ? {
      cycleNumber: Number(row.cycle_number), phase: row.phase,
      lastSentPriceMinor: Number(row.last_sent_price_minor), peakPriceMinor: Number(row.peak_price_minor),
      lastSentAt: row.last_sent_at, armedAt: row.armed_at,
    } : null;
    const decision = advanceAlertCycle(state, priceMinor, canAlert, {
      rearmRisePercent, repeatDropPercent, observedAt,
    });
    if (decision.action === 'armed' || (decision.nextState && decision.action === 'ignore')) {
      const next = decision.nextState;
      await this.db.prepare(`UPDATE listing_alert_cycles SET phase=?,peak_price_minor=?,armed_at=?,updated_at=?
        WHERE owner_telegram_id=? AND listing_key=? AND cycle_number=? AND phase=?`)
        .bind(next.phase, next.peakPriceMinor, next.armedAt, nowIso(), String(ownerTelegramId), listingKey,
          state.cycleNumber, state.phase).run();
    }
    return { ...decision, cycleNumber: decision.cycleNumber ?? state?.cycleNumber ?? 1 };
  }

  async commitAlertCycle({ ownerTelegramId, listingKey, priceMinor, cycleNumber, observedAt, alertType, referencePriceMinor = null }) {
    if (!ownerTelegramId || !listingKey || !Number.isSafeInteger(priceMinor) || priceMinor <= 0 ||
        !Number.isSafeInteger(cycleNumber) || cycleNumber < 1) return { ok: false, error: 'ALERT_CYCLE_ARGUMENTS_INVALID' };
    const now = nowIso();
    const sent = createSentAlertCycle(priceMinor, cycleNumber, observedAt);
    if (cycleNumber === 1) {
      await this.db.prepare(`INSERT OR IGNORE INTO listing_alert_cycles(owner_telegram_id,listing_key,cycle_number,phase,last_sent_price_minor,peak_price_minor,last_sent_at,armed_at,updated_at)
        VALUES(?,?,1,'waiting_rise',?,?,?,NULL,?)`)
        .bind(String(ownerTelegramId), listingKey, sent.lastSentPriceMinor, sent.peakPriceMinor, sent.lastSentAt, now).run();
    } else {
      const updated = await this.db.prepare(`UPDATE listing_alert_cycles SET cycle_number=?,phase='waiting_rise',last_sent_price_minor=?,peak_price_minor=?,last_sent_at=?,armed_at=NULL,updated_at=?
        WHERE owner_telegram_id=? AND listing_key=? AND cycle_number=? AND phase='armed'`)
        .bind(cycleNumber, sent.lastSentPriceMinor, sent.peakPriceMinor, sent.lastSentAt, now,
          String(ownerTelegramId), listingKey, cycleNumber - 1).run();
      if (Number(updated?.meta?.changes ?? 0) !== 1) {
        const existing = await this.db.prepare(`SELECT cycle_number FROM listing_alert_cycles WHERE owner_telegram_id=? AND listing_key=?`)
          .bind(String(ownerTelegramId), listingKey).first();
        if (Number(existing?.cycle_number ?? 0) < cycleNumber) return { ok: false, error: 'ALERT_CYCLE_STATE_CONFLICT' };
      }
    }
    await this.db.prepare(`INSERT OR IGNORE INTO listing_alert_history(alert_history_id,owner_telegram_id,listing_key,cycle_number,alert_type,sent_price_minor,reference_price_minor,observed_at,created_at)
      VALUES(?,?,?,?,?,?,?,?,?)`).bind(crypto.randomUUID(), String(ownerTelegramId), listingKey, cycleNumber,
        String(alertType ?? 'PRICE_ALERT').slice(0, 40), priceMinor, referencePriceMinor, observedAt, now).run();
    return { ok: true, cycleNumber };
  }


  async listPersonalListings(ownerTelegramId, { storeId = null, status = 'active', favorite = null, discoveredAfter = null, limit = 100, cursor = null } = {}) {
    const safeLimit = Math.max(1, Math.min(100, Math.floor(Number(limit) || 100)));
    if (!['active','archived','all'].includes(status)) throw new Error('PERSONAL_LISTING_STATUS_INVALID');
    const clauses = ['ps.owner_telegram_id=?'];
    const binds = [String(ownerTelegramId)];
    if (status !== 'all') { clauses.push('ps.status=?'); binds.push(status); }
    if (storeId) { clauses.push('l.store_id=?'); binds.push(storeId); }
    if (favorite != null) { clauses.push('ps.is_favorite=?'); binds.push(favorite ? 1 : 0); }
    if (discoveredAfter != null) {
      const discoveredAfterMs = Date.parse(String(discoveredAfter));
      if (!Number.isFinite(discoveredAfterMs)) throw new Error('PERSONAL_LISTING_DISCOVERY_DATE_INVALID');
      // "New" means either a never-before-seen listing or a verified second-cycle price drop.
      // Filter before keyset pagination so older listings reactivated by a repeat drop are not lost.
      clauses.push(`(ps.created_at >= ? OR EXISTS (
        SELECT 1 FROM listing_alert_history ah
        WHERE ah.owner_telegram_id=ps.owner_telegram_id AND ah.listing_key=l.listing_key
          AND ah.cycle_number >= 2 AND ah.alert_type='PRICE_DROP' AND ah.created_at >= ?
      ))`);
      const cutoff = new Date(discoveredAfterMs).toISOString();
      binds.push(cutoff, cutoff);
    }
    if (cursor != null) {
      const decoded = decodePersonalCursor(cursor);
      if (!decoded || ![0, 1].includes(decoded.favorite) ||
          typeof decoded.lastSeenAt !== 'string' || typeof decoded.listingKey !== 'string' ||
          !decoded.listingKey || decoded.listingKey.length > 1024) throw new Error('PERSONAL_LISTING_CURSOR_INVALID');
      clauses.push('(ps.is_favorite < ? OR (ps.is_favorite = ? AND (l.last_seen_at < ? OR (l.last_seen_at = ? AND l.listing_key > ?))))');
      binds.push(decoded.favorite, decoded.favorite, decoded.lastSeenAt, decoded.lastSeenAt, decoded.listingKey);
    }
    const sql = `SELECT l.listing_key,l.store_id,l.listing_id,l.seller_key,l.variant_key,l.condition_key,l.currency,l.price_basis,
        l.title,l.canonical_url,
        COALESCE(NULLIF(l.image_url,''),(SELECT json_extract(p.evidence_json,'$.imageUrl') FROM price_observations p
          WHERE p.listing_key=l.listing_key AND json_extract(p.evidence_json,'$.imageUrl') IS NOT NULL
          ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1)) AS image_url,
        l.first_seen_at,l.last_seen_at,ps.created_at AS personal_first_seen_at,ps.status,ps.is_favorite,ps.alerts_enabled,ps.archived_at,
        (SELECT p.price_minor FROM price_observations p WHERE p.listing_key=l.listing_key AND p.confirmed=1 ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1) AS latest_price_minor,
        (SELECT p.observed_at FROM price_observations p WHERE p.listing_key=l.listing_key AND p.confirmed=1 ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1) AS latest_observed_at,
        (SELECT MIN(current_price.observed_at) FROM price_observations current_price
          WHERE current_price.listing_key=l.listing_key AND current_price.confirmed=1
            AND current_price.price_minor = (SELECT latest.price_minor FROM price_observations latest
              WHERE latest.listing_key=l.listing_key AND latest.confirmed=1
              ORDER BY latest.observed_at DESC,latest.observation_id DESC LIMIT 1)
            AND current_price.observed_at > COALESCE((
              SELECT previous_price.observed_at FROM price_observations previous_price
              WHERE previous_price.listing_key=l.listing_key AND previous_price.confirmed=1
                AND previous_price.price_minor != (SELECT newest.price_minor FROM price_observations newest
                  WHERE newest.listing_key=l.listing_key AND newest.confirmed=1
                  ORDER BY newest.observed_at DESC,newest.observation_id DESC LIMIT 1)
                AND previous_price.observed_at < (SELECT newest_time.observed_at FROM price_observations newest_time
                  WHERE newest_time.listing_key=l.listing_key AND newest_time.confirmed=1
                  ORDER BY newest_time.observed_at DESC,newest_time.observation_id DESC LIMIT 1)
              ORDER BY previous_price.observed_at DESC,previous_price.observation_id DESC LIMIT 1
            ), '')
        ) AS latest_price_changed_at,
        (SELECT p.price_minor FROM price_observations p WHERE p.listing_key=l.listing_key AND p.confirmed=1
          AND p.price_minor != (SELECT latest.price_minor FROM price_observations latest WHERE latest.listing_key=l.listing_key AND latest.confirmed=1 ORDER BY latest.observed_at DESC,latest.observation_id DESC LIMIT 1)
          ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1) AS previous_price_minor,
        (SELECT json_extract(p.evidence_json,'$.referencePriceMinor') FROM price_observations p WHERE p.listing_key=l.listing_key AND p.confirmed=1 ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1) AS reference_price_minor,
        (SELECT json_extract(p.evidence_json,'$.advertisedDiscountPercent') FROM price_observations p WHERE p.listing_key=l.listing_key AND p.confirmed=1 ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1) AS advertised_discount_percent,
        (SELECT p.confirmed FROM price_observations p WHERE p.listing_key=l.listing_key ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1) AS latest_confirmed,
        (SELECT c.cycle_number FROM listing_alert_cycles c WHERE c.owner_telegram_id=ps.owner_telegram_id AND c.listing_key=l.listing_key) AS alert_cycle_number,
        (SELECT c.phase FROM listing_alert_cycles c WHERE c.owner_telegram_id=ps.owner_telegram_id AND c.listing_key=l.listing_key) AS alert_cycle_phase,
        (SELECT ah.created_at FROM listing_alert_history ah WHERE ah.owner_telegram_id=ps.owner_telegram_id
          AND ah.listing_key=l.listing_key AND ah.cycle_number >= 2 AND ah.alert_type='PRICE_DROP'
          ORDER BY ah.cycle_number DESC,ah.created_at DESC LIMIT 1) AS latest_alert_at,
        (SELECT ah.cycle_number FROM listing_alert_history ah WHERE ah.owner_telegram_id=ps.owner_telegram_id
          AND ah.listing_key=l.listing_key AND ah.cycle_number >= 2 AND ah.alert_type='PRICE_DROP'
          ORDER BY ah.cycle_number DESC,ah.created_at DESC LIMIT 1) AS latest_alert_cycle_number,
        (SELECT ah.alert_type FROM listing_alert_history ah WHERE ah.owner_telegram_id=ps.owner_telegram_id
          AND ah.listing_key=l.listing_key AND ah.cycle_number >= 2 AND ah.alert_type='PRICE_DROP'
          ORDER BY ah.cycle_number DESC,ah.created_at DESC LIMIT 1) AS latest_alert_type
      FROM personal_listing_state ps JOIN listings l ON l.listing_key=ps.listing_key
      WHERE ${clauses.join(' AND ')} ORDER BY ps.is_favorite DESC,l.last_seen_at DESC,l.listing_key ASC LIMIT ?`;
    binds.push(safeLimit + 1);
    const result = await this.db.prepare(sql).bind(...binds).all();
    const rawRows = result.results ?? [];
    const hasMore = rawRows.length > safeLimit;
    const rows = hasMore ? rawRows.slice(0, safeLimit) : rawRows;
    const listings = rows.map((row) => {
      const current = row.latest_price_minor == null ? null : Number(row.latest_price_minor);
      const previous = row.previous_price_minor == null ? null : Number(row.previous_price_minor);
      const reference = row.reference_price_minor == null ? null : Number(row.reference_price_minor);
      const discount = current != null && reference != null && reference > current
        ? (reference - current) / reference * 100 : null;
      return {
        listingKey: row.listing_key, storeId: row.store_id, listingId: row.listing_id,
        sellerKey: row.seller_key, variantKey: row.variant_key, conditionKey: row.condition_key,
        currency: row.currency, priceBasis: row.price_basis, title: row.title,
        url: row.canonical_url, imageUrl: row.image_url, firstSeenAt: row.first_seen_at,
        personalFirstSeenAt: row.personal_first_seen_at ?? row.first_seen_at,
        lastSeenAt: row.last_seen_at, status: row.status, favorite: Boolean(row.is_favorite),
        alertsEnabled: Boolean(row.alerts_enabled), archivedAt: row.archived_at ?? null,
        latestPriceMinor: current, previousPriceMinor: previous, referencePriceMinor: reference,
        advertisedDiscountPercent: row.advertised_discount_percent == null ? null : Number(row.advertised_discount_percent),
        calculatedDiscountPercent: discount, latestObservedAt: row.latest_observed_at ?? null,
        latestPriceChangedAt: row.latest_price_changed_at ?? null,
        latestConfirmed: row.latest_confirmed == null ? null : Boolean(row.latest_confirmed),
        alertCycleNumber: row.alert_cycle_number == null ? 0 : Number(row.alert_cycle_number),
        alertCyclePhase: row.alert_cycle_phase ?? null,
        latestAlertAt: row.latest_alert_at ?? null,
        latestAlertCycleNumber: row.latest_alert_cycle_number == null ? 0 : Number(row.latest_alert_cycle_number),
        latestAlertType: row.latest_alert_type ?? null,
      };
    });
    const last = rows.at(-1);
    Object.defineProperty(listings, 'nextCursor', { value: hasMore && last ? encodePersonalCursor({
      favorite: Number(last.is_favorite) ? 1 : 0,
      lastSeenAt: String(last.last_seen_at), listingKey: String(last.listing_key),
    }) : null, enumerable: false });
    return listings;
  }

  async updatePersonalListing(ownerTelegramId, listingKey, patch) {
    if (!patch || typeof patch !== 'object' || Array.isArray(patch) ||
        Object.keys(patch).some((key) => !['status','favorite','alertsEnabled'].includes(key)) || Object.keys(patch).length === 0) {
      return { ok: false, error: 'PERSONAL_LISTING_PATCH_INVALID' };
    }
    if (patch.status != null && !['active','archived'].includes(patch.status)) return { ok: false, error: 'PERSONAL_LISTING_STATUS_INVALID' };
    if (patch.favorite != null && typeof patch.favorite !== 'boolean') return { ok: false, error: 'PERSONAL_LISTING_FAVORITE_INVALID' };
    if (patch.alertsEnabled != null && typeof patch.alertsEnabled !== 'boolean') return { ok: false, error: 'PERSONAL_LISTING_ALERTS_INVALID' };
    const current = await this.db.prepare('SELECT status,is_favorite,alerts_enabled FROM personal_listing_state WHERE owner_telegram_id=? AND listing_key=?')
      .bind(String(ownerTelegramId), listingKey).first();
    if (!current) return { ok: false, error: 'PERSONAL_LISTING_NOT_FOUND' };
    const status = patch.status ?? current.status;
    const favorite = patch.favorite == null ? Number(current.is_favorite) : (patch.favorite ? 1 : 0);
    const alerts = status === 'archived'
      ? 0
      : (patch.alertsEnabled == null ? Number(current.alerts_enabled) : (patch.alertsEnabled ? 1 : 0));
    const archivedAt = status === 'archived' ? (current.status === 'archived' ? undefined : nowIso()) : null;
    const sql = archivedAt === undefined
      ? `UPDATE personal_listing_state SET status=?,is_favorite=?,alerts_enabled=?,updated_at=? WHERE owner_telegram_id=? AND listing_key=?`
      : `UPDATE personal_listing_state SET status=?,is_favorite=?,alerts_enabled=?,archived_at=?,updated_at=? WHERE owner_telegram_id=? AND listing_key=?`;
    const args = archivedAt === undefined
      ? [status,favorite,alerts,nowIso(),String(ownerTelegramId),listingKey]
      : [status,favorite,alerts,archivedAt,nowIso(),String(ownerTelegramId),listingKey];
    await this.db.prepare(sql).bind(...args).run();
    return { ok: true, status, favorite: Boolean(favorite), alertsEnabled: Boolean(alerts), archivedAt };
  }


  async getPersonalPriceHistory(ownerTelegramId, listingKey, { days = 180, limit = 500, cursor = null } = {}) {
    const owned = await this.db.prepare(`SELECT l.price_basis FROM personal_listing_state ps
      JOIN listings l ON l.listing_key=ps.listing_key
      WHERE ps.owner_telegram_id=? AND ps.listing_key=?`)
      .bind(String(ownerTelegramId), listingKey).first();
    if (!owned) return null;
    const safeDays = Math.max(1, Math.min(3650, Math.floor(Number(days) || 180)));
    const safeLimit = Math.max(1, Math.min(500, Math.floor(Number(limit) || 500)));
    const since = new Date(Date.now() - safeDays * 86400000).toISOString();
    const binds = [listingKey, since];
    let cursorClause = '';
    if (cursor != null) {
      const decoded = decodePersonalCursor(cursor);
      if (!decoded || typeof decoded.observedAt !== 'string' ||
          typeof decoded.observationId !== 'string' || !decoded.observationId) {
        throw new Error('PERSONAL_HISTORY_CURSOR_INVALID');
      }
      cursorClause = ' AND (observed_at > ? OR (observed_at = ? AND observation_id > ?))';
      binds.push(decoded.observedAt, decoded.observedAt, decoded.observationId);
    }
    const result = await this.db.prepare(`SELECT observation_id,observed_at,price_minor,currency,confirmed,
      json_extract(evidence_json,'$.referencePriceMinor') AS reference_price_minor,
      json_extract(evidence_json,'$.advertisedDiscountPercent') AS advertised_discount_percent
      FROM price_observations WHERE listing_key=? AND observed_at>=?${cursorClause}
      ORDER BY observed_at ASC,observation_id ASC LIMIT ?`)
      .bind(...binds, safeLimit + 1).all();
    const rawRows = result.results ?? [];
    const hasMore = rawRows.length > safeLimit;
    const rows = hasMore ? rawRows.slice(0, safeLimit) : rawRows;
    const history = rows.map((row) => ({
      observationId: row.observation_id, observedAt: row.observed_at, priceMinor: Number(row.price_minor),
      currency: row.currency, confirmed: Boolean(row.confirmed), priceBasis: owned.price_basis ?? '',
      referencePriceMinor: row.reference_price_minor == null ? null : Number(row.reference_price_minor),
      advertisedDiscountPercent: row.advertised_discount_percent == null ? null : Number(row.advertised_discount_percent),
    }));
    const last = rows.at(-1);
    Object.defineProperty(history, 'nextCursor', { value: hasMore && last ? encodePersonalCursor({
      observedAt: String(last.observed_at), observationId: String(last.observation_id),
    }) : null, enumerable: false });
    return history;
  }

  async listListings({ storeId = null, limit = 60 } = {}) {
    const safeLimit = Math.max(1, Math.min(100, Math.floor(Number(limit) || 60)));
    const result = storeId
      ? await this.db.prepare(`SELECT l.listing_key,l.store_id,l.listing_id,l.seller_key,l.variant_key,l.condition_key,l.currency,l.price_basis,l.title,l.canonical_url,COALESCE(NULLIF(l.image_url,''),(SELECT json_extract(p.evidence_json,'$.imageUrl') FROM price_observations p WHERE p.listing_key=l.listing_key AND json_extract(p.evidence_json,'$.imageUrl') IS NOT NULL ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1)) AS image_url,l.first_seen_at,l.last_seen_at,l.parser_version,
          (SELECT p.price_minor FROM price_observations p WHERE p.listing_key=l.listing_key ORDER BY p.observed_at DESC LIMIT 1) AS latest_price_minor,
          (SELECT p.observed_at FROM price_observations p WHERE p.listing_key=l.listing_key ORDER BY p.observed_at DESC LIMIT 1) AS latest_observed_at,
          (SELECT p.confirmed FROM price_observations p WHERE p.listing_key=l.listing_key ORDER BY p.observed_at DESC LIMIT 1) AS latest_confirmed
        FROM listings l WHERE l.store_id=? ORDER BY l.last_seen_at DESC LIMIT ?`).bind(storeId, safeLimit).all()
      : await this.db.prepare(`SELECT l.listing_key,l.store_id,l.listing_id,l.seller_key,l.variant_key,l.condition_key,l.currency,l.price_basis,l.title,l.canonical_url,COALESCE(NULLIF(l.image_url,''),(SELECT json_extract(p.evidence_json,'$.imageUrl') FROM price_observations p WHERE p.listing_key=l.listing_key AND json_extract(p.evidence_json,'$.imageUrl') IS NOT NULL ORDER BY p.observed_at DESC,p.observation_id DESC LIMIT 1)) AS image_url,l.first_seen_at,l.last_seen_at,l.parser_version,
          (SELECT p.price_minor FROM price_observations p WHERE p.listing_key=l.listing_key ORDER BY p.observed_at DESC LIMIT 1) AS latest_price_minor,
          (SELECT p.observed_at FROM price_observations p WHERE p.listing_key=l.listing_key ORDER BY p.observed_at DESC LIMIT 1) AS latest_observed_at,
          (SELECT p.confirmed FROM price_observations p WHERE p.listing_key=l.listing_key ORDER BY p.observed_at DESC LIMIT 1) AS latest_confirmed
        FROM listings l ORDER BY l.last_seen_at DESC LIMIT ?`).bind(safeLimit).all();
    return (result.results ?? []).map((row) => ({
      listingKey: row.listing_key, storeId: row.store_id, listingId: row.listing_id,
      sellerKey: row.seller_key, variantKey: row.variant_key, conditionKey: row.condition_key,
      currency: row.currency, priceBasis: row.price_basis, title: row.title,
      url: row.canonical_url, imageUrl: row.image_url, firstSeenAt: row.first_seen_at,
      lastSeenAt: row.last_seen_at, parserVersion: row.parser_version,
      latestPriceMinor: row.latest_price_minor == null ? null : Number(row.latest_price_minor),
      latestObservedAt: row.latest_observed_at ?? null, latestConfirmed: row.latest_confirmed == null ? null : Boolean(row.latest_confirmed),
    }));
  }

  async listEvents({ actorId = null, limit = 100 } = {}) {
    const safeLimit = Math.max(1, Math.min(200, Math.floor(Number(limit) || 100)));
    const result = actorId == null
      ? await this.db.prepare('SELECT event_id,component,severity,event_type,details_json,created_at FROM event_log ORDER BY created_at DESC LIMIT ?').bind(safeLimit).all()
      : await this.db.prepare('SELECT event_id,component,severity,event_type,details_json,created_at FROM event_log WHERE actor_id=? ORDER BY created_at DESC LIMIT ?').bind(String(actorId), safeLimit).all();
    return (result.results ?? []).map((row) => ({
      eventId: row.event_id, component: row.component, severity: row.severity,
      eventType: row.event_type, details: parse(row.details_json, {}), createdAt: row.created_at,
    }));
  }

  async recordEvent({ actorId = null, component = 'api', severity = 'info', eventType, details = {} }) {
    const allowedSeverity = new Set(['debug','info','warning','error','critical']);
    if (typeof eventType !== 'string' || !/^[a-z0-9_.-]{1,80}$/i.test(eventType)) return false;
    const safeDetails = details && typeof details === 'object' && !Array.isArray(details) ? details : {};
    const serialized = JSON.stringify(safeDetails).slice(0, 4000);
    await this.db.prepare('INSERT INTO event_log(event_id,actor_id,component,severity,event_type,details_json,created_at) VALUES(?,?,?,?,?,?,?)')
      .bind(crypto.randomUUID(), actorId == null ? null : String(actorId), String(component).slice(0,40),
        allowedSeverity.has(severity) ? severity : 'info', eventType, serialized, nowIso()).run();
    return true;
  }

  async createTemporaryBackupDownload(ownerTelegramId, fileName, content) {
    if (typeof content !== 'string' || !content.length || content.length > 7_000_000) return { ok: false, error: 'BACKUP_DOWNLOAD_SIZE_INVALID' };
    if (typeof fileName !== 'string' || !/^Trend2-Next-[0-9]{4}-[0-9]{2}-[0-9]{2}\.trend2backup$/.test(fileName)) return { ok: false, error: 'BACKUP_DOWNLOAD_FILENAME_INVALID' };
    const now = nowIso();
    await this.db.prepare('DELETE FROM backup_downloads WHERE expires_at<=?').bind(now).run();
    const count = await this.db.prepare('SELECT COUNT(*) AS n FROM backup_downloads WHERE owner_telegram_id=? AND expires_at>?').bind(String(ownerTelegramId), now).first();
    if (Number(count?.n ?? 0) >= 3) return { ok: false, error: 'BACKUP_DOWNLOAD_LIMIT_REACHED' };
    const downloadId = crypto.randomUUID();
    const token = [...crypto.getRandomValues(new Uint8Array(32))].map((byte) => byte.toString(16).padStart(2, '0')).join('');
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token));
    const tokenHash = [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
    const expiresAt = new Date(Date.now() + 10 * 60_000).toISOString();
    const chunkSize = 96_000; const chunks = [];
    for (let offset = 0; offset < content.length; offset += chunkSize) chunks.push(content.slice(offset, offset + chunkSize));
    if (chunks.length < 1 || chunks.length > 80) return { ok: false, error: 'BACKUP_DOWNLOAD_CHUNK_LIMIT' };
    const statements = [
      this.db.prepare('INSERT INTO backup_downloads(download_id,owner_telegram_id,token_hash,file_name,chunk_count,size_chars,expires_at,created_at) VALUES(?,?,?,?,?,?,?,?)').bind(downloadId, String(ownerTelegramId), tokenHash, fileName, chunks.length, content.length, expiresAt, now),
      ...chunks.map((chunk, index) => this.db.prepare('INSERT INTO backup_download_chunks(download_id,chunk_index,content) VALUES(?,?,?)').bind(downloadId, index, chunk)),
    ];
    await this.db.batch(statements);
    return { ok: true, downloadId, token, fileName, expiresAt };
  }

  async getTemporaryBackupDownload(downloadId, token) {
    if (typeof downloadId !== 'string' || typeof token !== 'string' || !/^[0-9a-f]{64}$/.test(token)) return null;
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token));
    const tokenHash = [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
    const row = await this.db.prepare('SELECT file_name,chunk_count,size_chars FROM backup_downloads WHERE download_id=? AND token_hash=? AND expires_at>?').bind(downloadId, tokenHash, nowIso()).first();
    if (!row || !Number.isInteger(row.chunk_count) || row.chunk_count < 1 || row.chunk_count > 80 || !Number.isInteger(row.size_chars) || row.size_chars < 1 || row.size_chars > 7_000_000) return null;
    const result = await this.db.prepare('SELECT chunk_index,content FROM backup_download_chunks WHERE download_id=? ORDER BY chunk_index').bind(downloadId).all();
    const rows = result.results ?? [];
    if (rows.length !== row.chunk_count || rows.some((item, index) => item.chunk_index !== index)) return null;
    const content = rows.map((item) => item.content).join('');
    if (content.length !== row.size_chars) return null;
    return { fileName: row.file_name, content };
  }

  async createBackupSnapshot(actorId) {
    const [storeRows, linkRows, listingRows, observationRows, eventRows] = await Promise.all([
      this.db.prepare('SELECT * FROM store_profiles ORDER BY store_id LIMIT 50').all(),
      this.db.prepare('SELECT * FROM search_links ORDER BY store_id,sort_order LIMIT 500').all(),
      this.db.prepare('SELECT * FROM listings ORDER BY last_seen_at DESC LIMIT 200').all(),
      this.db.prepare('SELECT p.* FROM price_observations p JOIN listings l ON l.listing_key=p.listing_key ORDER BY p.observed_at DESC LIMIT 200').all(),
      this.db.prepare('SELECT event_id,actor_id,component,severity,event_type,details_json,created_at FROM event_log WHERE actor_id=? ORDER BY created_at DESC LIMIT 100').bind(String(actorId)).all(),
    ]);
    return {
      format: 'trend2-next-backup', schemaVersion: 1, createdAt: nowIso(),
      stores: (storeRows.results ?? []).map((row) => ({
        storeId: row.store_id, name: row.name, origins: parse(row.origins_json, []),
        readiness: row.readiness, adapterId: row.adapter_id, adapterVersion: row.adapter_version,
        supportedModes: parse(row.supported_modes_json, []), schema: parse(row.schema_json, {}),
        settings: parse(row.settings_json, {}), archived: Boolean(row.archived),
      })),
      links: (linkRows.results ?? []).map((row) => ({
        storeId: row.store_id, url: row.url, label: row.label, enabled: Boolean(row.enabled),
        sortOrder: row.sort_order, pageType: row.page_type,
      })),
      listings: (listingRows.results ?? []).map((row) => ({
        listingKey: row.listing_key, storeId: row.store_id, listingId: row.listing_id,
        sellerKey: row.seller_key, variantKey: row.variant_key, conditionKey: row.condition_key,
        currency: row.currency, priceBasis: row.price_basis, title: row.title,
        url: row.canonical_url, imageUrl: row.image_url, firstSeenAt: row.first_seen_at,
        lastSeenAt: row.last_seen_at, parserVersion: row.parser_version, evidenceHash: row.evidence_hash,
      })),
      observations: (observationRows.results ?? []).map((row) => ({
        observationId: row.observation_id, listingKey: row.listing_key, observedAt: row.observed_at,
        priceMinor: row.price_minor, currency: row.currency, priceBasis: row.price_basis,
        confirmed: Boolean(row.confirmed), evidence: parse(row.evidence_json, {}),
        parserVersion: row.parser_version,
      })),
      events: (eventRows.results ?? []).map((row) => ({
        component: row.component, severity: row.severity, eventType: row.event_type,
        details: parse(row.details_json, {}), createdAt: row.created_at,
      })),
      excluded: ['device tokens', 'pair codes', 'Telegram credentials', 'delivery outbox', 'command leases'],
    };
  }

  async restoreBackupSnapshot(snapshot) {
    if (!snapshot || snapshot.format !== 'trend2-next-backup' || snapshot.schemaVersion !== 1 ||
        !Array.isArray(snapshot.stores) || !Array.isArray(snapshot.links) ||
        !Array.isArray(snapshot.listings) || !Array.isArray(snapshot.observations) ||
        snapshot.stores.length > 50 || snapshot.links.length > 500 ||
        snapshot.listings.length > 200 || snapshot.observations.length > 200) {
      return { ok: false, error: 'BACKUP_FORMAT_OR_LIMIT_INVALID' };
    }
    const statements = [];
    const storeMap = new Map();
    const existing = new Map((await this.list(true)).map((profile) => [profile.storeId, profile]));
    for (const archived of snapshot.stores) {
      if (!archived || typeof archived.storeId !== 'string' || !/^[a-z][a-z0-9_]{2,39}$/.test(archived.storeId)) return { ok: false, error: 'BACKUP_STORE_INVALID' };
      let current = existing.get(archived.storeId);
      if (!current) {
        const isSafeCustom = archived.readiness === 'BROWSE_ONLY' &&
          archived.adapterId == null &&
          (!Array.isArray(archived.supportedModes) || archived.supportedModes.length === 0) &&
          Array.isArray(archived.origins) && archived.origins.length > 0;
        if (!isSafeCustom) return { ok: false, error: 'BACKUP_STORE_UNKNOWN', storeId: archived.storeId };
        const created = await this.addCustomProfile({
          id: archived.storeId,
          name: archived.name,
          origins: archived.origins,
        });
        if (!created.ok) return { ok: false, error: 'BACKUP_CUSTOM_STORE_CREATE_FAILED', storeId: archived.storeId, reason: created.error };
        current = created.profile;
        existing.set(archived.storeId, current);
      }
      const normalize = (items) => Array.isArray(items) ? [...items].map(String).sort().join('|') : '';
      if (normalize(current.origins) !== normalize(archived.origins)) return { ok: false, error: 'BACKUP_STORE_ORIGIN_CONFLICT', storeId: archived.storeId };
      const schemaRow = await this.db.prepare('SELECT schema_json FROM store_profiles WHERE store_id=?').bind(archived.storeId).first();
      const schema = parse(schemaRow?.schema_json, {});
      const merged = { ...current.settings, ...(archived.settings ?? {}), enabled: false };
      const checked = validateStoreSettings(schema, merged);
      if (!checked.ok) return { ok: false, error: 'BACKUP_SETTINGS_INVALID', storeId: archived.storeId, details: checked.errors };
      statements.push(this.db.prepare(`UPDATE store_profiles SET settings_json=?,archived=CASE WHEN archived=1 OR ?=1 THEN 1 ELSE 0 END,settings_version=settings_version+1,updated_at=? WHERE store_id=? AND settings_version=?`)
        .bind(json(checked.value), archived.archived === true ? 1 : 0, nowIso(), archived.storeId, current.settingsVersion));
      storeMap.set(archived.storeId, { ...current, archived: current.archived || archived.archived === true, settings: checked.value });
    }
    const linkKeys = new Set();
    const restoredLinkCounts = new Map();
    const existingLinkCounts = new Map();
    for (const profile of storeMap.values()) {
      const row = await this.db.prepare('SELECT COUNT(*) AS count FROM search_links WHERE store_id=?').bind(profile.storeId).first();
      existingLinkCounts.set(profile.storeId, Number(row?.count ?? 0));
    }
    for (const link of snapshot.links) {
      if (!link || !storeMap.has(link.storeId) || typeof link.url !== 'string' || link.url.length > 2048) return { ok: false, error: 'BACKUP_LINK_INVALID' };
      let url;
      try { url = new URL(link.url); } catch { return { ok: false, error: 'BACKUP_LINK_INVALID' }; }
      const profile = storeMap.get(link.storeId);
      if (url.protocol !== 'https:' || url.username || url.password ||
          !profile.origins.some((origin) => new URL(origin).hostname.toLowerCase() === url.hostname.toLowerCase())) {
        return { ok: false, error: 'BACKUP_LINK_ORIGIN_INVALID' };
      }
      url.hash = '';
      const normalized = url.toString();
      const key = link.storeId + '|' + normalized;
      if (linkKeys.has(key)) continue;
      linkKeys.add(key);
      const storeCount = (existingLinkCounts.get(link.storeId) ?? 0) + (restoredLinkCounts.get(link.storeId) ?? 0) + 1;
      if (storeCount > Number(profile.settings?.maxLinks ?? 100)) return { ok: false, error: 'BACKUP_STORE_LINK_LIMIT', storeId: link.storeId };
      restoredLinkCounts.set(link.storeId, (restoredLinkCounts.get(link.storeId) ?? 0) + 1);
      const id = crypto.randomUUID();
      const linkEnabled = link.enabled !== false && profile.archived !== true;
      statements.push(this.db.prepare(`INSERT OR IGNORE INTO search_links(link_id,store_id,url,normalized_url,label,enabled,sort_order,page_type,state,created_at,updated_at)
        VALUES(?,?,?,?,?,?,?,?,?,?,?)`).bind(
          id, link.storeId, normalized, normalized,
          typeof link.label === 'string' && link.label.trim() ? link.label.trim().slice(0,100) : url.pathname,
          linkEnabled ? 1 : 0, Number.isInteger(link.sortOrder) ? Math.max(0,Math.min(500,link.sortOrder)) : 0,
          'unknown', profile.readiness, nowIso(), nowIso()
        ));
    }
    const listingKeys = new Set(snapshot.listings.map((item) => item?.listingKey).filter((x) => typeof x === 'string'));
    for (const item of snapshot.listings) {
      if (!item || !storeMap.has(item.storeId) || typeof item.listingKey !== 'string' || item.listingKey.length > 200 ||
          typeof item.listingId !== 'string' || typeof item.url !== 'string') return { ok: false, error: 'BACKUP_LISTING_INVALID' };
      let url;
      try { url = new URL(item.url); } catch { return { ok: false, error: 'BACKUP_LISTING_URL_INVALID' }; }
      const profile = storeMap.get(item.storeId);
      if (url.protocol !== 'https:' || !profile.origins.some((origin) => new URL(origin).hostname.toLowerCase() === url.hostname.toLowerCase())) return { ok: false, error: 'BACKUP_LISTING_ORIGIN_INVALID' };
      if (!/^[A-Z]{3}$/.test(String(item.currency)) || !item.firstSeenAt || !item.lastSeenAt) return { ok: false, error: 'BACKUP_LISTING_FIELDS_INVALID' };
      statements.push(this.db.prepare(`INSERT OR IGNORE INTO listings(listing_key,store_id,listing_id,seller_key,variant_key,condition_key,currency,price_basis,title,canonical_url,image_url,first_seen_at,last_seen_at,parser_version,evidence_hash)
        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)`).bind(
          item.listingKey, item.storeId, item.listingId.slice(0,200),
          String(item.sellerKey ?? 'unknown').slice(0,200), String(item.variantKey ?? 'unknown').slice(0,200),
          String(item.conditionKey ?? 'unknown').slice(0,80), item.currency, String(item.priceBasis ?? 'unknown').slice(0,80),
          String(item.title ?? '').slice(0,500), url.toString(),
          typeof item.imageUrl === 'string' && item.imageUrl.startsWith('https://') ? item.imageUrl.slice(0,2048) : null,
          String(item.firstSeenAt).slice(0,40), String(item.lastSeenAt).slice(0,40),
          String(item.parserVersion ?? 'backup').slice(0,80), String(item.evidenceHash ?? 'backup').slice(0,128)
        ));
    }
    const existingListingRows = await this.db.prepare('SELECT listing_key FROM listings').all();
    const existingListingKeys = new Set((existingListingRows.results ?? []).map((row) => row.listing_key));
    for (const item of snapshot.observations) {
      if (!item || typeof item.observationId !== 'string' || !listingKeys.has(item.listingKey) && !existingListingKeys.has(item.listingKey) ||
          !Number.isSafeInteger(Number(item.priceMinor)) || Number(item.priceMinor) <= 0 || !/^[A-Z]{3}$/.test(String(item.currency)) ||
          typeof item.observedAt !== 'string') return { ok: false, error: 'BACKUP_OBSERVATION_INVALID' };
      statements.push(this.db.prepare(`INSERT OR IGNORE INTO price_observations(observation_id,listing_key,observed_at,price_minor,currency,price_basis,confirmed,evidence_json,parser_version)
        VALUES(?,?,?,?,?,?,?,?,?)`).bind(
          item.observationId.slice(0,200), item.listingKey, item.observedAt.slice(0,40),
          Number(item.priceMinor), item.currency, String(item.priceBasis ?? 'unknown').slice(0,80),
          item.confirmed === true ? 1 : 0, json(item.evidence ?? {}).slice(0,4000), String(item.parserVersion ?? 'backup').slice(0,80)
        ));
    }
    if (statements.length > 950) return { ok: false, error: 'BACKUP_RESTORE_BATCH_TOO_LARGE' };
    if (statements.length) await this.db.batch(statements);
    return { ok: true, restored: { stores: snapshot.stores.length, links: linkKeys.size, listings: snapshot.listings.length, observations: snapshot.observations.length }, scanningEnabled: false };
  }

}
