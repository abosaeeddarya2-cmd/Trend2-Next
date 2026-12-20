import { defaultSettingsFor } from './catalog.js';

const TIME_RE = /^(?:[01]\d|2[0-3]):[0-5]\d$/;

export function validateStoreSettings(store, input) {
  if (!input || typeof input !== 'object' || Array.isArray(input)) {
    return { ok: false, errors: ['settings must be an object'] };
  }
  const fields = [...(BASE_FIELDS), ...(store.storeFields ?? [])];
  const allowed = new Set(fields.map((x) => x.key));
  const errors = [];
  for (const key of Object.keys(input)) if (!allowed.has(key)) errors.push(`unknown setting: ${key}`);
  const merged = { ...defaultSettingsFor(store), ...input };
  const configurableModes = store.configurationModes ?? store.supportedModes ?? ['advertised_discount', 'price_history_drop'];
  if (!configurableModes.includes(merged.monitorMode)) errors.push('monitorMode is not allowed by this store profile');
  for (const field of fields) {
    const value = merged[field.key];
    if (field.type === 'readonly_boolean' && value !== true) errors.push(`${field.key} is fixed to true`);
    else if (field.type === 'boolean' && typeof value !== 'boolean') errors.push(`${field.key} must be boolean`);
    else if (field.type === 'number' || field.type === 'integer') {
      if (typeof value !== 'number' || !Number.isFinite(value)) errors.push(`${field.key} must be a finite number`);
      else {
        if (field.type === 'integer' && !Number.isInteger(value)) errors.push(`${field.key} must be an integer`);
        if (field.min !== undefined && value < field.min) errors.push(`${field.key} is below minimum ${field.min}`);
        if (field.max !== undefined && value > field.max) errors.push(`${field.key} is above maximum ${field.max}`);
      }
    } else if (field.type === 'select' && !field.options.includes(value)) errors.push(`${field.key} has unsupported value`);
    else if (field.type === 'time' && !TIME_RE.test(value)) errors.push(`${field.key} must be HH:MM`);
  }
  if (merged.imageAfterMatch !== true) errors.push('imageAfterMatch cannot be disabled');
  if (merged.enabled && store.readiness !== 'SCAN_READY') errors.push('store cannot be enabled before adapter, source, and route readiness is SCAN_READY');
  if (merged.monitorMode === 'advertised_discount' && merged.minimumDiscountPercent <= 0) errors.push('minimumDiscountPercent must be greater than zero');
  if (merged.monitorMode === 'price_history_drop' && merged.minimumDropPercent <= 0 && merged.minimumDropAmountMinor <= 0) {
    errors.push('at least one price-drop threshold must be greater than zero');
  }
  if (errors.length) return { ok: false, errors };
  return { ok: true, value: merged };
}

const BASE_FIELDS = [
  { key: 'enabled', type: 'boolean' },
  { key: 'monitorMode', type: 'select', options: ['advertised_discount', 'price_history_drop'] },
  { key: 'minimumDiscountPercent', type: 'number', min: 0, max: 99.9 },
  { key: 'minimumDropPercent', type: 'number', min: 0, max: 99.9 },
  { key: 'minimumDropAmountMinor', type: 'integer', min: 0, max: 100000000 },
  { key: 'historyDays', type: 'integer', min: 1, max: 3650 },
  { key: 'baselinePolicy', type: 'select', options: ['highest_confirmed_in_window', 'previous_confirmed'] },
  { key: 'speedLevel', type: 'integer', min: 1, max: 10 },
  { key: 'scanIntervalMinutes', type: 'integer', min: 5, max: 10080 },
  { key: 'cycleMode', type: 'select', options: ['once', 'continuous'] },
  { key: 'notificationsEnabled', type: 'boolean' },
  { key: 'sellerPolicy', type: 'select', options: ['same_seller', 'any_confirmed_seller', 'official_only'] },
  { key: 'conditionPolicy', type: 'select', options: ['new_only', 'same_condition', 'all_separate'] },
  { key: 'quietHoursEnabled', type: 'boolean' },
  { key: 'quietHoursStart', type: 'time' },
  { key: 'quietHoursEnd', type: 'time' },
  { key: 'maxLinks', type: 'integer', min: 1, max: 500 },
  { key: 'maxPagesPerCycle', type: 'integer', min: 1, max: 100 },
  { key: 'imageAfterMatch', type: 'readonly_boolean' },
];

