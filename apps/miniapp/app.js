const tg = window.Telegram?.WebApp;
tg?.ready?.();
tg?.expand?.();
const state = { stores: [], selected: null, dirty: false, pendingSettings: null };
const $ = (id) => document.getElementById(id);
const API = '/api/v1';
const readinessNames = {
  BROWSE_ONLY: 'تصفح فقط', ROUTE_REVIEW_REQUIRED: 'مراجعة المسارات', SOURCE_APPROVAL_REQUIRED: 'اعتماد مصدر البيانات',
  FIXTURES_REQUIRED: 'تحتاج عينات واختبارات', INTEGRATION_TEST_REQUIRED: 'تحتاج اختبار تكامل',
  DEVICE_OR_SERVER_E2E_REQUIRED: 'تحتاج اختبارًا حيًا', SCAN_READY: 'جاهز للفحص',
  PAUSED_BY_POLICY: 'متوقف حسب السياسة', RATE_LIMITED: 'محدود الطلبات', PARSER_DEGRADED: 'تدهور parser'
};
function authHeaders(extra = {}) { return { 'content-type': 'application/json', 'x-telegram-init-data': tg?.initData ?? '', ...extra }; }
function toast(message) { $('toast').textContent = message; $('toast').classList.remove('hidden'); setTimeout(() => $('toast').classList.add('hidden'), 3200); }
async function api(path, options = {}) {
  const response = await fetch(`${API}${path}`, { ...options, headers: authHeaders(options.headers ?? {}) });
  let payload; try { payload = await response.json(); } catch { payload = { error: 'INVALID_SERVER_RESPONSE' }; }
  if (!response.ok) { const error = new Error(payload.error ?? `HTTP_${response.status}`); error.status = response.status; error.payload = payload; throw error; }
  return payload;
}
function statusClass(value) { return value === 'SCAN_READY' ? 'ready' : 'warn'; }
function renderStores() {
  $('store-count').textContent = state.stores.filter((x) => !x.archived).length;
  $('ready-count').textContent = state.stores.filter((x) => !x.archived && x.readiness === 'SCAN_READY').length;
  $('store-grid').replaceChildren();
  for (const store of state.stores) {
    const card = document.createElement('article'); card.className = `store-card${store.archived ? ' archived' : ''}`;
    const top = document.createElement('div'); top.className = 'store-top';
    const title = document.createElement('div');
    const name = document.createElement('div'); name.className = 'store-name'; name.textContent = store.name;
    const id = document.createElement('div'); id.className = 'store-id'; id.textContent = store.storeId;
    title.append(name, id);
    const badge = document.createElement('span'); badge.className = `status ${statusClass(store.readiness)}`; badge.textContent = readinessNames[store.readiness] ?? store.readiness;
    top.append(title, badge);
    const desc = document.createElement('p'); desc.className = 'store-desc'; desc.textContent = store.description || 'إعدادات متجر مستقلة.';
    const meta = document.createElement('div'); meta.className = 'store-meta';
    for (const text of [`إصدار الإعدادات ${store.settingsVersion}`, `وضع: ${settingLabels[store.settings.monitorMode] ?? store.settings.monitorMode}`, `العملة: ${store.currency ?? 'TRY'}`]) { const tag = document.createElement('span'); tag.className = 'tag'; tag.textContent = text; meta.append(tag); }
    const actions = document.createElement('div'); actions.className = 'store-actions';
    const edit = document.createElement('button'); edit.className = 'secondary'; edit.textContent = 'الإعدادات'; edit.disabled = store.archived; edit.addEventListener('click', () => openSettings(store.storeId));
    actions.append(edit);
    if (store.archived) {
      const restore = document.createElement('button'); restore.className = 'primary'; restore.textContent = 'استعادة'; restore.addEventListener('click', () => restoreStore(store.storeId)); actions.append(restore);
    }
    card.append(top, desc, meta, actions); $('store-grid').append(card);
  }
}
function shouldShow(field, values) { return !field.visibleWhen || Object.entries(field.visibleWhen).every(([key, value]) => values[key] === value); }
const settingLabels = {
  advertised_discount: 'الخصم المعلن', price_history_drop: 'هبوط السعر التاريخي', once: 'مرة واحدة', continuous: 'مستمر',
  same_seller: 'نفس البائع', any_confirmed_seller: 'أي بائع مؤكد', official_only: 'البائع الرسمي فقط',
  new_only: 'جديد فقط', same_condition: 'نفس الحالة', all_separate: 'كل حالة منفصلة',
  highest_confirmed_in_window: 'أعلى سعر مؤكد ضمن المدة', previous_confirmed: 'آخر سعر مؤكد',
  keep_conditions_separate: 'فصل الحالات', price_pair_and_badge: 'زوج السعر مع شارة الخصم', price_pair_only: 'زوج السعر فقط'
};
function renderField(field, value, configurationModes) {
  if (!shouldShow(field, state.pendingSettings)) return null;
  const wrapper = document.createElement('div'); wrapper.className = `field${field.locked ? ' locked' : ''}`;
  const label = document.createElement('label'); label.textContent = field.label;
  let control;
  if (field.type === 'boolean' || field.type === 'readonly_boolean') {
    const row = document.createElement('div'); row.className = 'toggle-row';
    control = document.createElement('input'); control.type = 'checkbox'; control.checked = Boolean(value);
    control.disabled = field.locked || (field.key === 'enabled' && state.selected.readiness !== 'SCAN_READY');
    row.append(label, control); wrapper.append(row);
  } else if (field.type === 'select') {
    control = document.createElement('select');
    for (const option of field.options ?? []) {
      const optionNode = document.createElement('option'); optionNode.value = option; optionNode.textContent = settingLabels[option] ?? option;
      optionNode.disabled = field.key === 'monitorMode' && !configurationModes.includes(option); control.append(optionNode);
    }
    control.value = value; label.append(control); wrapper.append(label);
  } else {
    control = document.createElement('input'); control.type = field.type === 'time' ? 'time' : 'number'; control.value = value ?? '';
    if (field.min != null) control.min = field.min; if (field.max != null) control.max = field.max; if (field.step != null) control.step = field.step;
    label.append(control); wrapper.append(label);
  }
  control.dataset.key = field.key;
  control.addEventListener('change', () => {
    let next = control.type === 'checkbox' ? control.checked : control.type === 'number' ? Number(control.value) : control.value;
    state.pendingSettings[field.key] = next; state.dirty = true;
    $('save-state').textContent = 'توجد تغييرات غير محفوظة'; $('save-state').style.color = 'var(--warn)';
    renderForm();
  });
  if (field.key === 'enabled' && state.selected.readiness !== 'SCAN_READY') { const note = document.createElement('small'); note.textContent = 'لا يمكن تفعيل الفحص قبل اعتماد المحرك والمسار ومصدر البيانات.'; wrapper.append(note); }
  if (field.locked) { const note = document.createElement('small'); note.textContent = 'قاعدة ثابتة لحماية الموارد: لا تُحمّل الصورة إلا بعد التأهل والحفظ.'; wrapper.append(note); }
  return wrapper;
}
function renderForm() {
  const form = $('settings-form'); form.replaceChildren();
  for (const field of state.selected.settingsSchema.fields) {
    const el = renderField(field, state.pendingSettings[field.key], state.selected.configurationModes ?? ['advertised_discount', 'price_history_drop']);
    if (el) form.append(el);
  }
}
function openSettings(storeId) {
  const store = state.stores.find((x) => x.storeId === storeId); if (!store) return;
  state.selected = store; state.pendingSettings = structuredClone(store.settings); state.dirty = false;
  $('settings-panel').classList.remove('hidden'); $('settings-title').textContent = store.name;
  $('settings-description').textContent = store.description || 'إعدادات مستقلة لهذا المتجر.';
  $('readiness-banner').textContent = `${readinessNames[store.readiness] ?? store.readiness}. ${store.readiness === 'SCAN_READY' ? 'المحرك اجتاز بوابة الاعتماد.' : 'الإعدادات قابلة للحفظ، لكن الفحص الآلي يبقى مغلقًا حتى الاعتماد.'}`;
  $('enable-store').disabled = store.readiness !== 'SCAN_READY';
  $('enable-store').textContent = store.settings.enabled ? 'إيقاف المتجر' : 'تفعيل المتجر';
  $('save-state').textContent = `الإصدار الحالي: ${store.settingsVersion}`; $('save-state').style.color = '';
  loadLinks(store.storeId);
  $('settings-panel').scrollIntoView({ behavior: 'smooth', block: 'start' }); renderForm();
}
async function reloadStores() {
  const result = await api('/stores?includeArchived=1');
  state.stores = result.stores; renderStores();
  if (state.selected) { const updated = state.stores.find((x) => x.storeId === state.selected.storeId); if (updated) openSettings(updated.storeId); else closeSettings(); }
}
function closeSettings() { state.selected = null; state.pendingSettings = null; $('settings-panel').classList.add('hidden'); }

