export const READY_STATES = Object.freeze([
  'BROWSE_ONLY',
  'ROUTE_REVIEW_REQUIRED',
  'SOURCE_APPROVAL_REQUIRED',
  'FIXTURES_REQUIRED',
  'INTEGRATION_TEST_REQUIRED',
  'DEVICE_OR_SERVER_E2E_REQUIRED',
  'SCAN_READY',
  'PAUSED_BY_POLICY',
  'RATE_LIMITED',
  'PARSER_DEGRADED',
]);

export const MONITOR_MODES = Object.freeze({
  ADVERTISED_DISCOUNT: 'advertised_discount',
  PRICE_HISTORY_DROP: 'price_history_drop',
});

const commonFields = [
  { key: 'enabled', label: 'تفعيل المتجر', type: 'boolean', default: false },
  { key: 'monitorMode', label: 'طريقة المراقبة', type: 'select', options: ['advertised_discount', 'price_history_drop'], default: 'advertised_discount' },
  { key: 'minimumDiscountPercent', label: 'الحد الأدنى للخصم %', type: 'number', min: 0, max: 99.9, step: 0.1, default: 70, visibleWhen: { monitorMode: 'advertised_discount' } },
  { key: 'minimumDropPercent', label: 'الحد الأدنى لهبوط السعر %', type: 'number', min: 0, max: 99.9, step: 0.1, default: 5, visibleWhen: { monitorMode: 'price_history_drop' } },
  { key: 'minimumDropAmountMinor', label: 'أقل مبلغ هبوط (قرش)', type: 'integer', min: 0, max: 100000000, step: 1, default: 1000, visibleWhen: { monitorMode: 'price_history_drop' } },
  { key: 'historyDays', label: 'مدة التاريخ بالأيام', type: 'integer', min: 1, max: 3650, step: 1, default: 90 },
  { key: 'baselinePolicy', label: 'السعر المرجعي للمقارنة', type: 'select', options: ['highest_confirmed_in_window', 'previous_confirmed'], default: 'highest_confirmed_in_window' },
  { key: 'speedLevel', label: 'سرعة التنقل 1–10', type: 'integer', min: 1, max: 10, step: 1, default: 5 },
  { key: 'scanIntervalMinutes', label: 'الفاصل بين الدورات بالدقائق', type: 'integer', min: 5, max: 10080, step: 1, default: 60 },
  { key: 'cycleMode', label: 'نمط دورة الروابط', type: 'select', options: ['once', 'continuous'], default: 'continuous' },
  { key: 'notificationsEnabled', label: 'إرسال التنبيهات', type: 'boolean', default: true },
  { key: 'sellerPolicy', label: 'سياسة البائع', type: 'select', options: ['same_seller', 'any_confirmed_seller', 'official_only'], default: 'any_confirmed_seller' },
  { key: 'conditionPolicy', label: 'حالة المنتج', type: 'select', options: ['new_only', 'same_condition', 'all_separate'], default: 'new_only' },
  { key: 'quietHoursEnabled', label: 'ساعات الهدوء', type: 'boolean', default: false },
  { key: 'quietHoursStart', label: 'بداية ساعات الهدوء', type: 'time', default: '23:00' },
  { key: 'quietHoursEnd', label: 'نهاية ساعات الهدوء', type: 'time', default: '08:00' },
  { key: 'maxLinks', label: 'أقصى عدد روابط', type: 'integer', min: 1, max: 500, step: 1, default: 100 },
  { key: 'maxPagesPerCycle', label: 'أقصى صفحات في الدورة', type: 'integer', min: 1, max: 100, step: 1, default: 10 },
  { key: 'imageAfterMatch', label: 'صور المنتجات بعد المطابقة فقط (إيقافه يعطل تحميل الصور)', type: 'boolean', default: true },
];