export class StoreProfileRepository {
  #profiles = new Map();
  constructor(catalog) {
    for (const store of catalog) this.#profiles.set(store.id, {
      storeId: store.id, name: store.name, origins: [...store.origins], readiness: store.readiness,
      adapterId: store.adapterId, adapterVersion: store.adapterVersion,
      supportedModes: [...store.supportedModes], schema: store,
      settings: defaultSettingsFor(store), settingsVersion: 1, archived: false,
    });
  }
  get(storeId) {
    const item = this.#profiles.get(storeId);
    if (!item || item.archived) return null;
    const { schema, ...profile } = item;
    return structuredClone({ ...profile, schema: { ...schema, storeFields: [...(schema.storeFields ?? [])] } });
  }
  list(options = {}) {
    const includeArchived = options === true || options?.includeArchived === true;
    return [...this.#profiles.values()].filter((x) => includeArchived || !x.archived).map((x) => this.getRaw(x));
  }
  getRaw(item) {
    const { schema, ...profile } = item;
    return structuredClone({ ...profile, configurationModes: schema?.configurationModes ?? ['advertised_discount', 'price_history_drop'], settingsSchema: { schemaVersion: 1, fields: schema ? [...(COMMON_UI_FIELDS), ...(schema.storeFields ?? [])] : COMMON_UI_FIELDS, supportedModes: [...(schema?.supportedModes ?? [])], configurationModes: [...(schema?.configurationModes ?? ['advertised_discount', 'price_history_drop'])] } });
  }
  updateSettings(storeId, patch, expectedVersion) {
    const item = this.#profiles.get(storeId);
    if (!item || item.archived) return { ok: false, status: 404, error: 'STORE_NOT_FOUND' };
    if (expectedVersion !== item.settingsVersion) return { ok: false, status: 409, error: 'VERSION_CONFLICT', currentVersion: item.settingsVersion };
    const result = validateStoreSettings(item.schema, { ...item.settings, ...patch });
    if (!result.ok) return { ok: false, status: 400, error: 'INVALID_SETTINGS', details: result.errors };
    item.settings = result.value;
    item.settingsVersion += 1;
    return { ok: true, profile: this.get(storeId) };
  }
  archive(storeId) {
    const item = this.#profiles.get(storeId);
    if (!item) return false;
    item.archived = true;
    item.settings = { ...item.settings, enabled: false };
    item.settingsVersion += 1;
    return true;
  }
  restore(storeId) {
    const item = this.#profiles.get(storeId);
    if (!item) return false;
    item.archived = false;
    item.settings = { ...item.settings, enabled: false };
    item.settingsVersion += 1;
    return true;
  }
  addCustomProfile({ id, name, origins }) {
    if (typeof id !== 'string' || !/^[a-z][a-z0-9_]{2,39}$/.test(id)) return { ok: false, error: 'INVALID_STORE_ID' };
    if (this.#profiles.has(id)) return { ok: false, error: 'STORE_ALREADY_EXISTS' };
    if (typeof name !== 'string' || !name.trim() || name.length > 80) return { ok: false, error: 'INVALID_STORE_NAME' };
    if (!Array.isArray(origins) || origins.length < 1 || origins.length > 10) return { ok: false, error: 'INVALID_ORIGINS' };
    const normalized = [];
    for (const origin of origins) {
      let url;
      try { url = new URL(origin); } catch { return { ok: false, error: 'INVALID_ORIGIN' }; }
      if (url.protocol !== 'https:' || url.username || url.password || url.pathname !== '/' || url.search || url.hash) return { ok: false, error: 'INVALID_ORIGIN' };
      normalized.push(url.origin);
    }
    if (new Set(normalized).size !== normalized.length) return { ok: false, error: 'DUPLICATE_ORIGIN' };
    // Archived profiles retain their origin reservation so restoration cannot create
    // two active adapters that claim the same host.
    const occupied = new Set([...this.#profiles.values()].flatMap((profile) => profile.origins));
    if (normalized.some((origin) => occupied.has(origin))) return { ok: false, error: 'ORIGIN_ALREADY_REGISTERED' };
    const schema = {
      id, name: name.trim(), origins: normalized, readiness: 'BROWSE_ONLY',
      adapterId: null, adapterVersion: null, supportedModes: [], configurationModes: ['advertised_discount', 'price_history_drop'], defaultMode: 'price_history_drop',
      storeFields: [],
    };
    this.#profiles.set(id, {
      storeId: id, name: schema.name, origins: normalized, readiness: 'BROWSE_ONLY',
      adapterId: null, adapterVersion: null, supportedModes: [], schema,
      settings: { ...defaultSettingsFor({ ...schema, supportedModes: ['price_history_drop'] }), enabled: false },
      settingsVersion: 1, archived: false,
    });
    return { ok: true, profile: this.get(id) };
  }
}

const COMMON_UI_FIELDS = [
  { key: 'enabled', label: 'تفعيل المتجر', type: 'boolean', default: false },
  { key: 'monitorMode', label: 'طريقة المراقبة', type: 'select', options: ['advertised_discount', 'price_history_drop'] },
  { key: 'minimumDiscountPercent', label: 'الحد الأدنى للخصم %', type: 'number', min: 0, max: 99.9 },
  { key: 'minimumDropPercent', label: 'الحد الأدنى لهبوط السعر %', type: 'number', min: 0, max: 99.9 },
  { key: 'minimumDropAmountMinor', label: 'أقل مبلغ هبوط (قرش)', type: 'integer', min: 0, max: 100000000 },
  { key: 'historyDays', label: 'مدة التاريخ بالأيام', type: 'integer', min: 1, max: 3650 },
  { key: 'baselinePolicy', label: 'السعر المرجعي للمقارنة', type: 'select', options: ['highest_confirmed_in_window', 'previous_confirmed'], default: 'highest_confirmed_in_window' },
  { key: 'speedLevel', label: 'سرعة التنقل 1–10', type: 'integer', min: 1, max: 10 },
  { key: 'scanIntervalMinutes', label: 'الفاصل بين الدورات بالدقائق', type: 'integer', min: 5, max: 10080 },
  { key: 'cycleMode', label: 'نمط دورة الروابط', type: 'select', options: ['once', 'continuous'], default: 'continuous' },
  { key: 'notificationsEnabled', label: 'إرسال التنبيهات', type: 'boolean' },
  { key: 'sellerPolicy', label: 'سياسة البائع', type: 'select', options: ['same_seller', 'any_confirmed_seller', 'official_only'] },
  { key: 'conditionPolicy', label: 'حالة المنتج', type: 'select', options: ['new_only', 'same_condition', 'all_separate'] },
  { key: 'quietHoursEnabled', label: 'ساعات الهدوء', type: 'boolean' },
  { key: 'quietHoursStart', label: 'بداية ساعات الهدوء', type: 'time' },
  { key: 'quietHoursEnd', label: 'نهاية ساعات الهدوء', type: 'time' },
  { key: 'maxLinks', label: 'أقصى عدد روابط', type: 'integer', min: 1, max: 500 },
  { key: 'maxPagesPerCycle', label: 'أقصى صفحات في الدورة', type: 'integer', min: 1, max: 100 },
  { key: 'imageAfterMatch', label: 'صورة بعد المطابقة فقط', type: 'readonly_boolean', default: true, locked: true },
];