async function loadLinks(storeId) {
  $('links-list').textContent = 'تحميل الروابط…';
  try {
    const result = await api(`/stores/${storeId}/links`);
    $('link-count').textContent = `${result.links.length} / ${state.selected?.settings.maxLinks ?? 100}`;
    const list = $('links-list'); list.replaceChildren();
    if (!result.links.length) { list.textContent = 'لا توجد روابط محفوظة لهذا المتجر.'; return; }
    for (const [index, link] of result.links.entries()) {
      const row = document.createElement('div'); row.className = 'link-row';
      const detail = document.createElement('div'); const label = document.createElement('b'); label.textContent = link.label;
      const url = document.createElement('small'); url.textContent = `${link.url} · ${link.state} · ${link.enabled ? 'مفعّل' : 'متوقف'}`; detail.append(label, url);
      const controls = document.createElement('div'); controls.className = 'link-controls';
      const up = document.createElement('button'); up.className = 'secondary'; up.textContent = '↑'; up.title = 'تحريك للأعلى'; up.disabled = index === 0;
      up.addEventListener('click', () => moveLink(storeId, result.links, index, -1));
      const down = document.createElement('button'); down.className = 'secondary'; down.textContent = '↓'; down.title = 'تحريك للأسفل'; down.disabled = index === result.links.length - 1;
      down.addEventListener('click', () => moveLink(storeId, result.links, index, 1));
      const toggle = document.createElement('button'); toggle.className = 'secondary'; toggle.textContent = link.enabled ? 'إيقاف' : 'تفعيل';
      toggle.addEventListener('click', async () => { try { await api(`/links/${link.linkId}`, { method: 'PATCH', body: JSON.stringify({ enabled: !link.enabled }) }); await loadLinks(storeId); toast('تم تحديث حالة الرابط.'); } catch (error) { toast(`تعذر تحديث الرابط: ${error.message}`); } });
      const remove = document.createElement('button'); remove.className = 'danger'; remove.textContent = 'حذف';
      remove.addEventListener('click', async () => { try { await api(`/links/${link.linkId}`, { method: 'DELETE' }); await loadLinks(storeId); toast('حُذف الرابط من هذا المتجر.'); } catch (error) { toast(`تعذر حذف الرابط: ${error.message}`); } });
      controls.append(up, down, toggle, remove); row.append(detail, controls); list.append(row);
    }
  } catch (error) { $('links-list').textContent = `تعذر تحميل الروابط: ${error.message}`; }
}
async function moveLink(storeId, links, index, delta) {
  const destination = index + delta;
  if (destination < 0 || destination >= links.length) return;
  const ordered = [...links]; [ordered[index], ordered[destination]] = [ordered[destination], ordered[index]];
  try { await api(`/stores/${storeId}/links/order`, { method: 'PUT', body: JSON.stringify({ linkIds: ordered.map((x) => x.linkId) }) }); await loadLinks(storeId); toast('تم حفظ ترتيب الروابط.'); }
  catch (error) { toast(`تعذر ترتيب الروابط: ${error.message}`); }
}