export const BUILTIN_STORES = Object.freeze([
  {
    id: 'trendyol', name: 'Trendyol', country: 'TR', currency: 'TRY',
    origins: ['https://www.trendyol.com', 'https://trendyol.com'],
    routeRules: [{ pathPrefix: '/', pageType: 'unknown', scanAllowed: false }],
    readiness: 'FIXTURES_REQUIRED', adapterId: 'trendyol-v1', adapterVersion: '0.1.0',
    supportedModes: [], configurationModes: ['advertised_discount', 'price_history_drop'],
    defaultMode: 'advertised_discount',
    description: 'قراءة الخصم المعلن مع التحقق من السعر الحالي والسابق؛ لا يعمل آليًا حتى اعتماد المسارات والاختبارات.',
    storeFields: [
      { key: 'discountEvidence', label: 'دليل الخصم المطلوب', type: 'select', options: ['price_pair_and_badge', 'price_pair_only'], default: 'price_pair_and_badge' },
      { key: 'badgeTolerancePercent', label: 'هامش اختلاف الشارة %', type: 'number', min: 0, max: 5, step: 0.1, default: 1 },
    ],
  },
  {
    id: 'amazon_tr', name: 'Amazon Türkiye', country: 'TR', currency: 'TRY',
    origins: ['https://www.amazon.com.tr'], routeRules: [],
    readiness: 'SOURCE_APPROVAL_REQUIRED', adapterId: 'amazon-tr-v1', adapterVersion: '0.1.0',
    supportedModes: [], configurationModes: ['advertised_discount', 'price_history_drop'], defaultMode: 'price_history_drop',
    description: 'مراقبة تاريخ العرض المحدد والبائع والحالة؛ مصدر الأسعار والاستخدام يحتاج اعتمادًا قبل الفحص الآلي.',
    storeFields: [],
  },
  {
    id: 'hepsiburada', name: 'Hepsiburada', country: 'TR', currency: 'TRY',
    origins: ['https://www.hepsiburada.com'], routeRules: [],
    readiness: 'SOURCE_APPROVAL_REQUIRED', adapterId: 'hepsiburada-v1', adapterVersion: '0.1.0',
    supportedModes: [], configurationModes: ['advertised_discount', 'price_history_drop'], defaultMode: 'price_history_drop',
    description: 'ملف إعدادات مستقل؛ لا يوجد ماسح إنتاجي معتمد حتى الآن.', storeFields: [],
  },
  {
    id: 'teknosa', name: 'Teknosa', country: 'TR', currency: 'TRY',
    origins: ['https://www.teknosa.com'], routeRules: [],
    readiness: 'SOURCE_APPROVAL_REQUIRED', adapterId: 'teknosa-v1', adapterVersion: '0.1.0',
    supportedModes: [], configurationModes: ['advertised_discount', 'price_history_drop'], defaultMode: 'price_history_drop',
    description: 'ملف إعدادات مستقل؛ لا يوجد ماسح إنتاجي معتمد حتى الآن.', storeFields: [],
  },
  {
    id: 'mediamarkt_tr', name: 'MediaMarkt Türkiye', country: 'TR', currency: 'TRY',
    origins: ['https://www.mediamarkt.com.tr'], routeRules: [],
    readiness: 'SOURCE_APPROVAL_REQUIRED', adapterId: 'mediamarkt-tr-v1', adapterVersion: '0.1.0',
    supportedModes: [], configurationModes: ['advertised_discount', 'price_history_drop'], defaultMode: 'price_history_drop',
    description: 'ملف إعدادات مستقل؛ لا يوجد ماسح إنتاجي معتمد حتى الآن.', storeFields: [],
  },
]);

export function defaultSettingsFor(store) {
  const settings = {};
  for (const field of commonFields) settings[field.key] = field.default;
  for (const field of store.storeFields ?? []) settings[field.key] = field.default;
  settings.monitorMode = store.defaultMode;
  settings.enabled = false;
  return settings;
}

export function settingsSchemaFor(store) {
  const fields = commonFields.map((field) => ({ ...field }));
  return {
    schemaVersion: 1,
    storeId: store.id,
    fields: [...fields, ...(store.storeFields ?? []).map((field) => ({ ...field }))],
    supportedModes: [...(store.supportedModes ?? [])],
    configurationModes: [...(store.configurationModes ?? store.supportedModes ?? ['advertised_discount', 'price_history_drop'])],
  };
}