async function addLink(event) {
  event.preventDefault(); if (!state.selected) return;
  const url = $('link-url').value.trim(); const label = $('link-label').value.trim();
  try { await api(`/stores/${state.selected.storeId}/links`, { method: 'POST', body: JSON.stringify({ url, label }) });
    $('link-form').reset(); await loadLinks(state.selected.storeId); toast('أُضيف الرابط وحُفظ ضمن المتجر الصحيح.');
  } catch (error) { toast(`لم يُضف الرابط: ${error.message}`); }
}

async function saveSettings() {
  if (!state.selected || !state.dirty) return;
  $('save-settings').disabled = true; $('save-state').textContent = 'جارٍ الحفظ والتحقق…';
  try {
    const result = await api(`/stores/${state.selected.storeId}/settings`, { method: 'PUT', headers: { 'if-match': String(state.selected.settingsVersion) }, body: JSON.stringify({ settings: state.pendingSettings, expectedVersion: state.selected.settingsVersion }) });
    toast(`تم الحفظ وتأكيد الإصدار ${result.profile.settingsVersion}`); await reloadStores();
  } catch (error) {
    $('save-state').textContent = error.payload?.error === 'VERSION_CONFLICT' ? 'تعارض إصدار؛ حدّث البيانات قبل الحفظ.' : `فشل الحفظ: ${error.message}`;
    toast(`لم تُحفظ الإعدادات: ${error.message}`);
  } finally { $('save-settings').disabled = false; }
}
async function archiveStore() {
  if (!state.selected || !confirm(`أرشفة ${state.selected.name}؟ لن تُحذف السجلات التاريخية.`)) return;
  try { await api(`/stores/${state.selected.storeId}`, { method: 'DELETE' }); toast('تمت أرشفة المتجر وإيقاف إعداداته.'); closeSettings(); await reloadStores(); }
  catch (error) { toast(`تعذرت الأرشفة: ${error.message}`); }
}
async function restoreStore(storeId) {
  try { await api(`/stores/${storeId}/restore`, { method: 'POST', body: '{}' }); toast('تمت استعادة ملف المتجر مع بقاء التفعيل متوقفًا.'); await reloadStores(); }
  catch (error) { toast(`تعذرت الاستعادة: ${error.message}`); }
}

async function createPairCode() {
  $('create-pair-code').disabled = true; $('pair-code').textContent = '…';
  try {
    const result = await api('/devices/pair-codes', { method: 'POST', body: '{}' });
    $('pair-code').textContent = result.code;
    $('pair-expiry').textContent = `ينتهي: ${new Date(result.expiresAt).toLocaleTimeString('tr-TR')}`;
    toast('تم إنشاء رمز اقتران لمرة واحدة.');
  } catch (error) { $('pair-code').textContent = '—'; toast(`تعذر إنشاء الرمز: ${error.message}`); }
  finally { $('create-pair-code').disabled = false; }
}
async function loadDevices() {
  try {
    const result = await api('/devices'); const list = $('devices-list'); list.replaceChildren();
    for (const device of result.devices) {
      const row = document.createElement('div'); row.className = 'device-row';
      const label = document.createElement('span'); label.textContent = `${device.device_name ?? 'Android'} · ${device.device_id} · ${device.status} · آخر اتصال ${device.last_seen_at ?? 'لم يتصل'}`;
      const revoke = document.createElement('button'); revoke.className = 'danger'; revoke.textContent = 'إلغاء';
      revoke.disabled = device.status !== 'active';
      revoke.addEventListener('click', async () => { if (!confirm('إلغاء جلسة هذا الجهاز؟')) return; try { await api(`/devices/${device.device_id}`, { method: 'DELETE' }); await loadDevices(); toast('تم إلغاء جلسة الجهاز.'); } catch (error) { toast(error.message); } });
      row.append(label, revoke); list.append(row);
    }
  } catch { $('devices-list').textContent = 'لا يمكن قراءة الأجهزة المرتبطة الآن.'; }
}

$('create-pair-code').addEventListener('click', createPairCode);
$('save-settings').addEventListener('click', saveSettings);
$('link-form').addEventListener('submit', addLink);
$('archive-store').addEventListener('click', archiveStore);
$('close-settings').addEventListener('click', closeSettings);
$('reset-settings').addEventListener('click', () => { if (!state.selected) return; state.pendingSettings = structuredClone(state.selected.settingsSchema.fields.reduce((out, f) => { out[f.key] = f.default ?? state.selected.settings[f.key]; return out; }, {})); state.pendingSettings.enabled = false; state.dirty = true; renderForm(); $('save-state').textContent = 'سيتم حفظ الافتراضيات بعد الضغط على حفظ.'; });
$('enable-store').addEventListener('click', () => { if (!state.selected || state.selected.readiness !== 'SCAN_READY') return; state.pendingSettings.enabled = !state.pendingSettings.enabled; state.dirty = true; renderForm(); });
$('cancel-add').addEventListener('click', () => $('add-dialog').close());
$('add-store').addEventListener('click', () => { $('add-error').textContent = ''; $('add-dialog').showModal(); });
$('add-form').addEventListener('submit', async (event) => {
  event.preventDefault(); const form = new FormData(event.currentTarget);
  const payload = { id: form.get('id').trim(), name: form.get('name').trim(), origins: form.get('origins').split('\n').map((x) => x.trim()).filter(Boolean) };
  try { await api('/stores', { method: 'POST', body: JSON.stringify(payload) }); $('add-dialog').close(); event.currentTarget.reset(); toast('أُضيف المتجر بحالة تصفح فقط.'); await reloadStores(); }
  catch (error) { $('add-error').textContent = error.message; }
});
(async function init() {
  try { if (!tg?.initData) throw new Error('افتح اللوحة من Telegram Mini App لتسجيل الدخول بأمان.'); await reloadStores(); await loadDevices(); $('connection').innerHTML = '<i></i> متصل'; $('connection').style.color = 'var(--ok)'; }
  catch (error) { $('connection').textContent = 'غير متصل'; $('connection').style.color = 'var(--bad)'; $('store-grid').textContent = error.message; }
})();
